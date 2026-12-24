// Who's asking. The app has the person's own server (PDS) sign a short-lived
// token that says so (com.atproto.server.getServiceAuth): meant for us alone
// and for one method alone. Here it's checked against the key in the account's
// public identity document, so nothing the app itself says is ever believed.
import { p256 } from "@noble/curves/p256";
import { secp256k1 } from "@noble/curves/secp256k1";
import { base58 } from "./base58.js";

export class Refused extends Error {
  constructor(message, status = 401) {
    super(message);
    this.status = status;
  }
}

const DID = /^did:(plc:[a-z2-7]{24}|web:[a-z0-9-]+(\.[a-z0-9-]+)+)$/;
export const isDid = (x) => typeof x === "string" && DID.test(x);

/** How long an identity document is believed without asking again. */
const KEEP_MS = 5 * 60_000;
const documents = new Map();

const bytes = (b64url) => {
  if (!/^[A-Za-z0-9_-]+$/.test(b64url)) throw new Refused("Unreadable token");
  return Uint8Array.from(atob(b64url.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
};
const json = (part) => {
  try { return JSON.parse(new TextDecoder().decode(bytes(part))); } catch { throw new Refused("Unreadable token"); }
};

/** The account's identity document. */
async function fetchDocument(did) {
  const url = did.startsWith("did:web:") ? `https://${did.slice(8)}/.well-known/did.json` : `https://plc.directory/${did}`;
  // (Nobody is sent on to somewhere else: that's an answer that isn't ok. A
  // Worker throws at redirect: "error", which Node knows.)
  const r = await fetch(url, { headers: { "User-Agent": "stellar-appview" }, redirect: "manual", signal: AbortSignal.timeout(5_000) });
  if (!r.ok) { await r.body?.cancel(); throw new Refused("Couldn't look up the account"); }
  return r.json();
}

/** The key an account's server signs with: { curve, key }. */
export function signingKey(did, doc) {
  if (doc?.id !== did) throw new Refused("Couldn't look up the account");
  const method = doc.verificationMethod?.find((m) => (m.id === "#atproto" || m.id === `${did}#atproto`) && m.controller === did);
  const multibase = method?.type === "Multikey" ? method.publicKeyMultibase : null;
  if (typeof multibase !== "string" || multibase[0] !== "z") throw new Refused("No signing key");
  const raw = base58(multibase.slice(1));
  // (What kind of key it is, then the key.)
  if (raw.length === 35 && raw[0] === 0xe7 && raw[1] === 0x01) return { alg: "ES256K", curve: secp256k1, key: raw.slice(2) };
  if (raw.length === 35 && raw[0] === 0x80 && raw[1] === 0x24) return { alg: "ES256", curve: p256, key: raw.slice(2) };
  throw new Refused("No signing key");
}

async function keyOf(did, look, now, fresh) {
  const kept = documents.get(did);
  if (kept && !fresh && kept.until > now) return kept.key;
  const key = signingKey(did, await look(did));
  if (documents.size > 500) documents.clear();
  documents.set(did, { key, until: now + KEEP_MS });
  return key;
}

/**
 * The DID of whoever sent [request], which must be allowed to call [method] of
 * the service [me]. Throws Refused for anything that isn't exactly right.
 */
export async function whoAsks(request, { me, method, look = fetchDocument, now = Date.now() }) {
  const token = /^Bearer ([^\s]{20,4000})$/.exec(request.headers.get("Authorization") ?? "")?.[1];
  const parts = token?.split(".");
  if (parts?.length !== 3) throw new Refused("Sign in first");
  const head = json(parts[0]), says = json(parts[1]);
  // (What costs nothing to check goes first.)
  if (says?.aud !== me) throw new Refused("Not meant for this service");
  if (says.lxm !== method) throw new Refused("Not meant for this method");
  const seconds = now / 1000;
  if (!Number.isFinite(says.exp) || says.exp <= seconds) throw new Refused("Expired");
  if (says.exp > seconds + 3700) throw new Refused("Lasts too long");
  if (!isDid(says.iss)) throw new Refused("Unknown account");
  const signed = new TextEncoder().encode(`${parts[0]}.${parts[1]}`), signature = bytes(parts[2]);
  const fits = ({ alg, curve, key }) => {
    if (head?.alg !== alg || signature.length !== 64) return false;
    try { return curve.verify(signature, signed, key, { prehash: true, lowS: true }); } catch { return false; }
  };
  const known = documents.has(says.iss);
  if (fits(await keyOf(says.iss, look, now, false))) return says.iss;
  // (They may have just moved to another server, with another key.)
  if (known && fits(await keyOf(says.iss, look, now, true))) return says.iss;
  throw new Refused("Not signed by that account");
}

/** For tests. */
export const forget = () => documents.clear();
