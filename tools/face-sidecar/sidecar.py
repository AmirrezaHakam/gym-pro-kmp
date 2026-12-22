"""Offline-friendly face recognition sidecar for GymPro's POST /api/v1/access/scan."""

from __future__ import annotations

import argparse
import json
import math
import os
import sys
from pathlib import Path
from typing import Any, Callable

import numpy as np

from client import (
    ApiError,
    AuthenticationError,
    ClientConfigurationError,
    ClientDependencyError,
    ConflictError,
    FaceScanClient,
    NetworkError,
    ScanTimeoutError,
    ServerError,
    build_scan_payload,
)
from matcher import CooldownDebouncer, default_threshold, match_embedding, normalize_embedding, prepare_gallery

DEFAULT_INPUT_SIZE = 112
ENV_FACE_THRESHOLD = "GYMPRO_FACE_THRESHOLD"
ENV_GALLERY = "GYMPRO_FACE_GALLERY"
SIDECAR_DIR = Path(__file__).resolve().parent


class SidecarError(Exception):
    """Raised for explicit sidecar configuration or runtime errors."""


def parse_threshold(raw: str | float | None, source: str = ENV_FACE_THRESHOLD) -> float:
    if raw is None or (isinstance(raw, str) and not raw.strip()):
        return default_threshold()
    try:
        value = float(raw)
    except (TypeError, ValueError) as exc:
        raise SidecarError(f"{source} must be a number between 0 and 1.") from exc
    if not math.isfinite(value) or value < 0.0 or value > 1.0:
        raise SidecarError(f"{source} must be a number between 0 and 1.")
    return value


def load_gallery_file(path: Path) -> dict[str, Any]:
    if not path.is_file():
        raise SidecarError(
            f"Gallery file not found: {path}. Provide --gallery <gallery.json> with "
            "member_id -> embedding(s); the sidecar never downloads gallery data."
        )
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise SidecarError(f"Failed to read gallery {path}: {exc}") from exc
    if not isinstance(raw, dict) or not raw:
        raise SidecarError(f"Gallery {path} must be a non-empty JSON object of member_id -> embedding(s).")
    try:
        prepare_gallery(raw)
    except (TypeError, ValueError) as exc:
        raise SidecarError(f"Invalid gallery {path}: {exc}") from exc
    return raw


def run_dry_run(threshold: float, cooldown_seconds: float, device_id: str) -> int:
    """Run a synthetic in-memory match/dispatch simulation without hardware or network."""
    gallery = {
        "DEMO-001": [0.92, 0.10, 0.05, 0.02, 0.01],
        "DEMO-002": [0.05, 0.90, 0.10, 0.02, 0.01],
        "DEMO-003": [
            [0.10, 0.10, 0.90, 0.10, 0.10],
            [0.20, 0.00, 0.70, 0.30, 0.10],
        ],
    }
    query = [0.90, 0.11, 0.06, 0.02, 0.01]
    match = match_embedding(query, gallery, threshold)
    if match is None:
        print(
            f"[dry-run] ERROR: synthetic query did not match at threshold {threshold:g}.",
            file=sys.stderr,
        )
        return 1

    member_id, score = match
    normalized_query = normalize_embedding(query)
    rejected = match_embedding([-value for value in normalized_query], gallery, threshold)
    debouncer = CooldownDebouncer(cooldown_seconds)
    first_allowed = debouncer.try_mark(member_id, now=100.0)
    duplicate_allowed = debouncer.try_mark(member_id, now=101.0)
    after_cooldown_allowed = debouncer.try_mark(
        member_id,
        now=100.0 + cooldown_seconds,
    )
    payload = build_scan_payload(
        member_id=member_id,
        device_id=device_id,
        embedding=normalized_query,
        occurred_at_ms=1_700_000_000_000,
    )
    serialized = json.dumps(payload, ensure_ascii=False)
    if payload.get("method") != "FACE" or not payload.get("templateEncrypted"):
        print("[dry-run] ERROR: generated payload does not match AccessScanRequest.", file=sys.stderr)
        return 1

    print(
        f"[dry-run] synthetic match: member_id={member_id} score={score:.4f} threshold={threshold:g}"
    )
    print(f"[dry-run] below-threshold query rejected: {rejected is None}")
    print(
        "[dry-run] cooldown suppression: "
        f"first_allowed={first_allowed} duplicate_allowed={duplicate_allowed} "
        f"after_cooldown_allowed={after_cooldown_allowed}"
    )
    print(
        "[dry-run] AccessScanRequest payload: "
        f"action={payload['action']} method={payload['method']} memberId={payload['memberId']} "
        f"deviceId={payload['deviceId']} templateEncryptedLength={len(payload['templateEncrypted'])} "
        f"jsonBytes={len(serialized.encode('utf-8'))}"
    )
    print("[dry-run] no webcam, ONNX model, network, or disk image writes were used.")
    print("DRY RUN OK")
    return 0


def _import_cv2() -> Any:
    try:
        import cv2
    except ImportError as exc:
        raise SidecarError(
            "opencv-python-headless is not installed. Run: "
            "py -3.13 -m pip install -r tools/face-sidecar/requirements.txt"
        ) from exc
    return cv2


def _load_onnx_session(model_path: Path) -> tuple[Any, str, str, int, int]:
    try:
        import onnxruntime as ort
    except ImportError as exc:
        raise SidecarError(
            "onnxruntime is not installed. Run: "
            "py -3.13 -m pip install -r tools/face-sidecar/requirements.txt"
        ) from exc
    try:
        session = ort.InferenceSession(
            str(model_path),
            providers=["CPUExecutionProvider"],
        )
    except Exception as exc:
        raise SidecarError(f"Failed to load ONNX model {model_path}: {exc}") from exc
    inputs = session.get_inputs()
    if not inputs:
        raise SidecarError(f"ONNX model {model_path} has no inputs.")
    input_meta = inputs[0]
    layout, height, width = _resolve_input_layout(list(input_meta.shape))
    return session, input_meta.name, layout, height, width


def _resolve_input_layout(shape: list[Any]) -> tuple[str, int, int]:
    if len(shape) != 4:
        raise SidecarError(
            f"Expected a 4-D image input like [1, 3, 112, 112]; got shape {shape}."
        )

    def positive_dim(value: Any) -> int | None:
        return value if isinstance(value, int) and value > 0 else None

    if positive_dim(shape[1]) == 3:
        return "NCHW", positive_dim(shape[2]) or DEFAULT_INPUT_SIZE, positive_dim(shape[3]) or DEFAULT_INPUT_SIZE
    if positive_dim(shape[3]) == 3:
        return "NHWC", positive_dim(shape[1]) or DEFAULT_INPUT_SIZE, positive_dim(shape[2]) or DEFAULT_INPUT_SIZE
    return "NCHW", positive_dim(shape[2]) or DEFAULT_INPUT_SIZE, positive_dim(shape[3]) or DEFAULT_INPUT_SIZE


def _make_frame_embedder(
    cv2: Any,
    session: Any,
    input_name: str,
    layout: str,
    height: int,
    width: int,
) -> Callable[[Any], np.ndarray]:
    def embed_frame(frame: Any) -> np.ndarray:
        if frame is None or getattr(frame, "size", 0) == 0:
            raise SidecarError("Camera returned an empty frame.")
        resized = cv2.resize(frame, (width, height), interpolation=cv2.INTER_LINEAR)
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB)
        array = (rgb.astype(np.float32) - 127.5) / 127.5
        if layout == "NCHW":
            tensor = np.transpose(array, (2, 0, 1))[None, ...]
        else:
            tensor = array[None, ...]
        tensor = np.ascontiguousarray(tensor, dtype=np.float32)
        try:
            outputs = session.run(None, {input_name: tensor})
        except Exception as exc:
            raise SidecarError(f"ONNX inference failed: {exc}") from exc
        if not outputs:
            raise SidecarError("ONNX model returned no outputs.")
        embedding = np.asarray(outputs[0], dtype=np.float64).reshape(-1)
        return normalize_embedding(embedding)

    return embed_frame


def _gallery_path(cli_value: str | None) -> Path:
    raw = cli_value or os.environ.get(ENV_GALLERY, "").strip()
    if raw:
        return Path(raw).expanduser()
    return SIDECAR_DIR / "gallery.json"


def run_camera(
    *,
    model_path_value: str | None,
    gallery_path_value: str | None,
    camera_index: int,
    threshold: float,
    cooldown_seconds: float,
) -> int:
    if not model_path_value or not model_path_value.strip():
        raise SidecarError(
            "--model <path.onnx> is required unless --dry-run is used. "
            "The sidecar never downloads models."
        )
    model_path = Path(model_path_value).expanduser()
    if not model_path.is_file():
        raise SidecarError(
            f"ONNX model file not found: {model_path}. Place a local MobileFaceNet/ArcFace "
            ".onnx file there; the sidecar never downloads models."
        )
    gallery = load_gallery_file(_gallery_path(gallery_path_value))
    client = FaceScanClient.from_env()
    cv2 = _import_cv2()
    session, input_name, layout, height, width = _load_onnx_session(model_path)
    embed_frame = _make_frame_embedder(cv2, session, input_name, layout, height, width)

    capture = cv2.VideoCapture(int(camera_index))
    if not capture.isOpened():
        capture.release()
        raise SidecarError(
            f"Unable to open camera index {camera_index}. Check --camera and OS camera permissions."
        )
    debouncer = CooldownDebouncer(cooldown_seconds)
    print(
        f"[sidecar] camera={camera_index} model={model_path.name} input={layout}:{height}x{width} "
        f"gallery_members={len(gallery)} threshold={threshold:g} cooldown={cooldown_seconds:g}s"
    )
    print("[sidecar] Press Ctrl+C to stop. Frames are processed in memory and never saved to disk.")
    try:
        while True:
            ok, frame = capture.read()
            if not ok or frame is None:
                print("[sidecar] ERROR: camera frame capture failed.", file=sys.stderr)
                return 1
            try:
                embedding = embed_frame(frame)
                match = match_embedding(embedding, gallery, threshold)
            except (SidecarError, ValueError) as exc:
                print(f"[sidecar] ERROR: frame processing failed: {exc}", file=sys.stderr)
                return 1
            if match is None:
                continue
            member_id, score = match
            if not debouncer.try_mark(member_id):
                continue
            print(f"[sidecar] matched member_id={member_id} score={score:.4f}; dispatching FACE scan")
            try:
                result = client.scan_face(member_id, embedding)
            except AuthenticationError as exc:
                print(f"[sidecar] 401 authentication error: {exc}", file=sys.stderr)
                continue
            except ConflictError as exc:
                print(
                    f"[sidecar] 409 conflict: {exc} (code={exc.code})",
                    file=sys.stderr,
                )
                continue
            except ServerError as exc:
                print(
                    f"[sidecar] {exc.status} server error: {exc} (code={exc.code})",
                    file=sys.stderr,
                )
                continue
            except ScanTimeoutError as exc:
                print(f"[sidecar] timeout: {exc}", file=sys.stderr)
                continue
            except NetworkError as exc:
                print(f"[sidecar] network error: {exc}", file=sys.stderr)
                continue
            except ApiError as exc:
                print(
                    f"[sidecar] {exc.status} API error: {exc} (code={exc.code})",
                    file=sys.stderr,
                )
                continue
            allowed = result.get("allowed")
            action = result.get("action", "UNKNOWN")
            name = result.get("memberName") or member_id
            locker = result.get("lockerNumber")
            reason = result.get("reasonCode")
            message = result.get("messageFa") or ""
            suffix = f" locker={locker}" if locker else ""
            reason_suffix = f" reason={reason}" if reason else ""
            print(
                f"[sidecar] scan result: allowed={allowed} action={action} member={name}"
                f"{suffix}{reason_suffix} message={message}"
            )
    finally:
        capture.release()


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description=(
            "GymPro offline face sidecar: match in-memory embeddings and call "
            "POST /api/v1/access/scan with method=FACE."
        )
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Run a synthetic embedding/payload test without webcam, ONNX model, or network.",
    )
    parser.add_argument(
        "--model",
        metavar="PATH",
        help="Local MobileFaceNet/ArcFace .onnx model path (never downloaded).",
    )
    parser.add_argument(
        "--gallery",
        metavar="PATH",
        help="Local gallery JSON (member_id -> embedding or list of embeddings).",
    )
    parser.add_argument(
        "--camera",
        type=int,
        default=0,
        metavar="INDEX",
        help="OpenCV camera index (default: 0).",
    )
    parser.add_argument(
        "--threshold",
        default=None,
        metavar="FLOAT",
        help="Cosine match threshold in [0, 1]; defaults to GYMPRO_FACE_THRESHOLD or 0.75.",
    )
    parser.add_argument(
        "--cooldown",
        type=float,
        default=10.0,
        metavar="SECONDS",
        help="Per-member dispatch cooldown seconds (default: 10).",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)
    try:
        threshold = parse_threshold(
            args.threshold
            if args.threshold is not None
            else os.environ.get(ENV_FACE_THRESHOLD),
            source="--threshold" if args.threshold is not None else ENV_FACE_THRESHOLD,
        )
        if not math.isfinite(args.cooldown) or args.cooldown < 0:
            raise SidecarError("--cooldown must be a finite non-negative number.")
        if args.dry_run:
            dry_run_device = os.environ.get("GYMPRO_DEVICE_ID", "").strip() or "dry-run-device"
            return run_dry_run(threshold, float(args.cooldown), dry_run_device)
        return run_camera(
            model_path_value=args.model,
            gallery_path_value=args.gallery,
            camera_index=args.camera,
            threshold=threshold,
            cooldown_seconds=float(args.cooldown),
        )
    except KeyboardInterrupt:
        print("\n[sidecar] stopped.")
        return 0
    except (SidecarError, ClientConfigurationError, ClientDependencyError) as exc:
        print(f"[sidecar] ERROR: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
