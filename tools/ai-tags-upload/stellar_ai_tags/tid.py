"""AT Protocol TIDs, the same way TagCloud.newKey makes a record key."""

from __future__ import annotations

import os
import time

ABC = "234567abcdefghijklmnopqrstuvwxyz"


def new_tid(now_ms: int | None = None, rand10: int | None = None) -> str:
    if now_ms is None:
        now_ms = int(time.time() * 1000)
    if rand10 is None:
        rand10 = int.from_bytes(os.urandom(2), "big") & 1023
    n = (now_ms * 1000 << 10) | (rand10 & 1023)
    out = ["2"] * 13
    for i in range(12, -1, -1):
        out[i] = ABC[n & 31]
        n >>= 5
    return "".join(out)
