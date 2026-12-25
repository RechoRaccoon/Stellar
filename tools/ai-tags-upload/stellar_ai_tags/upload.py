"""Write each batch to the private Space, then to the AppView, with pause and resume."""

from __future__ import annotations

import signal
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Protocol

from .checkpoint import Checkpoint, assert_resume_compatible, load_checkpoint, save_checkpoint
from .client import BackTomorrow, Later
from .dataset import BATCH_BYTES, BATCH_POSTS, Dataset, PostTags, appview_body, batch_bytes, record_for, split_batches
from .tid import new_tid

# PDS: 1,500 writes/hour and 10,000/day. AppView AI tags: 4,000 sent writes/day.
# Stay well under all three. One Space putRecord is one write.
DEFAULT_PACE_SECONDS = 3.0
DEFAULT_WRITES_PER_HOUR = 400
DEFAULT_WRITES_PER_DAY = 3_000
LATER_WAIT = 10 * 60  # TagCloud waits this long after a failed share.


class Writer(Protocol):
    def space_put_record(self, space: str, rkey: str, record: dict) -> str: ...
    def submit_ai_tags(self, key: str, posts: list[dict]) -> None: ...


@dataclass
class UploadResult:
    batches: int
    posts: int
    tags: int
    skipped: int
    max_batch_bytes: int
    paused: bool = False
    back_tomorrow: bool = False
    dry_run: bool = False


class Pause(Exception):
    pass


def iso_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"


class RateLimit:
    def __init__(self, per_hour: int, per_day: int):
        self.per_hour = per_hour
        self.per_day = per_day
        self.times: list[float] = []

    def wait_for_slot(self, sleep: Callable[[float], None], should_pause: Callable[[], bool]) -> None:
        while True:
            now = time.time()
            self.times = [t for t in self.times if now - t < 86_400]
            hour = sum(1 for t in self.times if now - t < 3_600)
            day = len(self.times)
            wait = 0.0
            if hour >= self.per_hour:
                oldest = min(t for t in self.times if now - t < 3_600)
                wait = max(wait, 3_600 - (now - oldest) + 0.05)
            if day >= self.per_day:
                oldest = min(self.times)
                wait = max(wait, 86_400 - (now - oldest) + 0.05)
            if wait <= 0:
                return
            if should_pause():
                raise Pause()
            sleep(min(wait, 5.0))

    def note(self) -> None:
        self.times.append(time.time())


def summarize(dataset: Dataset, tagger: str, batches: list[list[PostTags]]) -> UploadResult:
    max_bytes = max((batch_bytes(b, tagger) for b in batches), default=0)
    return UploadResult(
        batches=len(batches),
        posts=len(dataset.posts),
        tags=dataset.tag_count,
        skipped=dataset.skipped,
        max_batch_bytes=max_bytes,
        dry_run=True,
    )


class Uploader:
    def __init__(
        self,
        writer: Writer | None,
        dataset: Dataset,
        *,
        tagger: str,
        checkpoint_path: Path,
        space: str,
        pace_seconds: float = DEFAULT_PACE_SECONDS,
        writes_per_hour: int = DEFAULT_WRITES_PER_HOUR,
        writes_per_day: int = DEFAULT_WRITES_PER_DAY,
        batch_posts: int = BATCH_POSTS,
        batch_limit_bytes: int = BATCH_BYTES,
        sleep: Callable[[float], None] = time.sleep,
        log: Callable[[str], None] = print,
        new_key: Callable[[], str] = new_tid,
    ):
        self.writer = writer
        self.dataset = dataset
        self.tagger = tagger
        self.checkpoint_path = checkpoint_path
        self.space = space
        self.pace_seconds = pace_seconds
        self.batch_posts = batch_posts
        self.batch_limit_bytes = batch_limit_bytes
        self.sleep = sleep
        self.log = log
        self.new_key = new_key
        self.limit = RateLimit(writes_per_hour, writes_per_day)
        self.pause_requested = False
        self._sigint_count = 0

    def request_pause(self, *_args) -> None:
        self._sigint_count += 1
        if self._sigint_count >= 2:
            self.log("Stopping now.")
            raise KeyboardInterrupt
        self.pause_requested = True
        self.log("Pause requested: finishing the batch in flight, then saving progress.")

    def install_signals(self) -> None:
        signal.signal(signal.SIGINT, self.request_pause)
        if hasattr(signal, "SIGTERM"):
            signal.signal(signal.SIGTERM, self.request_pause)

    def batches(self) -> list[list[PostTags]]:
        return split_batches(self.dataset.posts, self.tagger, self.batch_posts, self.batch_limit_bytes)

    def dry_run(self) -> UploadResult:
        batches = self.batches()
        result = summarize(self.dataset, self.tagger, batches)
        self.log(
            f"Dry run: {self.dataset.raw_posts} posts in the file, "
            f"{result.posts} with tags after cleaning, {result.skipped} skipped, "
            f"{result.tags} tags, {result.batches} batches, "
            f"largest batch {result.max_batch_bytes} bytes."
        )
        return result

    def _checkpoint(self, existing: Checkpoint | None, restart: bool) -> Checkpoint:
        if restart or existing is None:
            return Checkpoint(
                dataset=str(self.dataset.path),
                dataset_hash=self.dataset.sha256,
                tagger=self.tagger,
                skipped_posts=self.dataset.skipped,
                batch_posts=self.batch_posts,
                batch_bytes=self.batch_limit_bytes,
            )
        assert_resume_compatible(
            existing,
            dataset_hash=self.dataset.sha256,
            tagger=self.tagger,
            batch_posts=self.batch_posts,
            batch_bytes=self.batch_limit_bytes,
        )
        return existing

    def run(self, *, restart: bool = False) -> UploadResult:
        if self.writer is None:
            raise RuntimeError("no writer")
        batches = self.batches()
        existing = None if restart else load_checkpoint(self.checkpoint_path)
        cp = self._checkpoint(existing, restart)
        if existing and not restart:
            self.log(
                f"Resuming at batch {cp.next_batch + 1}/{len(batches)} "
                f"({cp.completed_posts} posts already sent)."
            )
        save_checkpoint(self.checkpoint_path, cp)

        start = cp.next_batch
        for i in range(start, len(batches)):
            if self.pause_requested:
                save_checkpoint(self.checkpoint_path, cp)
                return UploadResult(len(batches), cp.completed_posts, self.dataset.tag_count, self.dataset.skipped, 0, paused=True)

            batch = batches[i]
            # Reuse the key already saved for this in-flight batch so a retry
            # is the same Space record and the AppView counts it once.
            if not cp.key:
                cp.key = self.new_key()
                cp.next_batch = i
                cp.next_index = sum(len(b) for b in batches[:i])
                save_checkpoint(self.checkpoint_path, cp)

            try:
                self.limit.wait_for_slot(self.sleep, lambda: self.pause_requested)
            except Pause:
                save_checkpoint(self.checkpoint_path, cp)
                return UploadResult(len(batches), cp.completed_posts, self.dataset.tag_count, self.dataset.skipped, 0, paused=True)

            try:
                self._write_batch(cp.key, batch)
            except BackTomorrow:
                save_checkpoint(self.checkpoint_path, cp)
                self.log(
                    "AppView said Back tomorrow (the day's AI-tag budget is used up). "
                    "Progress is saved; resume after the next UTC midnight."
                )
                return UploadResult(
                    len(batches), cp.completed_posts, self.dataset.tag_count, self.dataset.skipped, 0, back_tomorrow=True
                )

            self.limit.note()
            cp.completed_batches = i + 1
            cp.completed_posts += len(batch)
            cp.next_batch = i + 1
            cp.next_index = cp.completed_posts
            cp.key = ""
            save_checkpoint(self.checkpoint_path, cp)
            self.log(f"Wrote batch {i + 1}/{len(batches)} ({len(batch)} posts, key kept until both writes finished).")

            if self.pause_requested:
                return UploadResult(len(batches), cp.completed_posts, self.dataset.tag_count, self.dataset.skipped, 0, paused=True)
            if i + 1 < len(batches) and self.pace_seconds > 0:
                self.sleep(self.pace_seconds)

        return UploadResult(len(batches), cp.completed_posts, self.dataset.tag_count, self.dataset.skipped, 0)

    def _write_batch(self, key: str, batch: list[PostTags]) -> None:
        assert self.writer is not None
        record = record_for(batch, self.tagger, iso_now())
        posts = appview_body(key, batch)["posts"]
        delay = 5.0
        while True:
            try:
                self.writer.space_put_record(self.space, key, record)
                self.writer.submit_ai_tags(key, posts)
                return
            except Later as e:
                self.log(f"Asked to wait ({e}); retrying the same key in {int(delay)}s.")
                self.sleep(delay)
                delay = min(delay * 2, LATER_WAIT)
                if self.pause_requested:
                    # Finish this batch: keep retrying until it lands or 503.
                    self.pause_requested = True
            except BackTomorrow:
                raise
