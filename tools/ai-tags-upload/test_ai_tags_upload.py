#!/usr/bin/env python3
"""Unit tests for the AI tag dataset upload tool."""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from stellar_ai_tags.checkpoint import (  # noqa: E402
    Checkpoint,
    assert_resume_compatible,
    load_checkpoint,
    save_checkpoint,
)
from stellar_ai_tags.client import BackTomorrow, Later  # noqa: E402
from stellar_ai_tags.dataset import (  # noqa: E402
    BATCH_BYTES,
    PostTags,
    batch_bytes,
    load_dataset,
    normalize_post,
    split_batches,
)
from stellar_ai_tags.tags import DEFAULT_TAGGER, ON_DEVICE_TAGGER, any_tag, clean_tag, tag_cloud_clean  # noqa: E402
from stellar_ai_tags.tid import new_tid  # noqa: E402
from stellar_ai_tags.upload import Uploader  # noqa: E402

DID = "did:plc:" + "a" * 24
URI = f"at://{DID}/app.bsky.feed.post/3mabcdefghijk2a"
URI2 = f"at://{DID}/app.bsky.feed.post/3mabcdefghijk2b"


def export_file(posts, name="sample") -> Path:
    tmp = Path(tempfile.mkdtemp()) / "export.json"
    tmp.write_text(
        json.dumps({"formatVersion": 1, "name": name, "exportedAt": 1, "posts": posts}),
        encoding="utf-8",
    )
    return tmp


class FakeWriter:
    def __init__(self, fail_appview=None):
        self.space_writes = []
        self.appview = []
        self.fail_appview = list(fail_appview or [])

    def space_put_record(self, space, rkey, record):
        self.space_writes.append((space, rkey, record))
        return "bafy"

    def submit_ai_tags(self, key, posts):
        if self.fail_appview:
            raise self.fail_appview.pop(0)
        self.appview.append((key, posts))


class TagCleanTests(unittest.TestCase):
    def test_matches_app_and_appview(self):
        self.assertEqual(clean_tag("  #Red Panda "), "red_panda")
        self.assertEqual(clean_tag("male/male"), "male/male")
        self.assertEqual(clean_tag("name_(artist)"), "name_(artist)")
        self.assertIsNone(clean_tag("-not"))
        self.assertIsNone(clean_tag("~either"))
        self.assertIsNone(clean_tag("@who"))
        self.assertIsNone(clean_tag("ai:foo"))
        self.assertIsNone(clean_tag("user:bar"))
        self.assertIsNone(clean_tag("a|b"))
        self.assertIsNone(clean_tag('a"b'))
        self.assertIsNone(clean_tag("a\\b"))
        self.assertIsNone(clean_tag(""))
        self.assertIsNone(clean_tag("x" * 65))
        self.assertEqual(tag_cloud_clean("#Sunset"), "sunset")
        self.assertEqual(any_tag("Sunset"), "sunset")

    def test_default_tagger_is_not_on_device(self):
        self.assertNotEqual(DEFAULT_TAGGER, ON_DEVICE_TAGGER)
        self.assertEqual(ON_DEVICE_TAGGER, "z3d_e621_convnext_v1")


class DatasetTests(unittest.TestCase):
    def test_sorts_cleans_dedupes_and_drops_extra_fields(self):
        post = normalize_post(
            {
                "postUri": URI,
                "cid": "bafy",
                "mediaUrl": "https://example/x.jpg",
                "tags": [
                    {"name": "low", "confidence": 0.1},
                    {"name": "#High Tag", "confidence": 0.9},
                    {"name": "high_tag", "confidence": 0.8},
                    {"name": "-nope", "confidence": 0.99},
                    {"name": "mid", "confidence": 0.5},
                ],
            }
        )
        self.assertIsNotNone(post)
        self.assertEqual(post.uri, URI)
        self.assertEqual(post.tags, ("high_tag", "mid", "low"))
        self.assertEqual(post.as_record(), {"uri": URI, "tags": ["high_tag", "mid", "low"]})

    def test_skips_posts_with_no_valid_tags(self):
        self.assertIsNone(normalize_post({"postUri": URI, "tags": [{"name": "@x", "confidence": 1}]}))
        self.assertIsNone(normalize_post({"postUri": "not-a-uri", "tags": [{"name": "ok", "confidence": 1}]}))

    def test_load_dataset_counts_skips(self):
        path = export_file(
            [
                {"postUri": URI, "cid": "c", "mediaUrl": "u", "tags": [{"name": "Fox", "confidence": 0.7}]},
                {"postUri": URI2, "tags": [{"name": "@@@", "confidence": 1}]},
            ]
        )
        ds = load_dataset(path)
        self.assertEqual(len(ds.posts), 1)
        self.assertEqual(ds.posts[0].tags, ("fox",))
        self.assertEqual(ds.skipped, 1)
        self.assertEqual(ds.raw_posts, 2)
        self.assertEqual(ds.raw_tags, 2)


class BatchTests(unittest.TestCase):
    def test_splits_at_100_posts(self):
        posts = [PostTags(f"at://{DID}/app.bsky.feed.post/3m{i:011d}xx", ("tag",)) for i in range(101)]
        # rkeys in POST_URI are [A-Za-z0-9.~-]; digits are fine.
        posts = [
            PostTags(f"at://{DID}/app.bsky.feed.post/k{i}", ("tag",))
            for i in range(101)
        ]
        batches = split_batches(posts, DEFAULT_TAGGER)
        self.assertEqual(len(batches), 2)
        self.assertEqual(len(batches[0]), 100)
        self.assertEqual(len(batches[1]), 1)

    def test_splits_near_90kb(self):
        fat = tuple(f"tag_{i:03d}_" + ("x" * 50) for i in range(40))
        posts = [PostTags(f"at://{DID}/app.bsky.feed.post/p{i}", fat) for i in range(80)]
        batches = split_batches(posts, DEFAULT_TAGGER)
        self.assertGreater(len(batches), 1)
        for batch in batches:
            if len(batch) > 1:
                self.assertLessEqual(batch_bytes(batch, DEFAULT_TAGGER), BATCH_BYTES)
            self.assertLessEqual(len(batch), 100)
        self.assertEqual(sum(len(b) for b in batches), 80)


class CheckpointTests(unittest.TestCase):
    def test_atomic_save_and_resume_fields(self):
        folder = Path(tempfile.mkdtemp())
        path = folder / "progress.json"
        cp = Checkpoint(
            dataset="/tmp/export.json",
            dataset_hash="abc",
            tagger=DEFAULT_TAGGER,
            next_index=100,
            next_batch=1,
            key="3mabcdefghijk2a",
            completed_posts=100,
            skipped_posts=2,
            completed_batches=1,
        )
        save_checkpoint(path, cp)
        loaded = load_checkpoint(path)
        self.assertIsNotNone(loaded)
        self.assertEqual(loaded.next_index, 100)
        self.assertEqual(loaded.key, "3mabcdefghijk2a")
        self.assertEqual(loaded.completed_posts, 100)
        self.assertEqual(loaded.skipped_posts, 2)
        self.assertEqual(loaded.dataset_hash, "abc")
        self.assertEqual(loaded.tagger, DEFAULT_TAGGER)
        raw = json.loads(path.read_text())
        self.assertEqual(raw["nextIndex"], 100)
        self.assertFalse(any(folder.glob("*.tmp")))

    def test_resume_refuses_other_hash_or_tagger(self):
        cp = Checkpoint(dataset="x", dataset_hash="aaa", tagger=DEFAULT_TAGGER)
        with self.assertRaises(ValueError):
            assert_resume_compatible(cp, dataset_hash="bbb", tagger=DEFAULT_TAGGER, batch_posts=100, batch_bytes=90_000)
        with self.assertRaises(ValueError):
            assert_resume_compatible(cp, dataset_hash="aaa", tagger="other", batch_posts=100, batch_bytes=90_000)


class UploadTests(unittest.TestCase):
    def _uploader(self, writer, path, checkpoint, **kw):
        ds = load_dataset(path)
        sleeps = []
        up = Uploader(
            writer,
            ds,
            tagger=DEFAULT_TAGGER,
            checkpoint_path=checkpoint,
            space=f"at:space/{DID}/com.rechoraccoon.stellar.private/tags",
            pace_seconds=0,
            sleep=lambda s: sleeps.append(s),
            log=lambda *_: None,
            new_key=kw.pop("new_key", lambda: "3mkeykeykeyk2a"),
            **kw,
        )
        up._sleeps = sleeps
        return up

    def test_dry_run_does_not_need_a_writer(self):
        path = export_file([{"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]}])
        ds = load_dataset(path)
        up = Uploader(None, ds, tagger=DEFAULT_TAGGER, checkpoint_path=path.with_suffix(".progress"), space="", log=lambda *_: None)
        result = up.dry_run()
        self.assertTrue(result.dry_run)
        self.assertEqual(result.posts, 1)
        self.assertEqual(result.batches, 1)
        self.assertEqual(result.tags, 1)

    def test_writes_space_then_appview_with_same_key(self):
        path = export_file([{"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]}])
        writer = FakeWriter()
        checkpoint = path.with_name("progress.json")
        result = self._uploader(writer, path, checkpoint).run()
        self.assertEqual(result.posts, 1)
        self.assertEqual(len(writer.space_writes), 1)
        self.assertEqual(len(writer.appview), 1)
        self.assertEqual(writer.space_writes[0][1], writer.appview[0][0])
        record = writer.space_writes[0][2]
        self.assertEqual(record["$type"], "com.rechoraccoon.stellar.aiTags")
        self.assertEqual(record["tagger"], DEFAULT_TAGGER)
        self.assertEqual(record["posts"], [{"uri": URI, "tags": ["fox"]}])
        self.assertNotIn("cid", json.dumps(record))

    def test_retries_reuse_the_same_key(self):
        path = export_file([{"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]}])
        writer = FakeWriter(fail_appview=[Later("Later")])
        checkpoint = path.with_name("progress.json")
        keys = iter(["3mfirstkeyyy2a", "3motherkeyyy2b"])
        result = self._uploader(writer, path, checkpoint, new_key=lambda: next(keys)).run()
        self.assertEqual(result.posts, 1)
        self.assertEqual([w[1] for w in writer.space_writes], ["3mfirstkeyyy2a", "3mfirstkeyyy2a"])
        self.assertEqual(writer.appview[0][0], "3mfirstkeyyy2a")

    def test_resume_continues_from_checkpoint(self):
        posts = [
            {"postUri": f"at://{DID}/app.bsky.feed.post/p{i}", "tags": [{"name": "fox", "confidence": 1}]}
            for i in range(3)
        ]
        path = export_file(posts)
        writer = FakeWriter()
        checkpoint = path.with_name("progress.json")
        up = self._uploader(writer, path, checkpoint, batch_posts=1)
        up.pause_requested = False

        original_write = up._write_batch
        calls = {"n": 0}

        def once(key, batch):
            calls["n"] += 1
            original_write(key, batch)
            if calls["n"] == 1:
                up.pause_requested = True

        up._write_batch = once
        paused = up.run()
        self.assertTrue(paused.paused)
        self.assertEqual(paused.posts, 1)
        loaded = load_checkpoint(checkpoint)
        self.assertEqual(loaded.next_batch, 1)
        self.assertEqual(loaded.key, "")

        writer2 = FakeWriter()
        up2 = self._uploader(writer2, path, checkpoint, batch_posts=1)
        done = up2.run()
        self.assertFalse(done.paused)
        self.assertEqual(done.posts, 3)
        self.assertEqual(len(writer2.space_writes), 2)

    def test_in_flight_key_is_reused_after_crash(self):
        path = export_file([{"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]}])
        ds = load_dataset(path)
        checkpoint = path.with_name("progress.json")
        save_checkpoint(
            checkpoint,
            Checkpoint(
                dataset=str(ds.path),
                dataset_hash=ds.sha256,
                tagger=DEFAULT_TAGGER,
                next_index=0,
                next_batch=0,
                key="3msavedkeyyy2a",
                skipped_posts=ds.skipped,
            ),
        )
        writer = FakeWriter()
        self._uploader(writer, path, checkpoint, new_key=lambda: "3mnewkeyyyyy2b").run()
        self.assertEqual(writer.space_writes[0][1], "3msavedkeyyy2a")
        self.assertEqual(writer.appview[0][0], "3msavedkeyyy2a")

    def test_429_backs_off_and_retries(self):
        path = export_file([{"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]}])
        writer = FakeWriter(fail_appview=[Later("Later"), Later("Later")])
        checkpoint = path.with_name("progress.json")
        up = self._uploader(writer, path, checkpoint)
        up.run()
        self.assertEqual(len(writer.appview), 1)
        self.assertGreaterEqual(len(up._sleeps), 2)
        self.assertEqual(up._sleeps[0], 5.0)
        self.assertEqual(up._sleeps[1], 10.0)

    def test_503_saves_progress_and_stops(self):
        path = export_file(
            [
                {"postUri": URI, "tags": [{"name": "fox", "confidence": 1}]},
                {"postUri": URI2, "tags": [{"name": "tree", "confidence": 1}]},
            ]
        )
        writer = FakeWriter(fail_appview=[BackTomorrow("Back tomorrow")])
        checkpoint = path.with_name("progress.json")
        result = self._uploader(writer, path, checkpoint, batch_posts=1).run()
        self.assertTrue(result.back_tomorrow)
        self.assertEqual(result.posts, 0)
        loaded = load_checkpoint(checkpoint)
        self.assertEqual(loaded.next_batch, 0)
        self.assertTrue(loaded.key)
        self.assertEqual(len(writer.appview), 0)

        writer2 = FakeWriter()
        done = self._uploader(writer2, path, checkpoint, batch_posts=1).run()
        self.assertFalse(done.back_tomorrow)
        self.assertEqual(done.posts, 2)
        self.assertEqual(writer2.space_writes[0][1], loaded.key)


class TidTests(unittest.TestCase):
    def test_tid_shape(self):
        key = new_tid(1_700_000_000_000, 7)
        self.assertEqual(len(key), 13)
        self.assertTrue(all(c in "234567abcdefghijklmnopqrstuvwxyz" for c in key))


if __name__ == "__main__":
    unittest.main()
