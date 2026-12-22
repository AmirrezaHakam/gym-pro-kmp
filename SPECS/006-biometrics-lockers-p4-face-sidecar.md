# Spec 006: Biometrics & Lockers — Phase 4 (Standalone Offline Face Recognition Sidecar)

- **Status:** Implemented & Verified
- **Owner:** Agent
- **Date:** 2026-12-22

## Goal

Provide an isolated, offline-friendly Python sidecar under `tools/face-sidecar/` that matches local webcam face embeddings against an in-memory member gallery and dispatches matched members to the existing `POST /api/v1/access/scan` endpoint as `method="FACE"`, without adding Gradle/Python integration or touching server migrations.

## In-Scope / Non-Goals

### In scope

- Pinned Python requirements for `numpy`, `requests`, `opencv-python-headless`, and `onnxruntime`.
- Pure embedding math: L2 normalization, cosine similarity, thresholded `match_embedding(query, gallery, threshold)`, and per-member cooldown debounce (default `10` seconds).
- Thin HTTP client for `POST /api/v1/access/scan` with payload matching `AccessScanRequest` and explicit handling for `401`, `409`, `500`, timeouts, and network errors.
- CLI sidecar with `--dry-run`, `--model <path.onnx>` (no downloads), `--camera <index>`, local gallery JSON, and env-driven configuration.
- Unit tests and concise Windows/offline README.

### Non-Goals

- No Gradle dependency changes, no `V1`–`V6` migration edits, no `gradle/libs.versions.toml` or `docs/target-spec/*` edits.
- No changes to `composeApp` or `shared` files.
- No raw face image persistence during live scanning; only normalized embeddings stay in memory.
- No model downloads at runtime and no hardcoded credentials, tokens, or encryption keys.

## Files Allowed to Edit

- `SPECS/006-biometrics-lockers-p4-face-sidecar.md`
- `tools/face-sidecar/requirements.txt`
- `tools/face-sidecar/matcher.py`
- `tools/face-sidecar/client.py`
- `tools/face-sidecar/sidecar.py`
- `tools/face-sidecar/test_matcher.py`
- `tools/face-sidecar/README.md`

## Acceptance Tests

### Happy path

- [x] Given a normalized query equal to a gallery template, when `match_embedding(query, gallery, threshold)` runs, then it returns `(member_id, score)` with `score >= threshold`.
- [x] Given multiple gallery members/templates, when a query matches one best, then the highest-scoring `(member_id, score)` is returned.
- [x] Given a matched member embedding, when the client builds a scan payload, then the JSON shape matches `AccessScanRequest` with `method="FACE"`, `memberId`, `deviceId`, and a non-empty in-memory probe.
- [x] Given `py -3.13 tools/face-sidecar/sidecar.py --dry-run`, when run without a webcam, model, or network, then it succeeds with a synthetic match result.

### Edge case / invalid input

- [x] Given a query below threshold, when matched, then `match_embedding` returns `None`.
- [x] Given a repeated match for the same `member_id` inside the cooldown window, then dispatch is suppressed until `cooldown_seconds` elapses; different members have independent cooldowns.
- [x] Given empty, zero-norm, non-finite, or dimension-mismatched embeddings, then the matcher raises an explicit `ValueError`.
- [x] Given a missing ONNX model file or missing local gallery, then the sidecar exits with an explicit error and never attempts a download.

### Offline / error state

- [x] Given `401`, `409`, `500`, timeout, or network failure responses, then the client raises a typed error with a clear message (never including the API token) and live mode continues without crashing.
- [x] Given live camera mode, no frame or raw image is written to disk; only normalized embeddings are kept in memory.

## Verification

- `py -3.13 -m unittest discover -s tools/face-sidecar -v` — 24 tests passed.
- `py -3.13 tools/face-sidecar/sidecar.py --dry-run` — `DRY RUN OK` (exit 0).
- Protected paths (`V1`–`V6` migrations, `gradle/libs.versions.toml`, `docs/target-spec/*`, `composeApp`, `shared`) untouched by Phase 4.
- All Python/Markdown/config files under `tools/face-sidecar/` use LF line endings.
