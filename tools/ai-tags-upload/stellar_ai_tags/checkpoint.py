"""Atomic local progress so an upload can pause and resume."""

from __future__ import annotations

import json
import os
import tempfile
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any


CHECKPOINT_VERSION = 1


@dataclass
class Checkpoint:
    dataset: str
    dataset_hash: str
    tagger: str
    next_index: int = 0
    next_batch: int = 0
    key: str = ""
    completed_posts: int = 0
    skipped_posts: int = 0
    completed_batches: int = 0
    batch_posts: int = 100
    batch_bytes: int = 90_000
    version: int = CHECKPOINT_VERSION

    def to_json(self) -> dict[str, Any]:
        d = asdict(self)
        d["updatedAt"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        # Task names: nextIndex, key, completed/skipped counts, dataset path/hash, tagger.
        d["nextIndex"] = d.pop("next_index")
        d["nextBatch"] = d.pop("next_batch")
        d["datasetHash"] = d.pop("dataset_hash")
        d["completedPosts"] = d.pop("completed_posts")
        d["skippedPosts"] = d.pop("skipped_posts")
        d["completedBatches"] = d.pop("completed_batches")
        d["batchPosts"] = d.pop("batch_posts")
        d["batchBytes"] = d.pop("batch_bytes")
        return d

    @classmethod
    def from_json(cls, raw: dict[str, Any]) -> "Checkpoint":
        return cls(
            dataset=str(raw.get("dataset") or ""),
            dataset_hash=str(raw.get("datasetHash") or raw.get("dataset_hash") or ""),
            tagger=str(raw.get("tagger") or ""),
            next_index=int(raw.get("nextIndex", raw.get("next_index", 0))),
            next_batch=int(raw.get("nextBatch", raw.get("next_batch", 0))),
            key=str(raw.get("key") or ""),
            completed_posts=int(raw.get("completedPosts", raw.get("completed_posts", 0))),
            skipped_posts=int(raw.get("skippedPosts", raw.get("skipped_posts", 0))),
            completed_batches=int(raw.get("completedBatches", raw.get("completed_batches", 0))),
            batch_posts=int(raw.get("batchPosts", raw.get("batch_posts", 100))),
            batch_bytes=int(raw.get("batchBytes", raw.get("batch_bytes", 90_000))),
            version=int(raw.get("version", CHECKPOINT_VERSION)),
        )


def default_checkpoint_path(dataset: Path) -> Path:
    return dataset.with_name(dataset.name + ".ai-tags-progress.json")


def load_checkpoint(path: Path) -> Checkpoint | None:
    if not path.is_file():
        return None
    raw = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(raw, dict):
        raise ValueError(f"checkpoint {path} isn't a JSON object")
    return Checkpoint.from_json(raw)


def save_checkpoint(path: Path, checkpoint: Checkpoint) -> None:
    """Write beside the target, then rename, so a crash never leaves a half file."""
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = json.dumps(checkpoint.to_json(), indent=2, ensure_ascii=False) + "\n"
    fd, tmp = tempfile.mkstemp(prefix=path.name + ".", suffix=".tmp", dir=str(path.parent))
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(payload)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)
    except Exception:
        try:
            os.unlink(tmp)
        except OSError:
            pass
        raise


def assert_resume_compatible(
    checkpoint: Checkpoint,
    *,
    dataset_hash: str,
    tagger: str,
    batch_posts: int,
    batch_bytes: int,
) -> None:
    if checkpoint.version != CHECKPOINT_VERSION:
        raise ValueError(f"checkpoint version {checkpoint.version} isn't supported")
    if checkpoint.dataset_hash != dataset_hash:
        raise ValueError("checkpoint is for a different dataset file (hash mismatch); pass --restart to start over")
    if checkpoint.tagger != tagger:
        raise ValueError(
            f"checkpoint tagger is {checkpoint.tagger!r}, this run is {tagger!r}; pass --restart to start over"
        )
    if checkpoint.batch_posts != batch_posts or checkpoint.batch_bytes != batch_bytes:
        raise ValueError("checkpoint was written with different batch limits; pass --restart to start over")
