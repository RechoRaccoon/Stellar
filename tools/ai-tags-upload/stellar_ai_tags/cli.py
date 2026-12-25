"""Command-line interface for the AI tag dataset upload."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from .checkpoint import default_checkpoint_path
from .client import StellarClient, space_of
from .dataset import BATCH_BYTES, BATCH_POSTS, load_dataset
from .oauth import default_session_path, load_session, login
from .tags import DEFAULT_TAGGER, ON_DEVICE_TAGGER
from .upload import DEFAULT_PACE_SECONDS, DEFAULT_WRITES_PER_DAY, DEFAULT_WRITES_PER_HOUR, Uploader


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="stellar-ai-tags",
        description=(
            "Upload a Stellar AI tag dataset export into your private Space and "
            "Stellar's AppView as official AI tags. Pause with Ctrl-C; re-run to resume."
        ),
    )
    p.add_argument("--session", type=Path, default=None, help="OAuth session file (default: ~/.config/stellar-ai-tags/session.json)")
    sub = p.add_subparsers(dest="cmd", required=True)

    login_p = sub.add_parser("login", help="Sign in with AT Protocol OAuth (Spaces)")
    login_p.add_argument("--handle", required=True, help="Your handle or DID")
    login_p.add_argument("--no-browser", action="store_true", help="Print the sign-in URL without opening a browser")
    login_p.add_argument("--timeout", type=float, default=300, help="Seconds to wait for the browser to come back")

    sub.add_parser("whoami", help="Show the signed-in account")

    up = sub.add_parser("upload", help="Upload a dataset export")
    up.add_argument("dataset", type=Path, help="Path to the export JSON (or .json.gz)")
    up.add_argument("--dry-run", action="store_true", help="Validate and print counts; no network calls")
    up.add_argument("--checkpoint", type=Path, default=None, help="Progress file (default: <dataset>.ai-tags-progress.json)")
    up.add_argument("--restart", action="store_true", help="Ignore an existing checkpoint and start from the first batch")
    up.add_argument(
        "--tagger",
        default=DEFAULT_TAGGER,
        help=f"Tagger id written on each record (default: {DEFAULT_TAGGER}; on-device is {ON_DEVICE_TAGGER})",
    )
    up.add_argument("--pace", type=float, default=DEFAULT_PACE_SECONDS, help="Seconds to wait between batches")
    up.add_argument("--writes-per-hour", type=int, default=DEFAULT_WRITES_PER_HOUR)
    up.add_argument("--writes-per-day", type=int, default=DEFAULT_WRITES_PER_DAY)
    up.add_argument("--batch-posts", type=int, default=BATCH_POSTS)
    up.add_argument("--batch-bytes", type=int, default=BATCH_BYTES)
    return p


def session_path(args) -> Path:
    return args.session or default_session_path()


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    path = session_path(args)

    if args.cmd == "login":
        session = login(args.handle, path, open_browser=not args.no_browser, timeout=args.timeout)
        print(f"Signed in as {session.handle} ({session.did})")
        print(f"Session saved to {path}")
        return 0

    if args.cmd == "whoami":
        session = load_session(path)
        print(f"{session.handle} ({session.did})")
        print(f"PDS {session.pds}")
        print("Spaces: yes" if session.has_spaces else "Spaces: no")
        return 0

    if args.cmd == "upload":
        if args.tagger == ON_DEVICE_TAGGER:
            print(
                f"Refusing tagger {ON_DEVICE_TAGGER!r}: that name is the on-device tagger. "
                f"Pass a different --tagger (default {DEFAULT_TAGGER}).",
                file=sys.stderr,
            )
            return 2
        dataset = load_dataset(args.dataset)
        checkpoint = args.checkpoint or default_checkpoint_path(dataset.path)
        writer = None
        space = ""
        if not args.dry_run:
            session = load_session(path)
            if not session.has_spaces:
                print("This sign-in has no private Spaces; AI tags can only be written there.", file=sys.stderr)
                return 2
            writer = StellarClient(session, session_path=path)
            space = space_of(session.did)
        uploader = Uploader(
            writer,
            dataset,
            tagger=args.tagger,
            checkpoint_path=checkpoint,
            space=space,
            pace_seconds=args.pace,
            writes_per_hour=args.writes_per_hour,
            writes_per_day=args.writes_per_day,
            batch_posts=args.batch_posts,
            batch_limit_bytes=args.batch_bytes,
        )
        if args.dry_run:
            uploader.dry_run()
            return 0
        uploader.install_signals()
        result = uploader.run(restart=args.restart)
        if result.back_tomorrow:
            return 75
        if result.paused:
            print(f"Paused. Resume with the same command. Checkpoint: {checkpoint}")
            return 0
        print(
            f"Done: {result.posts} posts, {result.tags} tags, {result.batches} batches. "
            f"Checkpoint: {checkpoint}"
        )
        return 0

    return 2
