"""Deterministic unit tests for the offline face sidecar."""

from __future__ import annotations

import io
import json
import os
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest import mock

import numpy as np

import client
import matcher
import sidecar

_SECRET_TOKEN = "test-secret-token-never-log"


class _FakeResponse:
    def __init__(self, status_code: int, payload: object | None) -> None:
        self.status_code = status_code
        self.text = "" if payload is None else json.dumps(payload)


class _RecordingSession:
    def __init__(self, response: object | Exception) -> None:
        self.response = response
        self.calls: list[dict[str, object]] = []

    def post(self, url: str, json: object, headers: dict[str, str], timeout: float) -> object:
        self.calls.append(
            {
                "url": url,
                "json": json,
                "headers": headers,
                "timeout": timeout,
            }
        )
        if isinstance(self.response, Exception):
            raise self.response
        return self.response


class MatcherTests(unittest.TestCase):
    def test_exact_match_above_threshold_returns_member_and_score(self) -> None:
        gallery = {"member-1": [3.0, 4.0, 0.0]}

        result = matcher.match_embedding(
            [3.0, 4.0, 0.0],
            gallery,
            threshold=0.9,
        )

        self.assertIsNotNone(result)
        member_id, score = result
        self.assertEqual("member-1", member_id)
        self.assertAlmostEqual(1.0, score, places=9)
        self.assertGreaterEqual(score, 0.9)

    def test_rejects_query_below_threshold(self) -> None:
        result = matcher.match_embedding(
            [1.0, 0.0, 0.0],
            {"member-1": [0.0, 1.0, 0.0]},
            threshold=0.75,
        )

        self.assertIsNone(result)

    def test_selects_best_of_n_members_and_templates(self) -> None:
        gallery = {
            "member-1": [1.0, 0.0, 0.0],
            "member-2": [0.0, 1.0, 0.0],
            "member-3": [
                [0.0, 0.0, 1.0],
                [0.6, 0.8, 0.0],
            ],
        }

        result = matcher.match_embedding(
            [0.6, 0.8, 0.0],
            gallery,
            threshold=0.75,
        )

        self.assertIsNotNone(result)
        member_id, score = result
        self.assertEqual("member-3", member_id)
        self.assertAlmostEqual(1.0, score, places=9)

    def test_normalization_and_cosine_similarity(self) -> None:
        normalized = matcher.normalize_embedding([3.0, 4.0])
        np.testing.assert_allclose(normalized, [0.6, 0.8])

        self.assertAlmostEqual(
            1.0,
            matcher.cosine_similarity([3.0, 4.0], [6.0, 8.0]),
            places=9,
        )
        self.assertAlmostEqual(
            0.0,
            matcher.cosine_similarity([1.0, 0.0], [0.0, 1.0]),
            places=9,
        )

    def test_invalid_embeddings_raise_explicit_value_error(self) -> None:
        invalid_vectors = [
            [],
            [0.0, 0.0],
            [1.0, float("nan")],
            [1.0, float("inf")],
        ]
        for vector in invalid_vectors:
            with self.subTest(vector=vector):
                with self.assertRaises(ValueError):
                    matcher.normalize_embedding(vector)

        with self.assertRaises(ValueError):
            matcher.match_embedding([1.0, 0.0], {"member-1": [1.0, 0.0, 0.0]})
        with self.assertRaises(ValueError):
            matcher.match_embedding([1.0, 0.0], {"member-1": [0.0, 0.0]})
        with self.assertRaises(ValueError):
            matcher.match_embedding([1.0, 0.0], {"member-1": [1.0, 0.0]}, threshold=1.5)
        with self.assertRaises(ValueError):
            matcher.cosine_similarity([1.0, 0.0], [1.0, 0.0, 0.0])

    def test_empty_gallery_returns_none(self) -> None:
        self.assertIsNone(matcher.match_embedding([1.0, 0.0], {}, threshold=0.5))

    def test_cooldown_debounce_is_per_member_and_configurable(self) -> None:
        now = [100.0]
        debouncer = matcher.CooldownDebouncer(
            cooldown_seconds=10.0,
            clock=lambda: now[0],
        )

        self.assertEqual(10.0, matcher.CooldownDebouncer().cooldown_seconds)
        self.assertTrue(debouncer.try_mark("member-1"))
        self.assertFalse(debouncer.try_mark("member-1"))
        self.assertTrue(debouncer.try_mark("member-2"))

        now[0] += 9.9
        self.assertFalse(debouncer.try_mark("member-1"))
        self.assertTrue(debouncer.should_dispatch("member-3"))
        self.assertTrue(debouncer.should_dispatch("member-3"))

        now[0] += 0.1
        self.assertTrue(debouncer.try_mark("member-1"))

        self.assertFalse(debouncer.should_dispatch("member-1"))
        debouncer.reset("member-1")
        self.assertTrue(debouncer.should_dispatch("member-1"))
        debouncer.reset()
        self.assertTrue(debouncer.should_dispatch("member-1"))

    def test_cooldown_invalid_configuration(self) -> None:
        with self.assertRaises(ValueError):
            matcher.CooldownDebouncer(cooldown_seconds=-1)
        with self.assertRaises(ValueError):
            matcher.CooldownDebouncer(cooldown_seconds=float("nan"))
        debouncer = matcher.CooldownDebouncer()
        with self.assertRaises(ValueError):
            debouncer.try_mark("   ")


class ClientTests(unittest.TestCase):
    def _client(self, response: object, *, session: _RecordingSession | None = None) -> tuple[client.FaceScanClient, _RecordingSession]:
        fake_session = session or _RecordingSession(response)
        scan_client = client.FaceScanClient(
            base_url="https://gympro.local/",
            api_token=_SECRET_TOKEN,
            device_id="reception-cam-1",
            timeout_seconds=2.5,
            session=fake_session,
        )
        return scan_client, fake_session

    def test_payload_matches_access_scan_request(self) -> None:
        embedding = matcher.normalize_embedding([3.0, 4.0, 0.0])

        payload = client.build_scan_payload(
            member_id="member-1",
            device_id="reception-cam-1",
            embedding=embedding,
        )

        self.assertEqual(
            {
                "action",
                "method",
                "memberId",
                "deviceId",
                "templateEncrypted",
            },
            set(payload),
        )
        self.assertEqual("CHECK_IN", payload["action"])
        self.assertEqual("FACE", payload["method"])
        self.assertEqual("member-1", payload["memberId"])
        self.assertEqual("reception-cam-1", payload["deviceId"])
        self.assertTrue(payload["templateEncrypted"].startswith(client.PROBE_PREFIX))
        json.dumps(payload)

        optional_payload = client.build_scan_payload(
            "member-1",
            "reception-cam-1",
            embedding,
            credential_id="cred-1",
            action="CHECK_OUT",
            occurred_at_ms=1_700_000_000_000,
        )
        self.assertEqual("CHECK_OUT", optional_payload["action"])
        self.assertEqual("cred-1", optional_payload["credentialId"])
        self.assertEqual(1_700_000_000_000, optional_payload["occurredAtMs"])

    def test_payload_rejects_invalid_input(self) -> None:
        with self.assertRaises(ValueError):
            client.build_scan_payload("", "cam-1", [1.0, 0.0])
        with self.assertRaises(ValueError):
            client.build_scan_payload("m1", " ", [1.0, 0.0])
        with self.assertRaises(ValueError):
            client.build_scan_payload("m1", "cam-1", [1.0, 0.0], action="DENIED")
        with self.assertRaises(ValueError):
            client.build_scan_payload("m1", "cam-1", [])
        with self.assertRaises(ValueError):
            client.build_scan_payload("m1", "cam-1", [1.0, float("nan")])
        with self.assertRaises(ValueError):
            client.build_scan_payload(
                "m1",
                "cam-1",
                [1.0, 0.0],
                occurred_at_ms=-1,
            )

    def test_scan_face_posts_expected_request(self) -> None:
        response = _FakeResponse(
            200,
            {
                "allowed": True,
                "action": "CHECK_IN",
                "method": "FACE",
                "memberId": "member-1",
                "memberName": "Ali",
                "lockerNumber": "42",
                "messageFa": "ورود ثبت شد.",
                "occurredAtMs": 1_700_000_000_000,
            },
        )
        scan_client, session = self._client(response)

        result = scan_client.scan_face("member-1", [1.0, 0.0])

        self.assertTrue(result["allowed"])
        self.assertEqual("FACE", result["method"])
        self.assertEqual(1, len(session.calls))
        call = session.calls[0]
        self.assertEqual("https://gympro.local/api/v1/access/scan", call["url"])
        self.assertEqual(2.5, call["timeout"])
        headers = call["headers"]
        self.assertEqual(f"Bearer {_SECRET_TOKEN}", headers["Authorization"])
        body = call["json"]
        self.assertEqual("FACE", body["method"])
        self.assertEqual("member-1", body["memberId"])
        self.assertEqual("reception-cam-1", body["deviceId"])
        self.assertTrue(body["templateEncrypted"])

    def test_from_env_reads_required_variables(self) -> None:
        session = _RecordingSession(_FakeResponse(200, {"allowed": True}))
        scan_client = client.FaceScanClient.from_env(
            {
                "GYMPRO_BASE_URL": "http://127.0.0.1:8080",
                "GYMPRO_API_TOKEN": _SECRET_TOKEN,
                "GYMPRO_DEVICE_ID": "cam-1",
            },
            session=session,
        )
        self.assertEqual("http://127.0.0.1:8080/api/v1/access/scan", scan_client.endpoint)

        with self.assertRaises(client.ClientConfigurationError) as context:
            client.FaceScanClient.from_env({"GYMPRO_BASE_URL": "http://127.0.0.1:8080"})
        self.assertIn("GYMPRO_API_TOKEN", str(context.exception))
        self.assertIn("GYMPRO_DEVICE_ID", str(context.exception))

    def test_rejects_unsafe_base_url_and_missing_settings(self) -> None:
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient("http://user:pass@localhost:8080", _SECRET_TOKEN, "cam-1")
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient("ftp://localhost:8080", _SECRET_TOKEN, "cam-1")
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient("http://localhost:8080?token=x", _SECRET_TOKEN, "cam-1")
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient("", _SECRET_TOKEN, "cam-1")
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient("http://localhost:8080", "", "cam-1")
        with self.assertRaises(client.ClientConfigurationError):
            client.FaceScanClient(
                "http://localhost:8080",
                _SECRET_TOKEN,
                "cam-1",
                timeout_seconds=0,
            )

    def test_http_error_statuses_are_typed_and_do_not_leak_token(self) -> None:
        cases = [
            (
                401,
                {"code": "UNAUTHORIZED", "messageFa": "توکن نامعتبر است."},
                client.AuthenticationError,
                401,
            ),
            (
                409,
                {"code": "SHIFT_REQUIRED", "messageFa": "شیفت باز نیست."},
                client.ConflictError,
                409,
            ),
            (
                500,
                {"code": "INTERNAL_ERROR", "messageFa": "خطای سرور."},
                client.ServerError,
                500,
            ),
            (
                422,
                {"code": "VALIDATION_ERROR", "messageFa": "ورودی نامعتبر."},
                client.ApiError,
                422,
            ),
        ]
        for status, body, expected_error, expected_status in cases:
            with self.subTest(status=status):
                scan_client, _ = self._client(_FakeResponse(status, body))
                with self.assertRaises(expected_error) as context:
                    scan_client.scan_face("member-1", [1.0, 0.0])
                error = context.exception
                self.assertEqual(expected_status, error.status)
                self.assertEqual(body["code"], error.code)
                self.assertNotIn(_SECRET_TOKEN, str(error))
                self.assertNotIn(_SECRET_TOKEN, repr(error))

    def test_success_with_invalid_json_is_reported(self) -> None:
        scan_client, _ = self._client(_FakeResponse(200, None))
        with self.assertRaises(client.ApiError) as context:
            scan_client.scan_face("member-1", [1.0, 0.0])
        self.assertEqual("INVALID_RESPONSE", context.exception.code)

    def test_timeout_and_network_failures_are_typed(self) -> None:
        timeout_client, _ = self._client(TimeoutError("timed out"))
        with self.assertRaises(client.ScanTimeoutError) as timeout_context:
            timeout_client.scan_face("member-1", [1.0, 0.0])
        self.assertNotIn(_SECRET_TOKEN, str(timeout_context.exception))

        network_client, _ = self._client(ConnectionError("connection refused"))
        with self.assertRaises(client.NetworkError) as network_context:
            network_client.scan_face("member-1", [1.0, 0.0])
        self.assertNotIn(_SECRET_TOKEN, str(network_context.exception))


class SidecarTests(unittest.TestCase):
    def test_dry_run_succeeds_without_hardware_model_or_network(self) -> None:
        stdout = io.StringIO()
        stderr = io.StringIO()
        with mock.patch.dict(os.environ, {}, clear=True):
            with redirect_stdout(stdout), redirect_stderr(stderr):
                exit_code = sidecar.main(["--dry-run"])

        self.assertEqual(0, exit_code)
        self.assertIn("member_id=DEMO-001", stdout.getvalue())
        self.assertIn("AccessScanRequest payload", stdout.getvalue())
        self.assertIn("DRY RUN OK", stdout.getvalue())
        self.assertEqual("", stderr.getvalue())

    def test_parse_threshold_validation(self) -> None:
        with mock.patch.dict(os.environ, {}, clear=True):
            self.assertEqual(matcher.DEFAULT_THRESHOLD, sidecar.parse_threshold(None))
        self.assertEqual(0.8, sidecar.parse_threshold("0.8"))
        for invalid in ("-0.1", "1.1", "abc", "nan", "inf"):
            with self.subTest(invalid=invalid):
                with self.assertRaises(sidecar.SidecarError):
                    sidecar.parse_threshold(invalid)

    def test_missing_model_exits_explicitly_without_downloading(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            missing_model = Path(tmp) / "missing.onnx"
            missing_gallery = Path(tmp) / "missing.json"
            stderr = io.StringIO()
            with redirect_stderr(stderr):
                exit_code = sidecar.main(
                    [
                        "--model",
                        str(missing_model),
                        "--gallery",
                        str(missing_gallery),
                    ]
                )

        self.assertEqual(2, exit_code)
        self.assertIn("ONNX model file not found", stderr.getvalue())
        self.assertIn("never downloads", stderr.getvalue())

    def test_missing_gallery_exits_explicitly_without_loading_model(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            model_file = Path(tmp) / "local.onnx"
            model_file.write_bytes(b"placeholder")
            missing_gallery = Path(tmp) / "missing.json"
            stderr = io.StringIO()
            with redirect_stderr(stderr):
                exit_code = sidecar.main(
                    [
                        "--model",
                        str(model_file),
                        "--gallery",
                        str(missing_gallery),
                    ]
                )

        self.assertEqual(2, exit_code)
        self.assertIn("Gallery file not found", stderr.getvalue())

    def test_gallery_loading_validates_embeddings(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            valid_path = Path(tmp) / "gallery.json"
            valid_path.write_text(
                json.dumps({"member-1": [1.0, 0.0], "member-2": [[0.0, 1.0]]}),
                encoding="utf-8",
            )
            loaded = sidecar.load_gallery_file(valid_path)
            self.assertEqual({"member-1", "member-2"}, set(loaded))

            invalid_path = Path(tmp) / "invalid.json"
            invalid_path.write_text(json.dumps({"member-1": [0.0, 0.0]}), encoding="utf-8")
            with self.assertRaises(sidecar.SidecarError):
                sidecar.load_gallery_file(invalid_path)

    def test_onnx_input_layout_resolution(self) -> None:
        self.assertEqual(("NCHW", 112, 112), sidecar._resolve_input_layout([1, 3, 112, 112]))
        self.assertEqual(("NHWC", 96, 96), sidecar._resolve_input_layout([1, 96, 96, 3]))
        self.assertEqual(("NCHW", 112, 112), sidecar._resolve_input_layout([-1, 3, -1, -1]))

    def test_live_loop_dispatches_normalized_embedding_with_cooldown_and_no_image_writes(self) -> None:
        class FakeCapture:
            def __init__(self, frames: list[np.ndarray]) -> None:
                self.frames = list(frames)
                self.released = False

            def isOpened(self) -> bool:
                return True

            def read(self) -> tuple[bool, np.ndarray | None]:
                if self.frames:
                    return True, self.frames.pop(0)
                return False, None

            def release(self) -> None:
                self.released = True

        class FakeCv2:
            INTER_LINEAR = 1
            COLOR_BGR2RGB = 2

            def __init__(self, capture: FakeCapture) -> None:
                self.capture = capture

            def resize(self, frame: np.ndarray, size: tuple[int, int], interpolation: int) -> np.ndarray:
                return frame

            def cvtColor(self, frame: np.ndarray, code: int) -> np.ndarray:
                return frame

            def VideoCapture(self, index: int) -> FakeCapture:
                return self.capture

        class FakeSession:
            def run(self, output_names: object, feed: dict[str, np.ndarray]) -> list[np.ndarray]:
                tensor = feed["input"]
                return [tensor.reshape(1, -1)]

        class FakeScanClient:
            def __init__(self) -> None:
                self.calls: list[tuple[str, list[float]]] = []

            def scan_face(self, member_id: str, embedding: np.ndarray) -> dict[str, object]:
                self.calls.append((member_id, [float(value) for value in embedding]))
                return {
                    "allowed": True,
                    "action": "CHECK_IN",
                    "method": "FACE",
                    "memberName": "Ali",
                    "lockerNumber": "42",
                    "messageFa": "ok",
                }

        frame = np.array([[[255.0, 127.5, 127.5]]], dtype=np.float32)
        capture = FakeCapture([frame, frame])
        fake_client = FakeScanClient()

        with tempfile.TemporaryDirectory() as tmp:
            model_path = Path(tmp) / "local.onnx"
            model_path.write_bytes(b"placeholder")
            gallery_path = Path(tmp) / "gallery.json"
            gallery_path.write_text(json.dumps({"member-1": [1.0, 0.0, 0.0]}), encoding="utf-8")
            initial_files = {path.name for path in Path(tmp).iterdir()}

            with mock.patch.object(sidecar, "_import_cv2", return_value=FakeCv2(capture)), mock.patch.object(
                sidecar,
                "_load_onnx_session",
                return_value=(FakeSession(), "input", "NCHW", 1, 1),
            ), mock.patch.object(
                sidecar.FaceScanClient,
                "from_env",
                return_value=fake_client,
            ), redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                exit_code = sidecar.run_camera(
                    model_path_value=str(model_path),
                    gallery_path_value=str(gallery_path),
                    camera_index=0,
                    threshold=0.75,
                    cooldown_seconds=10.0,
                )

            final_files = {path.name for path in Path(tmp).iterdir()}

        self.assertEqual(1, exit_code)
        self.assertTrue(capture.released)
        self.assertEqual(initial_files, final_files)
        self.assertEqual(1, len(fake_client.calls))
        member_id, embedding = fake_client.calls[0]
        self.assertEqual("member-1", member_id)
        self.assertEqual([1.0, 0.0, 0.0], embedding)

    def test_live_pipeline_has_no_image_disk_write_or_model_download_calls(self) -> None:
        source = Path(sidecar.__file__).read_text(encoding="utf-8")
        for forbidden in ("imwrite", "imencode", "VideoWriter", "write_bytes", "urlretrieve"):
            with self.subTest(forbidden=forbidden):
                self.assertNotIn(forbidden, source)


if __name__ == "__main__":
    unittest.main()
