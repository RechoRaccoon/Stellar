"""Read a Stellar AI tag dataset export and split it into AppView-sized batches.

Export shape (formatVersion 1):
  { formatVersion, name, exportedAt, posts: [{ postUri, cid, mediaUrl, tags: [{ name, confidence }] }] }

What is kept for each post is only the URI and cleaned tag names, surest first,
matching TagCloud.found / the aiTags record.
"""

from __future__ import annotations

import gzip
import hashlib
import json
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable

from .tags import clean_tag

# TagCloud.share: at most 100 posts, and about 90,000 letters, so a write
# stays under the PDS (~150 KB) and AppView (200 KB) caps.
BATCH_POSTS = 100
BATCH_BYTES = 90_000
# AppView tags.js: at most 200 tags on one post from an AI.
MOST_TAGS = 200

POST_URI = re.compile(
    r"^at://(did:(?:plc:[a-z2-7]{24}|web:[a-zA-Z0-9.-]{1,200}))/app\.bsky\.feed\.post/([A-Za-z0-9.~-]{1,100})$"
)


@dataclass(frozen=True)
class PostTags:
    uri: str
    tags: tuple[str, ...]

    def as_record(self) -> dict[str, Any]:
        return {"uri": self.uri, "tags": list(self.tags)}


@dataclass
class Dataset:
    path: Path
    sha256: str
    name: str
    format_version: int
    posts: list[PostTags]
    skipped: int
    raw_posts: int
    raw_tags: int

    @property
    def tag_count(self) -> int:
        return sum(len(p.tags) for p in self.posts)


def file_sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def _open_bytes(path: Path) -> bytes:
    raw = path.read_bytes()
    if path.suffix == ".gz" or raw[:2] == b"\x1f\x8b":
        return gzip.decompress(raw)
    return raw


def _confidence(tag: Any) -> float:
    if not isinstance(tag, dict):
        return 0.0
    try:
        return float(tag.get("confidence") or 0)
    except (TypeError, ValueError):
        return 0.0


def normalize_post(raw: Any) -> PostTags | None:
    """One export post → URI + cleaned tags, or None if nothing is left."""
    if not isinstance(raw, dict):
        return None
    uri = raw.get("postUri")
    if not isinstance(uri, str) or not POST_URI.match(uri.strip()):
        return None
    uri = uri.strip()
    tags_in = raw.get("tags")
    if not isinstance(tags_in, list):
        return None
    # Highest confidence first; original order breaks ties so a re-run is stable.
    ranked = sorted(enumerate(tags_in), key=lambda it: (-_confidence(it[1]), it[0]))
    seen: set[str] = set()
    tags: list[str] = []
    for _, item in ranked:
        name = item.get("name") if isinstance(item, dict) else item
        cleaned = clean_tag(name) if isinstance(name, str) else None
        if cleaned is None or cleaned in seen:
            continue
        seen.add(cleaned)
        tags.append(cleaned)
        if len(tags) >= MOST_TAGS:
            break
    if not tags:
        return None
    return PostTags(uri, tuple(tags))


def merge_posts(posts: Iterable[PostTags]) -> list[PostTags]:
    """One entry per URI. Later copies add tags the first didn't have, still surest-first within each copy."""
    by_uri: dict[str, list[str]] = {}
    order: list[str] = []
    for post in posts:
        if post.uri not in by_uri:
            by_uri[post.uri] = list(post.tags)
            order.append(post.uri)
            continue
        have = set(by_uri[post.uri])
        for tag in post.tags:
            if tag not in have and len(by_uri[post.uri]) < MOST_TAGS:
                by_uri[post.uri].append(tag)
                have.add(tag)
    return [PostTags(uri, tuple(by_uri[uri])) for uri in order]


def load_dataset(path: str | Path) -> Dataset:
    path = Path(path)
    raw = json.loads(_open_bytes(path).decode("utf-8"))
    if not isinstance(raw, dict) or not isinstance(raw.get("posts"), list):
        raise ValueError('not a Stellar dataset export (no "posts" list)')
    version = raw.get("formatVersion", 1)
    if version != 1:
        raise ValueError(f"unsupported formatVersion {version!r} (this tool reads 1)")
    kept: list[PostTags] = []
    skipped = 0
    raw_tags = 0
    for item in raw["posts"]:
        if isinstance(item, dict) and isinstance(item.get("tags"), list):
            raw_tags += len(item["tags"])
        post = normalize_post(item)
        if post is None:
            skipped += 1
        else:
            kept.append(post)
    merged = merge_posts(kept)
    skipped += len(kept) - len(merged)
    return Dataset(
        path=path.resolve(),
        sha256=file_sha256(path),
        name=str(raw.get("name") or path.name),
        format_version=1,
        posts=merged,
        skipped=skipped,
        raw_posts=len(raw["posts"]),
        raw_tags=raw_tags,
    )


def dumps(obj: Any) -> str:
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def record_for(posts: list[PostTags], tagger: str, created_at: str) -> dict[str, Any]:
    return {
        "$type": "com.rechoraccoon.stellar.aiTags",
        "tagger": tagger,
        "posts": [p.as_record() for p in posts],
        "createdAt": created_at,
    }


def appview_body(key: str, posts: list[PostTags]) -> dict[str, Any]:
    return {"key": key, "posts": [p.as_record() for p in posts]}


def batch_bytes(posts: list[PostTags], tagger: str, key: str = "3mabcdefghijk2a") -> int:
    """Serialized size of the larger of the Space record and the AppView body."""
    record = dumps(record_for(posts, tagger, "2026-01-01T00:00:00.000Z")).encode("utf-8")
    body = dumps(appview_body(key, posts)).encode("utf-8")
    return max(len(record), len(body))


def split_batches(
    posts: list[PostTags],
    tagger: str,
    max_posts: int = BATCH_POSTS,
    max_bytes: int = BATCH_BYTES,
) -> list[list[PostTags]]:
    """Same split as TagCloud.share: 100 posts, and ~90 KB, whichever comes first.

    A single post larger than max_bytes still goes out on its own, as the app does.
    """
    batches: list[list[PostTags]] = []
    current: list[PostTags] = []
    for post in posts:
        trial = current + [post]
        too_many = len(trial) > max_posts
        too_big = current and batch_bytes(trial, tagger) > max_bytes
        if too_many or too_big:
            batches.append(current)
            current = [post]
        else:
            current = trial
    if current:
        batches.append(current)
    return batches
