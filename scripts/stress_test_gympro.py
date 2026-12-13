import argparse
import asyncio
import json
import random
import statistics
import time
import uuid
from collections import Counter

import aiohttp


def percentile(sorted_vals: list[float], p: float) -> float:
    if not sorted_vals:
        return 0.0
    idx = min(len(sorted_vals) - 1, max(0, int(round((p / 100.0) * (len(sorted_vals) - 1)))))
    return sorted_vals[idx]


async def ws_listener(
        session: aiohttp.ClientSession,
        ws_url: str,
        stop_event: asyncio.Event,
        stats: dict,
) -> None:
    try:
        async with session.ws_connect(ws_url, heartbeat=15.0) as ws:
            stats["ws_connected"] += 1
            while not stop_event.is_set():
                try:
                    msg = await asyncio.wait_for(ws.receive(), timeout=0.5)
                    if msg.type == aiohttp.WSMsgType.TEXT:
                        stats["ws_messages"] += 1
                    elif msg.type in (aiohttp.WSMsgType.CLOSED, aiohttp.WSMsgType.ERROR):
                        stats["ws_errors"] += 1
                        break
                except asyncio.TimeoutError:
                    continue
    except Exception:
        stats["ws_errors"] += 1


async def http_worker(
        worker_id: int,
        session: aiohttp.ClientSession,
        base_url: str,
        headers: dict,
        product_id: str,
        product_price: int,
        shared_idem_key: str,
        stop_event: asyncio.Event,
        latencies_ms: list[float],
        status_counts: Counter,
        error_counts: Counter,
) -> None:
    rng = random.Random(worker_id + int(time.time()))
    while not stop_event.is_set():
        roll = rng.random()
        t0 = time.perf_counter()
        try:
            if roll < 0.35:
                async with session.get(f"{base_url}/api/v1/dashboard/summary", headers=headers) as r:
                    await r.read()
                    status_counts[r.status] += 1
            elif roll < 0.55:
                async with session.get(f"{base_url}/api/v1/members?q=0912&pageSize=20", headers=headers) as r:
                    await r.read()
                    status_counts[r.status] += 1
            elif roll < 0.65:
                async with session.get(f"{base_url}/api/v1/reports/financial-summary", headers=headers) as r:
                    await r.read()
                    status_counts[r.status] += 1
            elif roll < 0.90:
                # Unique write: tests SQLite WAL write contention + stock race guard
                req_headers = {**headers, "Idempotency-Key": str(uuid.uuid4())}
                payload = {
                    "items": [{"productId": product_id, "qty": 1}],
                    "discountToman": 0,
                    "payments": [{"channel": "CASH", "amountToman": product_price}],
                }
                async with session.post(
                        f"{base_url}/api/v1/pos/checkout",
                        headers=req_headers,
                        json=payload,
                ) as r:
                    await r.read()
                    status_counts[r.status] += 1
            else:
                # Idempotency retry storm: same key fired concurrently across workers
                req_headers = {**headers, "Idempotency-Key": shared_idem_key}
                payload = {
                    "items": [{"productId": product_id, "qty": 1}],
                    "discountToman": 0,
                    "payments": [{"channel": "CASH", "amountToman": product_price}],
                }
                async with session.post(
                        f"{base_url}/api/v1/pos/checkout",
                        headers=req_headers,
                        json=payload,
                ) as r:
                    await r.read()
                    status_counts[r.status] += 1
        except Exception as exc:
            error_counts[type(exc).__name__] += 1
        finally:
            latencies_ms.append((time.perf_counter() - t0) * 1000.0)


async def run_stress_test(args: argparse.Namespace) -> None:
    base_url = args.url.rstrip("/")
    ws_base = base_url.replace("http://", "ws://").replace("https://", "wss://")
    connector = aiohttp.TCPConnector(limit=args.workers + args.ws_clients + 20)
    timeout = aiohttp.ClientTimeout(total=15)

    async with aiohttp.ClientSession(connector=connector, timeout=timeout) as session:
        # 1. Preflight & Login
        async with session.get(f"{base_url}/api/v1/system/info") as r:
            assert r.status == 200, f"/system/info failed: {r.status}"
            sys_info = await r.json()

        login_payload = {
            "identifier": args.username,
            "password": args.password,
            "deviceId": f"stress-{uuid.uuid4().hex[:8]}",
            "deviceName": "GymPro-Stress-Runner",
        }
        async with session.post(f"{base_url}/api/v1/auth/login", json=login_payload) as r:
            assert r.status == 200, f"Login failed ({r.status}): {await r.text()}"
            token = (await r.json())["accessToken"]

        headers = {"Authorization": f"Bearer {token}"}

        async with session.get(f"{base_url}/api/v1/products", headers=headers) as r:
            products = (await r.json())["items"]
        target_product = next(
            (p for p in sorted(products, key=lambda x: x["salePriceToman"]) if p["stockQty"] > 0),
            None,
        )
        assert target_product is not None, "No in-stock product found for POS stress test."

        # 2. Launch Stress Phase
        stop_event = asyncio.Event()
        latencies_ms: list[float] = []
        status_counts: Counter = Counter()
        error_counts: Counter = Counter()
        ws_stats = {"ws_connected": 0, "ws_messages": 0, "ws_errors": 0}
        shared_idem_key = str(uuid.uuid4())

        ws_url = f"{ws_base}/ws/v1/live?token={token}"
        ws_tasks = [
            asyncio.create_task(ws_listener(session, ws_url, stop_event, ws_stats))
            for _ in range(args.ws_clients)
        ]
        await asyncio.sleep(0.5)  # let WebSockets connect first

        start_t = time.perf_counter()
        worker_tasks = [
            asyncio.create_task(
                http_worker(
                    i,
                    session,
                    base_url,
                    headers,
                    target_product["id"],
                    int(target_product["salePriceToman"]),
                    shared_idem_key,
                    stop_event,
                    latencies_ms,
                    status_counts,
                    error_counts,
                )
            )
            for i in range(args.workers)
        ]

        await asyncio.sleep(args.duration)
        stop_event.set()
        await asyncio.gather(*worker_tasks, *ws_tasks, return_exceptions=True)
        elapsed = time.perf_counter() - start_t

        # 3. Post-Stress Integrity Checks
        async with session.post(f"{base_url}/api/v1/audit-logs/verify", headers=headers) as r:
            audit_res = await r.json()
        async with session.get(f"{base_url}/api/v1/shifts/current", headers=headers) as r:
            shift_res = await r.json()
        async with session.get(f"{base_url}/api/v1/dashboard/summary", headers=headers) as r:
            dash_res = await r.json()
        async with session.get(f"{base_url}/api/v1/products", headers=headers) as r:
            post_products = (await r.json())["items"]

        min_stock = min(p["stockQty"] for p in post_products)
        shift_cash = shift_res["liveExpectedCashToman"] if shift_res else None
        dash_cash = dash_res["snapshot"]["liveShiftCashToman"]
        cash_match = shift_cash == dash_cash

        total_reqs = sum(status_counts.values()) + sum(error_counts.values())
        rps = total_reqs / elapsed if elapsed > 0 else 0.0
        sorted_lat = sorted(latencies_ms)
        http_5xx = sum(v for k, v in status_counts.items() if k >= 500)
        net_errs = sum(error_counts.values())

        passed = (
                http_5xx == 0
                and net_errs == 0
                and audit_res.get("valid") is True
                and cash_match
                and min_stock >= 0
                and ws_stats["ws_errors"] == 0
        )

        # 4. Print Markdown Report
        print(f"\n### GymPro Stress Test Report (v{sys_info.get('version')})")
        print(f"- **Config:** `{args.workers}` HTTP workers + `{args.ws_clients}` WebSocket clients for `{args.duration}s`")
        print(f"- **Throughput:** `{total_reqs}` requests in `{elapsed:.2f}s` (**`{rps:.1f} req/s`**)")
        print(
            f"- **Latency (ms):** p50=`{percentile(sorted_lat, 50):.1f}` | "
            f"p95=`{percentile(sorted_lat, 95):.1f}` | p99=`{percentile(sorted_lat, 99):.1f}` | "
            f"max=`{max(sorted_lat) if sorted_lat else 0:.1f}`"
        )
        print(f"- **HTTP Statuses:** `{dict(sorted(status_counts.items()))}` (`5xx`: `{http_5xx}`)")
        print(f"- **Network/Timeout Errors:** `{dict(error_counts)}`")
        print(
            f"- **WebSockets:** connected=`{ws_stats['ws_connected']}/{args.ws_clients}`, "
            f"frames=`{ws_stats['ws_messages']}`, errors=`{ws_stats['ws_errors']}`"
        )
        print(
            f"- **Post-Stress Integrity:** "
            f"auditChainValid=`{audit_res.get('valid')}` (`{audit_res.get('totalRecords')}` records), "
            f"cashMatch=`{cash_match}` (`{shift_cash}` == `{dash_cash}`), "
            f"minStock=`{min_stock}`"
        )
        print(f"- **Verdict:** **{'PASS' if passed else 'FAIL'}**\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="GymPro Ktor + SQLite Stress Test")
    parser.add_argument("--url", default="http://127.0.0.1:8080")
    parser.add_argument("--username", default="owner")
    parser.add_argument("--password", default="Owner@1234")
    parser.add_argument("--workers", type=int, default=30)
    parser.add_argument("--ws-clients", type=int, default=15)
    parser.add_argument("--duration", type=int, default=20)
    asyncio.run(run_stress_test(parser.parse_args()))