"""Pure in-memory face embedding matching and per-member cooldown debounce."""

from __future__ import annotations

import math
import time
from collections.abc import Callable, Mapping, Sequence
from typing import Any

import numpy as np

DEFAULT_THRESHOLD = 0.75
DEFAULT_COOLDOWN_SECONDS = 10.0
_EPSILON = 1e-12


def default_threshold() -> float:
    """Return the default cosine similarity threshold."""
    return DEFAULT_THRESHOLD


def normalize_embedding(vector: Sequence[float] | np.ndarray) -> np.ndarray:
    """Return an L2-normalized float64 embedding or raise ValueError for invalid input."""
    arr = np.asarray(vector, dtype=np.float64)
    if arr.ndim != 1:
        raise ValueError("embedding must be a 1-D vector")
    if arr.size == 0:
        raise ValueError("embedding must not be empty")
    if not np.all(np.isfinite(arr)):
        raise ValueError("embedding contains non-finite values")
    norm = float(np.linalg.norm(arr))
    if not math.isfinite(norm) or norm <= _EPSILON:
        raise ValueError("embedding must have a non-zero finite norm")
    return arr / norm


def cosine_similarity(
    first: Sequence[float] | np.ndarray,
    second: Sequence[float] | np.ndarray,
) -> float:
    """Compute cosine similarity between two embeddings after L2 normalization."""
    first_vec = normalize_embedding(first)
    second_vec = normalize_embedding(second)
    if first_vec.shape != second_vec.shape:
        raise ValueError(
            f"embedding dimensions do not match: {first_vec.size} != {second_vec.size}"
        )
    score = float(np.dot(first_vec, second_vec))
    return max(-1.0, min(1.0, score))


def _as_2d_embedding_array(value: Any, member_id: str) -> np.ndarray:
    try:
        arr = np.asarray(value, dtype=np.float64)
    except (TypeError, ValueError) as exc:
        raise ValueError(f"invalid embedding for member '{member_id}': {exc}") from exc
    if arr.ndim == 1:
        arr = arr.reshape(1, -1)
    if arr.ndim != 2:
        raise ValueError(
            f"embedding for member '{member_id}' must be a 1-D vector or a list of vectors"
        )
    if arr.shape[0] == 0 or arr.shape[1] == 0:
        raise ValueError(f"embedding for member '{member_id}' must not be empty")
    if not np.all(np.isfinite(arr)):
        raise ValueError(f"embedding for member '{member_id}' contains non-finite values")
    norms = np.linalg.norm(arr, axis=1, keepdims=True)
    if np.any(norms <= _EPSILON):
        raise ValueError(f"embedding for member '{member_id}' must have a non-zero norm")
    return arr / norms


def prepare_gallery(
    gallery: Mapping[str, Any],
    expected_dim: int | None = None,
) -> dict[str, np.ndarray]:
    """Normalize and validate a member_id -> embedding(s) gallery once."""
    if not isinstance(gallery, Mapping):
        raise TypeError("gallery must be a mapping of member_id to embedding(s)")
    prepared: dict[str, np.ndarray] = {}
    for raw_member_id, value in gallery.items():
        if not isinstance(raw_member_id, str) or not raw_member_id.strip():
            raise ValueError("gallery member_id must be a non-empty string")
        member_id = raw_member_id.strip()
        if member_id in prepared:
            raise ValueError(f"duplicate gallery member_id '{member_id}'")
        normalized = _as_2d_embedding_array(value, member_id)
        if expected_dim is not None and normalized.shape[1] != expected_dim:
            raise ValueError(
                f"embedding dimension mismatch for member '{member_id}': "
                f"{normalized.shape[1]} != {expected_dim}"
            )
        prepared[member_id] = normalized
    return prepared


def match_embedding(
    query: Sequence[float] | np.ndarray,
    gallery: Mapping[str, Any],
    threshold: float = DEFAULT_THRESHOLD,
) -> tuple[str, float] | None:
    """Return the best (member_id, cosine_score) at or above threshold, else None.

    Gallery values may be a single 1-D embedding or a list/2-D array of embeddings
    for the same member; the highest score across all templates is used.
    """
    if not math.isfinite(threshold) or threshold < -1.0 or threshold > 1.0:
        raise ValueError("threshold must be a finite number between -1 and 1")
    query_vec = normalize_embedding(query)
    prepared = prepare_gallery(gallery, expected_dim=query_vec.size)

    best_member_id: str | None = None
    best_score = -math.inf
    for member_id, embeddings in prepared.items():
        scores = np.clip(embeddings @ query_vec, -1.0, 1.0)
        member_best = float(np.max(scores))
        if member_best > best_score:
            best_score = member_best
            best_member_id = member_id

    if best_member_id is None or best_score < threshold:
        return None
    return best_member_id, best_score


class CooldownDebouncer:
    """Suppress duplicate dispatch for the same member_id inside a cooldown window."""

    def __init__(
        self,
        cooldown_seconds: float = DEFAULT_COOLDOWN_SECONDS,
        clock: Callable[[], float] | None = None,
    ) -> None:
        if not math.isfinite(cooldown_seconds) or cooldown_seconds < 0:
            raise ValueError("cooldown_seconds must be a finite non-negative number")
        self.cooldown_seconds = float(cooldown_seconds)
        self._clock = clock or time.monotonic
        self._last_dispatch: dict[str, float] = {}

    def _timestamp(self, now: float | None) -> float:
        timestamp = self._clock() if now is None else float(now)
        if not math.isfinite(timestamp):
            raise ValueError("cooldown timestamp must be finite")
        return timestamp

    @staticmethod
    def _member_id(member_id: str) -> str:
        if not isinstance(member_id, str) or not member_id.strip():
            raise ValueError("member_id must be a non-empty string")
        return member_id.strip()

    def should_dispatch(self, member_id: str, now: float | None = None) -> bool:
        """Return True when member_id is outside its cooldown window without marking it."""
        key = self._member_id(member_id)
        timestamp = self._timestamp(now)
        last = self._last_dispatch.get(key)
        return last is None or (timestamp - last) >= self.cooldown_seconds

    def record(self, member_id: str, now: float | None = None) -> None:
        """Record a dispatch timestamp for member_id."""
        key = self._member_id(member_id)
        self._last_dispatch[key] = self._timestamp(now)

    def try_mark(self, member_id: str, now: float | None = None) -> bool:
        """Return True and mark dispatch when allowed; return False during cooldown."""
        key = self._member_id(member_id)
        timestamp = self._timestamp(now)
        last = self._last_dispatch.get(key)
        if last is not None and (timestamp - last) < self.cooldown_seconds:
            return False
        self._last_dispatch[key] = timestamp
        return True

    def reset(self, member_id: str | None = None) -> None:
        """Clear one member's cooldown, or all cooldowns when member_id is None."""
        if member_id is None:
            self._last_dispatch.clear()
            return
        self._last_dispatch.pop(self._member_id(member_id), None)
