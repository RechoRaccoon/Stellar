// Who has Stellar open right now: only how many, kept in memory and nowhere
// else. Each open app says so every few minutes (POST /online); one that
// hasn't for ONLINE_MS isn't counted any more. Nothing is written anywhere, so
// this costs the database nothing, and when no app has asked for a while the
// object is let go and starts again from nobody, which is right.
import { DurableObject } from "cloudflare:workers";

/** Still counted this long after an app last said it's open. */
export const ONLINE_MS = 10 * 60_000;
/** How often the app says so (it waits this long between). */
export const PING_MS = 5 * 60_000;
/** Apps counted from one address at most: more is somebody inflating it. */
const PER_ADDRESS = 5;
/** And at most this many in all, so memory can't be filled. */
const MOST = 100_000;

export class Online extends DurableObject {
  /** An app's key → when it last said it's open, and where from. */
  seen = new Map();

  /** [key] (a hash: of the app's random id and its address) is open now.
   *  Returns how many are. */
  async ping(key, address) {
    const now = Date.now();
    this.prune(now);
    if (!this.seen.has(key)) {
      let fromThere = 0;
      for (const v of this.seen.values()) if (v.address === address) fromThere++;
      if (fromThere >= PER_ADDRESS || this.seen.size >= MOST) return this.seen.size;
    }
    this.seen.set(key, { at: now, address });
    return this.seen.size;
  }

  prune(now) {
    for (const [k, v] of this.seen) if (now - v.at > ONLINE_MS) this.seen.delete(k);
  }
}

/** A short hash of [parts], so neither an address nor an id is kept as it is. */
export async function hashOf(...parts) {
  const data = new TextEncoder().encode(parts.join("\n"));
  const sum = new Uint8Array(await crypto.subtle.digest("SHA-256", data));
  return [...sum.slice(0, 12)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
