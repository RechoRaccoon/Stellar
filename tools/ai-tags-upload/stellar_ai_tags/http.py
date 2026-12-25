"""Small HTTPS helper: JSON and form bodies, response headers, no extra packages."""

from __future__ import annotations

import json
import ssl
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from typing import Any, Mapping


USER_AGENT = "stellar-ai-tags-upload/1"


@dataclass
class Response:
    status: int
    headers: dict[str, str]
    body: bytes

    def text(self) -> str:
        return self.body.decode("utf-8", "replace")

    def json(self) -> Any:
        if not self.body:
            return None
        return json.loads(self.body.decode("utf-8"))

    def header(self, name: str) -> str | None:
        return self.headers.get(name.lower())


class HttpError(Exception):
    def __init__(self, status: int, message: str, body: str = "", headers: Mapping[str, str] | None = None):
        super().__init__(message)
        self.status = status
        self.body = body
        self.headers = dict(headers or {})


def _header_map(raw) -> dict[str, str]:
    out: dict[str, str] = {}
    if raw is None:
        return out
    for k, v in raw.items():
        out[k.lower()] = v
    return out


def request(
    method: str,
    url: str,
    *,
    headers: Mapping[str, str] | None = None,
    query: Mapping[str, Any] | None = None,
    json_body: Any = None,
    form: Mapping[str, str] | None = None,
    timeout: float = 60,
) -> Response:
    if query:
        q = urllib.parse.urlencode({k: v for k, v in query.items() if v is not None})
        url = url + ("&" if "?" in url else "?") + q
    data = None
    hdrs = {"User-Agent": USER_AGENT, "Accept": "application/json"}
    if headers:
        hdrs.update(headers)
    if json_body is not None:
        data = json.dumps(json_body, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/json")
    elif form is not None:
        data = urllib.parse.urlencode(form).encode("utf-8")
        hdrs.setdefault("Content-Type", "application/x-www-form-urlencoded")
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method.upper())
    ctx = ssl.create_default_context()
    try:
        with urllib.request.urlopen(req, timeout=timeout, context=ctx) as resp:
            return Response(resp.status, _header_map(resp.headers), resp.read())
    except urllib.error.HTTPError as e:
        body = e.read() if e.fp else b""
        return Response(e.code, _header_map(e.headers), body)


def error_message(resp: Response, fallback: str) -> str:
    try:
        obj = resp.json()
        if isinstance(obj, dict):
            for k in ("error_description", "message", "error"):
                v = obj.get(k)
                if isinstance(v, str) and v.strip():
                    return v
    except Exception:
        pass
    text = resp.text().strip()
    return text[:200] if text else f"{fallback} ({resp.status})"
