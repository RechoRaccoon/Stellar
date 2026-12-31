// Who has Stellar open right now: only how many, kept in memory and nowhere
// else. Each open app says so every so often (POST /online), and is told how
// long to wait before the next time; one that hasn't said so by then (and a
// half again) isn't counted any more. Nothing is written anywhere, so
// this costs the database nothing, and when no app has asked for a while the
// object is let go and starts again from nobody, which is right.
import { DurableObject } from "cloudflare:workers";

/** The most pings in a day, all apps together: each is a request to the
 *  worker and a call to this object, and the free plan stops the whole account
 *  (other sites' parts too) at 100,000 of either. The apps are told to wait
 *  longer between pings as more of them are open, so a day stays under this… */
export const PINGS_A_DAY = 15_000;
/** …and past this they're told to wait until tomorrow (the count goes on
 *  showing what it was). */
export const STOP_AT = 20_000;
/** However few are open, an app waits at least this long between pings… */
export const LEAST_S = 5 * 60;
/** …and at most this long. */
export const MOST_S = 6 * 60 * 60;
/** Apps counted from one address at most: more is somebody inflating it. */
const PER_ADDRESS = 5;
/** And at most this many in all, so memory can't be filled. */
const MOST = 100_000;

export class Online extends DurableObject {
  /** An app's key → until when it counts as open, and where from. */
  seen = new Map();
  day = "";
  pings = 0;

  /** [key] (a hash: of the app's random id and its address) is open now.
   *  Returns how many are, and how long it should wait before saying so again. */
  async ping(key, address) {
    const now = Date.now();
    const today = new Date(now).toISOString().slice(0, 10);
    if (today !== this.day) { this.day = today; this.pings = 0; }
    this.pings++;
    for (const [k, v] of this.seen) if (now > v.until) this.seen.delete(k);
    const every = this.pings >= STOP_AT ? untilTomorrow(now) : waitFor(this.seen.size);
    if (!this.seen.has(key)) {
      let fromThere = 0;
      for (const v of this.seen.values()) if (v.address === address) fromThere++;
      if (fromThere >= PER_ADDRESS || this.seen.size >= MOST) return { online: this.seen.size, every };
    }
    // (Counted until a while after its next ping should have come.)
    this.seen.set(key, { until: now + Math.min(every, MOST_S) * 1500, address });
    return { online: this.seen.size, every };
  }
}

/** Seconds between one app's pings, with [open] apps open, so that all of them
 *  together stay under PINGS_A_DAY. */
export const waitFor = (open) => Math.min(MOST_S, Math.max(LEAST_S, Math.ceil((Math.max(open, 1) * 86_400) / PINGS_A_DAY)));

/** Seconds until the next day starts (UTC), and a few minutes more, spread out. */
const untilTomorrow = (now) => {
  const next = new Date(now); next.setUTCHours(24, 0, 0, 0);
  return Math.ceil((next.getTime() - now) / 1000) + 60 + Math.floor(Math.random() * 1800);
};

/** A short hash of [parts], so neither an address nor an id is kept as it is. */
export async function hashOf(...parts) {
  const data = new TextEncoder().encode(parts.join("\n"));
  const sum = new Uint8Array(await crypto.subtle.digest("SHA-256", data));
  return [...sum.slice(0, 12)].map((b) => b.toString(16).padStart(2, "0")).join("");
}
