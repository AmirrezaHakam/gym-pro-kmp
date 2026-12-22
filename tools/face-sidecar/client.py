"""Thin HTTP client for the GymPro Ktor ``POST /api/v1/access/scan`` endpoint."""

from __future__ import annotations

import base64
import json
import math
import os
import struct
from collections.abc import Mapping, Sequence
from typing import Any
from urllib.parse import urlparse

SCAN_PATH = "/api/v1/access/scan"
PROBE_PREFIX = "sidecar-face-v1:"
_ENV_BASE_URL = "GYMPRO_BASE_URL"
_ENV_API_TOKEN = "GYMPRO_API_TOKEN"
_ENV_DEVICE_ID = "GYMPRO_DEVICE_ID"


class ScanClientError(Exception):
    """Base class for sidecar HTTP client errors."""


class ClientConfigurationError(ScanClientError):
    """Raised when required client configuration is missing or invalid."""


class ClientDependencyError(ScanClientError):
    """Raised when the optional HTTP dependency (requests) is unavailable."""


class ScanTimeoutError(ScanClientError):
    """Raised when the Ktor endpoint does not respond before the timeout."""


class NetworkError(ScanClientError):
    """Raised for connection, DNS, TLS, and other transport failures."""


class ApiError(ScanClientError):
    """Raised for non-2xx responses with parsed server error metadata."""

    def __init__(self, status: int, code: str, message: str) -> None:
        self.status = int(status)
        self.code = code or "API_ERROR"
        self.message = message
        super().__init__(message)


class AuthenticationError(ApiError):
    """Raised on HTTP 401 (invalid/expired token)."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(
            401,
            code or "UNAUTHORIZED",
            message or "Authentication failed (401). Verify GYMPRO_API_TOKEN.",
        )


class ConflictError(ApiError):
    """Raised on HTTP 409 (conflicting server state)."""

    def __init__(self, code: str, message: str) -> None:
        super().__init__(409, code or "CONFLICT", message or "Request conflict (409).")


class ServerError(ApiError):
    """Raised on HTTP 5xx server errors."""

    def __init__(self, status: int, code: str, message: str) -> None:
        super().__init__(status, code or "INTERNAL_ERROR", message or f"Server error ({status}).")


def encode_embedding_probe(embedding: Sequence[float]) -> str:
    """Encode a normalized embedding as an opaque in-memory probe for templateEncrypted."""
    try:
        values = [float(value) for value in embedding]
    except (TypeError, ValueError) as exc:
        raise ValueError("embedding must be a sequence of finite numbers") from exc
    if not values:
        raise ValueError("embedding must not be empty")
    if not all(math.isfinite(value) for value in values):
        raise ValueError("embedding contains non-finite values")
    try:
        raw = struct.pack(f"<{len(values)}f", *values)
    except (OverflowError, struct.error) as exc:
        raise ValueError("embedding values are outside the float32 range") from exc
    return PROBE_PREFIX + base64.b64encode(raw).decode("ascii")


def build_scan_payload(
    member_id: str,
    device_id: str,
    embedding: Sequence[float],
    *,
    credential_id: str | None = None,
    action: str = "CHECK_IN",
    occurred_at_ms: int | None = None,
) -> dict[str, Any]:
    """Build a JSON payload matching AccessScanRequest with method="FACE"."""
    if not isinstance(member_id, str) or not member_id.strip():
        raise ValueError("member_id must be a non-empty string")
    if not isinstance(device_id, str) or not device_id.strip():
        raise ValueError("device_id must be a non-empty string")
    if action not in {"CHECK_IN", "CHECK_OUT"}:
        raise ValueError("action must be CHECK_IN or CHECK_OUT")

    payload: dict[str, Any] = {
        "action": action,
        "method": "FACE",
        "memberId": member_id.strip(),
        "deviceId": device_id.strip(),
        "templateEncrypted": encode_embedding_probe(embedding),
    }
    if credential_id is not None and credential_id.strip():
        payload["credentialId"] = credential_id.strip()
    if occurred_at_ms is not None:
        if isinstance(occurred_at_ms, bool) or not isinstance(occurred_at_ms, int):
            raise ValueError("occurred_at_ms must be an integer epoch timestamp")
        if occurred_at_ms < 0:
            raise ValueError("occurred_at_ms must be non-negative")
        payload["occurredAtMs"] = occurred_at_ms
    return payload


class FaceScanClient:
    """Calls ``POST /api/v1/access/scan`` with bearer authentication and typed errors."""

    def __init__(
        self,
        base_url: str,
        api_token: str,
        device_id: str,
        *,
        timeout_seconds: float = 5.0,
        session: Any | None = None,
    ) -> None:
        if not isinstance(base_url, str) or not base_url.strip():
            raise ClientConfigurationError(
                "GYMPRO_BASE_URL must be an absolute http:// or https:// URL."
            )
        parsed = urlparse(base_url.strip())
        if parsed.scheme not in {"http", "https"} or not parsed.netloc:
            raise ClientConfigurationError(
                "GYMPRO_BASE_URL must be an absolute http:// or https:// URL."
            )
        if parsed.query or parsed.fragment or parsed.params:
            raise ClientConfigurationError(
                "GYMPRO_BASE_URL must not contain a query string, params, or fragment."
            )
        if parsed.username or parsed.password:
            raise ClientConfigurationError(
                "GYMPRO_BASE_URL must not embed credentials; pass the token via GYMPRO_API_TOKEN."
            )
        if not isinstance(api_token, str) or not api_token.strip():
            raise ClientConfigurationError("GYMPRO_API_TOKEN is required.")
        if not isinstance(device_id, str) or not device_id.strip():
            raise ClientConfigurationError("GYMPRO_DEVICE_ID is required.")
        if not math.isfinite(timeout_seconds) or timeout_seconds <= 0:
            raise ClientConfigurationError("timeout_seconds must be a finite positive number.")

        self.base_url = base_url.strip().rstrip("/")
        self._api_token = api_token.strip()
        self.device_id = device_id.strip()
        self.timeout_seconds = float(timeout_seconds)
        self._session = session

    @classmethod
    def from_env(
        cls,
        environ: Mapping[str, str] | None = None,
        *,
        timeout_seconds: float = 5.0,
        session: Any | None = None,
    ) -> "FaceScanClient":
        env = os.environ if environ is None else environ
        missing = [
            name
            for name in (_ENV_BASE_URL, _ENV_API_TOKEN, _ENV_DEVICE_ID)
            if not str(env.get(name, "")).strip()
        ]
        if missing:
            raise ClientConfigurationError(
                "Missing required environment variable(s): " + ", ".join(missing)
            )
        return cls(
            base_url=str(env[_ENV_BASE_URL]),
            api_token=str(env[_ENV_API_TOKEN]),
            device_id=str(env[_ENV_DEVICE_ID]),
            timeout_seconds=timeout_seconds,
            session=session,
        )

    @property
    def endpoint(self) -> str:
        return f"{self.base_url}{SCAN_PATH}"

    def _http_session(self) -> Any:
        if self._session is not None:
            return self._session
        try:
            import requests
        except ImportError as exc:
            raise ClientDependencyError(
                "The 'requests' package is required for live HTTP dispatch. "
                "Install tools/face-sidecar/requirements.txt first."
            ) from exc
        self._session = requests.Session()
        return self._session

    def scan_face(
        self,
        member_id: str,
        embedding: Sequence[float],
        *,
        credential_id: str | None = None,
        action: str = "CHECK_IN",
        occurred_at_ms: int | None = None,
    ) -> dict[str, Any]:
        payload = build_scan_payload(
            member_id=member_id,
            device_id=self.device_id,
            embedding=embedding,
            credential_id=credential_id,
            action=action,
            occurred_at_ms=occurred_at_ms,
        )
        return self.send_scan(payload)

    def send_scan(self, payload: Mapping[str, Any]) -> dict[str, Any]:
        session = self._http_session()
        headers = {
            "Authorization": f"Bearer {self._api_token}",
            "Content-Type": "application/json",
            "Accept": "application/json",
        }
        try:
            response = session.post(
                self.endpoint,
                json=dict(payload),
                headers=headers,
                timeout=self.timeout_seconds,
            )
        except Exception as exc:
            if _is_timeout_exception(exc):
                raise ScanTimeoutError(
                    f"Access scan timed out after {self.timeout_seconds:g}s at {self.endpoint}."
                ) from exc
            if _is_network_exception(exc):
                raise NetworkError(
                    f"Network error calling {self.endpoint}: {exc.__class__.__name__}."
                ) from exc
            raise
        return self._handle_response(response)

    @staticmethod
    def _handle_response(response: Any) -> dict[str, Any]:
        status = int(getattr(response, "status_code", 0))
        body_text = getattr(response, "text", "")
        if isinstance(body_text, bytes):
            try:
                body_text = body_text.decode("utf-8")
            except UnicodeDecodeError:
                body_text = ""
        parsed = _parse_json_object(body_text)
        code = ""
        message_fa = ""
        if isinstance(parsed, dict):
            code = str(parsed.get("code") or "")
            message_fa = str(parsed.get("messageFa") or parsed.get("message") or "")

        if 200 <= status < 300:
            if parsed is None:
                raise ApiError(status, "INVALID_RESPONSE", "Server returned an invalid JSON response.")
            return parsed
        if status == 401:
            detail = " ".join(
                part
                for part in (
                    "Authentication failed (401). Verify GYMPRO_API_TOKEN.",
                    message_fa,
                )
                if part
            )
            raise AuthenticationError(code, detail)
        if status == 409:
            raise ConflictError(code, message_fa or "Access scan conflict (409).")
        if status >= 500:
            raise ServerError(status, code, message_fa or f"Server error ({status}).")
        raise ApiError(status, code, message_fa or f"Access scan failed ({status}).")


def _parse_json_object(body_text: Any) -> dict[str, Any] | None:
    if not isinstance(body_text, str) or not body_text.strip():
        return None
    try:
        decoded = json.loads(body_text)
    except (TypeError, ValueError):
        return None
    return decoded if isinstance(decoded, dict) else None


def _is_timeout_exception(exc: BaseException) -> bool:
    if isinstance(exc, TimeoutError):
        return True
    if exc.__class__.__name__ in {"Timeout", "ConnectTimeout", "ReadTimeout"}:
        return True
    try:
        import requests
    except ImportError:
        return False
    return isinstance(exc, requests.exceptions.Timeout)


def _is_network_exception(exc: BaseException) -> bool:
    if isinstance(exc, OSError):
        return True
    if exc.__class__.__name__ in {"ConnectionError", "SSLError", "ProxyError"}:
        return True
    try:
        import requests
    except ImportError:
        return False
    return isinstance(exc, requests.exceptions.RequestException)
