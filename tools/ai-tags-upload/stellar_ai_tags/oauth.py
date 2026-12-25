"""AT Protocol OAuth with DPoP, matching Stellar's desktop sign-in.

Uses Stellar's published native client (loopback redirect on 127.0.0.1) and
asks for the private-space scope AI tags are written with. Tokens stay in a
local session file only this user can read.
"""

from __future__ import annotations

import base64
import hashlib
import json
import os
import secrets
import threading
import time
import webbrowser
from dataclasses import asdict, dataclass
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlencode, urlparse

from .http import error_message, request

try:
    from cryptography.hazmat.primitives import hashes
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.hazmat.primitives.asymmetric.utils import decode_dss_signature
except ImportError as e:  # pragma: no cover
    raise SystemExit("This tool needs the Python package cryptography (pip install cryptography)") from e

CLIENT_ID = "https://rechoraccoon.github.io/Stellar/oauth-client-metadata.json"
# Same private-space grant Stellar asks for; chat/Colibri aren't needed here.
SCOPE = (
    "atproto transition:generic "
    "space:com.rechoraccoon.stellar.private?collection=*&manage=create&manage=update"
)
# If a server wants every scope the client document lists, retry with that set.
SCOPE_FULL = (
    "atproto transition:generic transition:chat.bsky "
    "space:com.rechoraccoon.stellar.private?collection=*&manage=create&manage=update "
    "include:social.colibri.beta.permissionMessaging?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.actor.listCommunities?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.polyfill.getStatus?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.polyfill.applyWrites?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.polyfill.uploadBlob?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.actor.getPreferences?aud=did:web:api.colibri.social#colibri_appview "
    "rpc:social.colibri.beta.actor.putSettings?aud=did:web:api.colibri.social#colibri_appview "
    "space:social.colibri.beta.actor.preferences?collection=social.colibri.beta.actor.settings"
)
DEFAULT_ENTRYWAY = "https://bsky.social"


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def unb64url(text: str) -> bytes:
    pad = "=" * ((4 - len(text) % 4) % 4)
    return base64.urlsafe_b64decode(text + pad)


def default_session_path() -> Path:
    root = os.environ.get("STELLAR_AI_TAGS_HOME")
    if root:
        return Path(root) / "session.json"
    xdg = os.environ.get("XDG_CONFIG_HOME")
    base = Path(xdg) if xdg else Path.home() / ".config"
    return base / "stellar-ai-tags" / "session.json"


@dataclass
class DpopKey:
    d: bytes
    x: bytes
    y: bytes

    @classmethod
    def generate(cls) -> "DpopKey":
        key = ec.generate_private_key(ec.SECP256R1())
        d = key.private_numbers().private_value.to_bytes(32, "big")
        pub = key.public_key().public_numbers()
        return cls(d, pub.x.to_bytes(32, "big"), pub.y.to_bytes(32, "big"))

    def private_key(self):
        return ec.derive_private_key(int.from_bytes(self.d, "big"), ec.SECP256R1())


class DpopNonces:
    def __init__(self) -> None:
        self._nonces: dict[str, str] = {}

    @staticmethod
    def origin(url: str) -> str:
        p = urlparse(url)
        return f"{p.scheme}://{p.netloc}"

    def get(self, url: str) -> str | None:
        return self._nonces.get(self.origin(url))

    def remember(self, url: str, headers: dict[str, str]) -> None:
        n = headers.get("dpop-nonce")
        if n:
            self._nonces[self.origin(url)] = n


def dpop_proof(key: DpopKey, method: str, url: str, nonce: str | None, access_token: str | None) -> str:
    header = {"typ": "dpop+jwt", "alg": "ES256", "jwk": {"kty": "EC", "crv": "P-256", "x": b64url(key.x), "y": b64url(key.y)}}
    payload: dict[str, Any] = {
        "jti": b64url(secrets.token_bytes(16)),
        "htm": method.upper(),
        "htu": url.split("?", 1)[0].split("#", 1)[0],
        "iat": int(time.time()),
    }
    if nonce:
        payload["nonce"] = nonce
    if access_token:
        payload["ath"] = b64url(hashlib.sha256(access_token.encode("utf-8")).digest())
    signing = b64url(json.dumps(header, separators=(",", ":")).encode()) + "." + b64url(
        json.dumps(payload, separators=(",", ":")).encode()
    )
    der = key.private_key().sign(signing.encode("ascii"), ec.ECDSA(hashes.SHA256()))
    r, s = decode_dss_signature(der)
    sig = r.to_bytes(32, "big") + s.to_bytes(32, "big")
    return signing + "." + b64url(sig)


@dataclass
class Session:
    did: str
    handle: str
    pds: str
    issuer: str
    token_endpoint: str
    revocation_endpoint: str | None
    client_id: str
    d: str
    x: str
    y: str
    access: str
    refresh: str
    expires_at: float
    scope: str

    @property
    def key(self) -> DpopKey:
        return DpopKey(unb64url(self.d), unb64url(self.x), unb64url(self.y))

    @property
    def has_spaces(self) -> bool:
        return any(s.startswith("space:") for s in self.scope.split())

    def to_json(self) -> dict[str, Any]:
        return asdict(self)

    @classmethod
    def from_json(cls, raw: dict[str, Any]) -> "Session":
        return cls(
            did=raw["did"],
            handle=raw.get("handle") or raw["did"],
            pds=raw["pds"].rstrip("/"),
            issuer=raw["issuer"],
            token_endpoint=raw["token_endpoint"],
            revocation_endpoint=raw.get("revocation_endpoint"),
            client_id=raw.get("client_id") or CLIENT_ID,
            d=raw["d"],
            x=raw["x"],
            y=raw["y"],
            access=raw["access"],
            refresh=raw.get("refresh") or "",
            expires_at=float(raw.get("expires_at") or 0),
            scope=raw.get("scope") or "",
        )


def save_session(path: Path, session: Session) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(session.to_json(), indent=2) + "\n", encoding="utf-8")
    os.chmod(tmp, 0o600)
    os.replace(tmp, path)
    os.chmod(path, 0o600)


def load_session(path: Path) -> Session:
    if not path.is_file():
        raise FileNotFoundError(f"not signed in ({path} is missing); run login first")
    return Session.from_json(json.loads(path.read_text(encoding="utf-8")))


def _get_json(url: str) -> dict[str, Any]:
    resp = request("GET", url)
    if resp.status != 200:
        raise RuntimeError(error_message(resp, f"GET {url} failed"))
    obj = resp.json()
    if not isinstance(obj, dict):
        raise RuntimeError(f"{url} didn't return a JSON object")
    return obj


def resolve_handle(handle: str) -> str:
    handle = handle.strip().lstrip("@").lower()
    if handle.startswith("did:"):
        return handle
    resp = request("GET", "https://public.api.bsky.app/xrpc/com.atproto.identity.resolveHandle", query={"handle": handle})
    if resp.status == 200:
        did = (resp.json() or {}).get("did")
        if isinstance(did, str) and did.startswith("did:"):
            return did
    well = request("GET", f"https://{handle}/.well-known/atproto-did")
    if well.status == 200:
        text = well.text().strip()
        if text.startswith("did:"):
            return text.split()[0]
    raise RuntimeError(f"Couldn't find that handle ({handle})")


def pds_of(did: str) -> str:
    if did.startswith("did:plc:"):
        url = f"https://plc.directory/{did}"
    elif did.startswith("did:web:"):
        host = did.removeprefix("did:web:").split(":", 1)[0].replace("%3A", ":")
        url = f"https://{host}/.well-known/did.json"
    else:
        raise RuntimeError(f"Unsupported DID method: {did}")
    doc = _get_json(url)
    for svc in doc.get("service") or []:
        if isinstance(svc, dict) and svc.get("id") in ("#atproto_pds", f"{did}#atproto_pds"):
            endpoint = svc.get("serviceEndpoint")
            if isinstance(endpoint, str) and endpoint.startswith("https://"):
                return endpoint.rstrip("/")
    raise RuntimeError("No PDS service found in DID document")


def handle_of(did: str) -> str:
    try:
        if did.startswith("did:plc:"):
            doc = _get_json(f"https://plc.directory/{did}")
        elif did.startswith("did:web:"):
            host = did.removeprefix("did:web:").split(":", 1)[0]
            doc = _get_json(f"https://{host}/.well-known/did.json")
        else:
            return did
        for aka in doc.get("alsoKnownAs") or []:
            if isinstance(aka, str) and aka.startswith("at://"):
                return aka.removeprefix("at://")
    except Exception:
        pass
    return did


def auth_server_for(pds_url: str) -> str:
    meta = _get_json(pds_url.rstrip("/") + "/.well-known/oauth-protected-resource")
    servers = meta.get("authorization_servers") or []
    if not servers or not isinstance(servers[0], str) or not servers[0].startswith("https://"):
        raise RuntimeError("That account's server doesn't support signing in this way yet")
    return servers[0].rstrip("/")


def auth_server_metadata(server: str) -> dict[str, Any]:
    meta = _get_json(server.rstrip("/") + "/.well-known/oauth-authorization-server")
    if str(meta.get("issuer") or "").rstrip("/") != server.rstrip("/"):
        raise RuntimeError("The sign-in server didn't answer properly")
    return meta


class OAuthClient:
    def __init__(self) -> None:
        self.nonces = DpopNonces()

    def post_form(self, url: str, form: dict[str, str], key: DpopKey) -> Any:
        attempt = 0
        while True:
            proof = dpop_proof(key, "POST", url, self.nonces.get(url), None)
            resp = request("POST", url, headers={"DPoP": proof}, form=form)
            self.nonces.remember(url, resp.headers)
            if attempt == 0 and resp.status == 400 and "use_dpop_nonce" in resp.text():
                attempt += 1
                continue
            return resp


def _wait_for_callback(port_holder: dict, expected_state: str, timeout: float) -> str:
    done = threading.Event()
    result: dict[str, str] = {}

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_args) -> None:
            return

        def do_GET(self) -> None:  # noqa: N802
            parsed = urlparse(self.path)
            if parsed.path != "/oauth/callback":
                self.send_response(404)
                self.end_headers()
                self.wfile.write(b"Not found")
                return
            page = (
                "<!doctype html><meta charset=utf-8><title>Stellar</title>"
                "<body style=\"background:#000;color:#fff;font-family:sans-serif;"
                "display:flex;align-items:center;justify-content:center;height:100vh;margin:0\">"
                "<p>You can go back to the terminal now.</p></body>"
            ).encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(page)))
            self.end_headers()
            self.wfile.write(page)
            result["url"] = f"http://127.0.0.1:{port_holder['port']}{self.path}"
            done.set()

    server = HTTPServer(("127.0.0.1", 0), Handler)
    port_holder["port"] = server.server_address[1]
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    port_holder["ready"].set()
    if not done.wait(timeout):
        server.shutdown()
        raise RuntimeError("Sign-in timed out waiting for the browser to come back")
    server.shutdown()
    url = result.get("url") or ""
    qs = parse_qs(urlparse(url).query)
    if (qs.get("state") or [""])[0] != expected_state:
        raise RuntimeError("That sign-in has expired. Try again.")
    return url


def login(handle: str, session_path: Path, *, open_browser: bool = True, timeout: float = 300) -> Session:
    typed = handle.strip().lstrip("@").lower()
    expected_did = None
    if typed:
        expected_did = resolve_handle(typed)
        issuer_meta = auth_server_metadata(auth_server_for(pds_of(expected_did)))
    else:
        issuer_meta = auth_server_metadata(auth_server_for(DEFAULT_ENTRYWAY))
    issuer = str(issuer_meta.get("issuer") or "").rstrip("/")
    par_endpoint = issuer_meta.get("pushed_authorization_request_endpoint")
    auth_endpoint = issuer_meta.get("authorization_endpoint")
    token_endpoint = issuer_meta.get("token_endpoint")
    if not (issuer and par_endpoint and auth_endpoint and token_endpoint):
        raise RuntimeError("The sign-in server didn't answer properly")

    key = DpopKey.generate()
    verifier = b64url(secrets.token_bytes(32))
    challenge = b64url(hashlib.sha256(verifier.encode("ascii")).digest())
    state = b64url(secrets.token_bytes(16))

    port_holder: dict[str, Any] = {"ready": threading.Event()}
    callback_box: dict[str, str] = {}
    error_box: dict[str, BaseException] = {}

    def waiter() -> None:
        try:
            callback_box["url"] = _wait_for_callback(port_holder, state, timeout)
        except BaseException as e:
            error_box["e"] = e

    thread = threading.Thread(target=waiter, daemon=True)
    thread.start()
    if not port_holder["ready"].wait(5):
        raise RuntimeError("Couldn't start the local sign-in callback")
    redirect = f"http://127.0.0.1:{port_holder['port']}/oauth/callback"

    client = OAuthClient()

    def par(scope: str):
        form = {
            "client_id": CLIENT_ID,
            "response_type": "code",
            "code_challenge": challenge,
            "code_challenge_method": "S256",
            "state": state,
            "redirect_uri": redirect,
            "scope": scope,
        }
        if typed:
            form["login_hint"] = typed
        return client.post_form(str(par_endpoint), form, key)

    resp = par(SCOPE)
    if resp.status >= 400 and "scope" in resp.text().lower():
        resp = par(SCOPE_FULL)
    if resp.status >= 400:
        raise RuntimeError(error_message(resp, "The sign-in server refused the request"))
    request_uri = (resp.json() or {}).get("request_uri")
    if not request_uri:
        raise RuntimeError("The sign-in server didn't answer properly")

    url = f"{auth_endpoint}?{urlencode({'client_id': CLIENT_ID, 'request_uri': request_uri})}"
    print("Open this page to sign in:\n")
    print(url)
    print()
    if open_browser:
        webbrowser.open(url)

    thread.join(timeout + 5)
    if "e" in error_box:
        raise error_box["e"]
    callback = callback_box.get("url")
    if not callback:
        raise RuntimeError("Sign in failed")
    params = {k: v[0] for k, v in parse_qs(urlparse(callback).query).items()}
    if params.get("error"):
        if params["error"] == "access_denied":
            raise RuntimeError("Sign in was cancelled")
        raise RuntimeError(params.get("error_description") or "Sign in failed")
    code = params.get("code")
    if not code:
        raise RuntimeError("Sign in failed")
    if params.get("iss") and params["iss"].rstrip("/") != issuer:
        raise RuntimeError("Sign in failed (wrong server)")

    token_resp = client.post_form(
        str(token_endpoint),
        {
            "grant_type": "authorization_code",
            "code": code,
            "redirect_uri": redirect,
            "code_verifier": verifier,
            "client_id": CLIENT_ID,
        },
        key,
    )
    if token_resp.status >= 400:
        raise RuntimeError(error_message(token_resp, "Sign in failed"))
    tokens = token_resp.json() or {}
    sub = tokens.get("sub")
    scope = str(tokens.get("scope") or "")
    if not isinstance(sub, str) or "atproto" not in scope.split():
        raise RuntimeError("Sign in failed")
    if expected_did and sub != expected_did:
        raise RuntimeError("You signed in to a different account than the one typed")
    pds = pds_of(sub)
    if auth_server_for(pds) != issuer:
        raise RuntimeError("Sign in failed (server mismatch)")
    session = Session(
        did=sub,
        handle=handle_of(sub),
        pds=pds,
        issuer=issuer,
        token_endpoint=str(token_endpoint),
        revocation_endpoint=issuer_meta.get("revocation_endpoint"),
        client_id=CLIENT_ID,
        d=b64url(key.d),
        x=b64url(key.x),
        y=b64url(key.y),
        access=str(tokens.get("access_token") or ""),
        refresh=str(tokens.get("refresh_token") or ""),
        expires_at=time.time() + float(tokens.get("expires_in") or 300),
        scope=scope,
    )
    if not session.access:
        raise RuntimeError("Sign in failed")
    if not session.has_spaces:
        raise RuntimeError("This sign-in wasn't given private Spaces, which AI tags need")
    save_session(session_path, session)
    return session


def refresh_session(session: Session, session_path: Path | None = None) -> Session:
    if not session.refresh:
        raise RuntimeError("Your sign-in has expired")
    client = OAuthClient()
    resp = client.post_form(
        session.token_endpoint,
        {"grant_type": "refresh_token", "refresh_token": session.refresh, "client_id": session.client_id},
        session.key,
    )
    if resp.status >= 400:
        raise RuntimeError(error_message(resp, "Your sign-in has expired"))
    tokens = resp.json() or {}
    if tokens.get("sub") != session.did:
        raise RuntimeError("Your sign-in has expired")
    session.access = str(tokens.get("access_token") or "")
    session.refresh = str(tokens.get("refresh_token") or session.refresh)
    session.expires_at = time.time() + float(tokens.get("expires_in") or 300)
    session.scope = str(tokens.get("scope") or session.scope)
    if not session.access:
        raise RuntimeError("Your sign-in has expired")
    if session_path:
        save_session(session_path, session)
    return session
