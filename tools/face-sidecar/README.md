# GymPro Offline Face Sidecar

Standalone Python sidecar for gym reception PCs. It captures frames from a local USB webcam, matches normalized face embeddings against an in-memory local gallery, applies a per-member cooldown, and dispatches matched members to the existing GymPro endpoint:

`POST /api/v1/access/scan` with `method="FACE"`.

The sidecar lives entirely under `tools/face-sidecar/`. It does not change Gradle dependencies, `V1`–`V6` migrations, or client/server code.

## Privacy and offline guarantees

- **No raw face images are saved to disk.** Camera frames are processed in memory; only L2-normalized embeddings are kept in memory.
- **No model or gallery downloads at runtime.** Place a local MobileFaceNet/ArcFace `.onnx` file and local JSON gallery yourself.
- **No credentials in code.** Base URL, bearer token, device ID, and threshold come from environment variables.
- **No server-database writes from the sidecar.** Check-in, membership validation, locker assignment, and audit logs remain inside the existing Ktor endpoint.

## Requirements

- Python 3.13 on Windows (verified with `py -3.13`)
- A local ONNX face embedding model (for example MobileFaceNet or ArcFace, 112x112 RGB input)
- A local gallery JSON mapping `member_id` to embedding(s)
- Dependencies pinned in `requirements.txt`:
  - `numpy`
  - `requests`
  - `opencv-python-headless`
  - `onnxruntime`

### Install dependencies (online once, or from an offline wheelhouse)

```powershell
py -3.13 -m pip install -r tools/face-sidecar/requirements.txt
```

Offline machine example after copying wheels to `tools/face-sidecar/wheels`:

```powershell
py -3.13 -m pip install --no-index --find-links tools/face-sidecar/wheels -r tools/face-sidecar/requirements.txt
```

## Local files

Keep model and gallery files local and uncommitted.

Example layout:

```text
tools/face-sidecar/
  models/
    mobilefacenet.onnx
  gallery.json
```

`gallery.json` must be a non-empty JSON object mapping `member_id` to one embedding vector or a list of vectors from the same model. Vectors are L2-normalized when loaded; zero-norm, non-finite, empty, or dimension-mismatched embeddings are rejected with an explicit error.

```json
{
  "member-id-1": [0.0123, -0.0456, 0.0789],
  "member-id-2": [
    [0.0111, -0.0444, 0.0777],
    [0.0222, -0.0333, 0.0666]
  ]
}
```

Dimensions must match the embedding output of your ONNX model. Keep the gallery and model in sync.

## Environment variables

PowerShell example (use a real staff token from your deployment; never commit it):

```powershell
$env:GYMPRO_BASE_URL = "http://127.0.0.1:8080"
$env:GYMPRO_API_TOKEN = "<staff-jwt-token>"
$env:GYMPRO_DEVICE_ID = "reception-face-cam-1"
$env:GYMPRO_FACE_THRESHOLD = "0.75"
```

The token needs permission to perform check-in/scan (`PERFORM_CHECKIN_AND_FREEZE`) and an open shift must exist on the server for successful scans. The server's normal membership/locker denial responses are printed by the sidecar; HTTP `401`, `409`, `500`, timeouts, and network errors are logged without crashing the live loop. The API token is never included in error messages.

## Smoke test without a webcam, model, or network

```powershell
py -3.13 tools/face-sidecar/sidecar.py --dry-run
```

The dry run builds synthetic embeddings, verifies a match above threshold, verifies rejection below threshold, exercises cooldown suppression, validates the `AccessScanRequest` payload, and prints `DRY RUN OK`.

## Run tests

```powershell
py -3.13 -m unittest discover -s tools/face-sidecar -v
```

Tests do not require a webcam, ONNX model, `requests`, `cv2`, `onnxruntime`, or network access beyond installed `numpy`.

## Run against a local USB webcam

```powershell
py -3.13 tools/face-sidecar/sidecar.py `
  --model tools/face-sidecar/models/mobilefacenet.onnx `
  --gallery tools/face-sidecar/gallery.json `
  --camera 0
```

Options:

| Option | Description |
| --- | --- |
| `--dry-run` | Synthetic end-to-end check; no webcam, model, or network needed. |
| `--model PATH` | Local MobileFaceNet/ArcFace `.onnx` file. Required for live mode; missing files fail explicitly and are never downloaded. |
| `--gallery PATH` | Local gallery JSON. Defaults to `GYMPRO_FACE_GALLERY` or `tools/face-sidecar/gallery.json`. |
| `--camera INDEX` | OpenCV camera index, default `0`. |
| `--threshold FLOAT` | Cosine similarity threshold in `[0, 1]`; defaults to `GYMPRO_FACE_THRESHOLD` or `0.75`. |
| `--cooldown SECONDS` | Per-member dispatch cooldown, default `10` seconds. Different members have independent cooldowns. |

The default action sent in `AccessScanRequest` is `CHECK_IN`; the Ktor endpoint decides check-in versus check-out from the member's existing open check-in. The payload contains `action`, `method="FACE"`, `memberId`, `deviceId`, and `templateEncrypted` (an opaque in-memory probe derived from the normalized embedding). No raw frames or embeddings are persisted by the sidecar.

Press `Ctrl+C` to stop. The camera handle is released cleanly.
