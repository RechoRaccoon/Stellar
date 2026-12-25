#!/usr/bin/env python3
"""Upload a Stellar AI tag dataset export. See README.md beside this file."""

from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from stellar_ai_tags.cli import main

if __name__ == "__main__":
    sys.exit(main())
