"""PDS Space writes and signed AppView POST /mod/aiTags, matching the app."""

from __future__ import annotations

import time
from typing import Any, Callable

from .http import HttpError, error_message, request
from .oauth import DpopNonces, Session, dpop_proof, refresh_session

APPVIEW_URL = "https://stellar-appview.creatorharbor.workers.dev"
APPVIEW_SERVICE = "did:web:stellar-appview.creatorharbor.workers.dev"
APPVIEW_METHOD = "com.rechoraccoon.stellar.mod."
AI_COLLECTION = "com.rechoraccoon.stellar.aiTags"
SPACE_TYPE = "com.rechoraccoon.stellar.private"


def space_of(did: str) -> str:
    return f"at:space/{did}/{SPACE_TYPE}/tags"


class BackTomorrow(Exception):
    """AppView 503: the day's AI-tag budget is gone."""


class Later(Exception):
    """AppView 429, or a PDS rate limit: wait and try the same key again."""


class StellarClient:
    def __init__(
        self,
        session: Session,
        session_path=None,
        http: Callable[..., Any] | None = None,
        sleep: Callable[[float], None] = time.sleep,
    ):
        self.session = session
        self.session_path = session_path
        self.http = http or request
        self.sleep = sleep
        self.nonces = DpopNonces()
        self._service_token: tuple[str, float] | None = None
        self._space_ready = ""

    def _ensure_fresh(self) -> None:
        if self.session.expires_at - time.time() < 60:
            refresh_session(self.session, self.session_path)

    def pds(self, method: str, nsid: str, *, query: dict | None = None, json_body: Any = None) -> Any:
        self._ensure_fresh()
        url = f"{self.session.pds}/xrpc/{nsid}"
        return self._dpop(method, url, query=query, json_body=json_body)

    def _dpop(self, method: str, url: str, *, query: dict | None = None, json_body: Any = None, retried_auth=False, retried_nonce=False):
        token = self.session.access
        proof = dpop_proof(self.session.key, method, url if not query else url, self.nonces.get(url), token)
        # htu must be the URL without query; dpop_proof already strips it.
        headers = {"Authorization": f"DPoP {token}", "DPoP": proof}
        resp = self.http(method, url, headers=headers, query=query, json_body=json_body)
        self.nonces.remember(url, resp.headers)
        wants_nonce = resp.status in (400, 401) and (
            "use_dpop_nonce" in resp.text()
            or "use_dpop_nonce" in (resp.header("www-authenticate") or "")
        )
        if wants_nonce and not retried_nonce:
            return self._dpop(method, url, query=query, json_body=json_body, retried_auth=retried_auth, retried_nonce=True)
        if resp.status == 401 and not retried_auth:
            refresh_session(self.session, self.session_path)
            return self._dpop(method, url, query=query, json_body=json_body, retried_auth=True, retried_nonce=retried_nonce)
        return resp

    def space_ensure(self, space: str) -> None:
        if self._space_ready == space:
            return
        get = self.pds("GET", "com.atproto.space.getSpace", query={"space": space})
        if get.status == 200:
            self._space_ready = space
            return
        body = get.text()
        if get.status not in (400, 404):
            self._space_error("Space", get.status, body)
        parts = space.removeprefix("at:space/").split("/")
        made = self.pds(
            "POST",
            "com.atproto.space.createSpace",
            json_body={
                "spaceType": parts[1] if len(parts) > 1 else "",
                "skey": parts[2] if len(parts) > 2 else "tags",
                "policy": {"$type": "com.atproto.personalspace.policy"},
            },
        )
        if made.status >= 400 and "SpaceAlreadyExists" not in made.text():
            self._space_error("Space", made.status, made.text())
        self._space_ready = space

    def space_put_record(self, space: str, rkey: str, record: dict[str, Any]) -> str:
        self.space_ensure(space)
        resp = self.pds(
            "POST",
            "com.atproto.space.putRecord",
            json_body={
                "space": space,
                "repo": self.session.did,
                "collection": AI_COLLECTION,
                "rkey": rkey,
                "validate": False,
                "record": record,
            },
        )
        if resp.status == 429:
            raise Later("PDS rate limited the write")
        if resp.status >= 400:
            self._space_error("Private write", resp.status, resp.text())
        obj = resp.json() or {}
        cid = obj.get("cid")
        if not cid:
            raise RuntimeError("Private write: empty reply")
        return str(cid)

    def _space_error(self, what: str, code: int, body: str) -> None:
        missing = (
            code == 501
            or (code == 404 and "MethodNotImplemented" in body)
            or "MethodNotImplemented" in body
            or "InsufficientScope" in body
            or "ScopeMissing" in body
            or code == 403
        )
        if missing:
            raise RuntimeError("Your PDS doesn't offer private spaces yet, or this sign-in wasn't given them")
        raise HttpError(code, f"{what} {code}: {body[:120]}", body)

    def service_token(self, name: str = "aiTags") -> str:
        now = time.time()
        if self._service_token and self._service_token[1] - 60 > now:
            return self._service_token[0]
        exp = int(now) + 5 * 60
        resp = self.pds(
            "GET",
            "com.atproto.server.getServiceAuth",
            query={"aud": APPVIEW_SERVICE, "lxm": APPVIEW_METHOD + name, "exp": exp},
        )
        if resp.status >= 400:
            raise RuntimeError(error_message(resp, "Sign-in check"))
        token = (resp.json() or {}).get("token")
        if not token:
            raise RuntimeError("Sign-in check: empty reply")
        self._service_token = (str(token), float(exp))
        return str(token)

    def submit_ai_tags(self, key: str, posts: list[dict[str, Any]]) -> None:
        token = self.service_token("aiTags")
        url = f"{APPVIEW_URL}/mod/aiTags"
        resp = self.http(
            "POST",
            url,
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
            json_body={"key": key, "posts": posts},
        )
        text = resp.text()
        err = ""
        try:
            err = str((resp.json() or {}).get("error") or "")
        except Exception:
            err = text
        if resp.status == 503 or err == "Back tomorrow":
            raise BackTomorrow(err or "Back tomorrow")
        if resp.status == 429 or err == "Later":
            raise Later(err or "Later")
        if resp.status == 401:
            self._service_token = None
            token = self.service_token("aiTags")
            resp = self.http(
                "POST",
                url,
                headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
                json_body={"key": key, "posts": posts},
            )
            if resp.status == 503:
                raise BackTomorrow("Back tomorrow")
            if resp.status == 429:
                raise Later("Later")
        if resp.status >= 400:
            raise HttpError(resp.status, error_message(resp, "AppView"), resp.text(), resp.headers)
