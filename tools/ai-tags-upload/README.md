# Upload a Stellar AI tag dataset

This tool takes a Stellar **Export Dataset** JSON (the on-device AI tagger's
file) and writes it the same way the app writes what its tagger found:

1. A private record in your Space  
   `at:space/<your DID>/com.rechoraccoon.stellar.private/tags`  
   collection `com.rechoraccoon.stellar.aiTags`
2. The same posts and tags to Stellar's AppView, `POST /mod/aiTags`, signed
   with a service-auth token for that one method

It does **not** write public `com.rechoraccoon.stellar.tags` records, and it
does **not** use the `tag-dataset` branch workflow.

AI tags only show in search after the AppView's daily update, and only when
**AI Tag Results** is on.

## What you need

- Python 3.10 or newer
- The `cryptography` package (`pip install cryptography`)
- A Bluesky / AT Protocol account whose PDS offers Spaces
- The export file (`formatVersion` 1)

## Sign in

OAuth is the same flow as Stellar on a computer: the browser opens your
server's page, and the reply comes back to `http://127.0.0.1:<port>/oauth/callback`.
The session (tokens and the DPoP key) is stored in
`~/.config/stellar-ai-tags/session.json`, readable only by you.

```
python3 tools/ai-tags-upload/upload.py login --handle you.bsky.social
python3 tools/ai-tags-upload/upload.py whoami
```

`--no-browser` prints the URL instead of opening it. `--session PATH` uses
another session file.

## Dry run

Checks the file, cleans tags, and prints how many posts, tags and batches
there are. No network.

```
python3 tools/ai-tags-upload/upload.py upload --dry-run /path/to/export.json
```

## Upload

```
python3 tools/ai-tags-upload/upload.py upload /path/to/export.json
```

Each post keeps `postUri`. Tags are sorted by `confidence` (highest first),
cleaned the way `TagCloud.clean` and AppView `anyTag` clean them, and
deduplicated. `cid`, `mediaUrl` and `confidence` are dropped. Posts with no
valid tags left are skipped.

Batches match the app: at most **100 posts** and **~90 KB** serialized, under
the PDS (~150 KB) and AppView (200 KB) caps.

For each batch the tool `putRecord`s into the Space, then sends the signed
AppView request with the **same** `key`. The key is saved before the writes,
so a retry reuses it and the AppView counts that key once.

The default `--tagger` is `stellar_dataset_import_v1`, distinct from the
on-device tagger `z3d_e621_convnext_v1`.

## Pause and resume

Ctrl-C (or SIGTERM) finishes the batch in flight, writes the checkpoint, and
exits. A second Ctrl-C stops immediately.

Progress is kept in `<dataset>.ai-tags-progress.json` (override with
`--checkpoint`). Re-run the same `upload` command to resume. The checkpoint
stores `nextIndex`, the current `key`, completed and skipped counts, the
dataset path and hash, and the tagger. A different file, tagger or batch
limit is refused unless you pass `--restart`.

## Rate limits

Defaults stay well under the PDS (1,500 writes/hour, 10,000/day) and the
AppView (4,000 AI-tag writes/day): 3 seconds between batches, 400 writes/hour,
3,000/day. Tune with `--pace`, `--writes-per-hour`, `--writes-per-day`.

- AppView `429` (`Later`): wait with backoff and retry the same key
- AppView `503` (`Back tomorrow`): save progress and exit; resume after the
  next UTC midnight (exit status 75)

## Tests

```
python3 -m unittest discover -s tools/ai-tags-upload -p 'test_*.py'
```
