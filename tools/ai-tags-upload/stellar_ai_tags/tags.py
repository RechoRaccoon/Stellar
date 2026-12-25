"""Tag names, written the way Stellar and its AppView write them.

The app cleans with TagCloud.clean; the AppView keeps a tag only if
records.js anyTag accepts it. A name that either would drop is left out
here, so what is written is what will be counted.
"""

from __future__ import annotations

import re
import unicodedata

# On-device tagger (AiTaggers.CURRENT without the "ai:" prefix). A bulk
# import uses a different name so the two stay distinguishable.
ON_DEVICE_TAGGER = "z3d_e621_convnext_v1"
DEFAULT_TAGGER = "stellar_dataset_import_v1"

_WS = re.compile(r"\s+")
# AppView anyTag: no whitespace, no Unicode "other" (\\p{C}), and none of | " \\.
_ANY_TAG = re.compile(r'^(?![-~@]|(?:ai|user):)[^\s|"\\]{1,64}$')


def _normalize(typed: str) -> str:
    t = typed.strip()
    if t.startswith("#"):
        t = t[1:]
    return _WS.sub("_", t.lower())


def tag_cloud_clean(typed: str) -> str | None:
    """Same rules as TagCloud.clean in the app."""
    if not isinstance(typed, str):
        return None
    t = _normalize(typed)
    if not (1 <= len(t) <= 64):
        return None
    if t[0] in "-~@":
        return None
    if t.startswith("ai:") or t.startswith("user:"):
        return None
    if any(_iso_control(c) or c in '|"\\' for c in t):
        return None
    return t


def _iso_control(c: str) -> bool:
    o = ord(c)
    return o <= 0x1F or 0x7F <= o <= 0x9F


def any_tag(typed: str) -> str | None:
    """Same rules as AppView records.js anyTag."""
    if not isinstance(typed, str):
        return None
    t = _normalize(typed)
    if not _ANY_TAG.match(t):
        return None
    if any(unicodedata.category(c).startswith("C") for c in t):
        return None
    return t


def clean_tag(typed: str) -> str | None:
    """A tag both the app and the AppView will keep, or None."""
    cloud = tag_cloud_clean(typed)
    if cloud is None:
        return None
    return any_tag(cloud)
