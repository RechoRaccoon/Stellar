// How much one person may ask and send, so nobody can use up what there is for
// everyone (budget.js). Far above what the app asks for by itself. Kept in
// memory only: no address is ever written down.
import { Refused } from "./auth.js";

// It's the pace that's held, not how much: whoever tags every post they see, all
// day, is never told to stop. (Tags and votes on them don't come through here
// at all: they're records of whoever made them, see pace.js.)

/** Requests in a day after which an address goes on at a slower pace. (How fast
 *  both are is in wrangler.toml.) */
export const FAST_A_DAY = 3_000;
/** Rows one address may have read for it in a day: half of what there is for
 *  everyone, far more than anybody gets to by hand. */
export const READ_A_DAY = 500_000;
/** Rows a day that what one account sends may write. An AI tagging all day long,
 *  as fast as it may, sends about 1,000 times, for two rows each. */
export const ACCOUNT_A_DAY = 3_000;

/** Counts by name, for a day. */
export class Tally {
  counts = new Map();
  day = "";

  add(name, n, now = Date.now()) {
    const day = new Date(now).toISOString().slice(0, 10);
    // (Never more names than fit: a flood from many addresses isn't held here.)
    if (this.day !== day || this.counts.size > 20_000) this.counts.clear();
    this.day = day;
    const sum = (this.counts.get(name) ?? 0) + n;
    this.counts.set(name, sum);
    return sum;
  }
}

/** Whose address it is: with the long kind, one home has all that start alike. */
export function addressOf(request) {
  const ip = request.headers.get("CF-Connecting-IP") ?? "";
  if (!ip.includes(":")) return ip;
  const [start, end] = ip.split("::"), first = start.split(":"), last = end ? end.split(":") : [];
  const whole = end === undefined ? first : [...first, ...Array(Math.max(0, 8 - first.length - last.length)).fill("0"), ...last];
  return whole.slice(0, 4).join(":");
}

const slower = () => new Refused("Slow down", 429);
/** [limit]: one of wrangler.toml's. (If it can't say, it's let through.) */
const fast = async (limit, key) => (await limit?.limit({ key }).catch(() => null))?.success === false;

const addresses = new Tally(), reads = new Tally(), accounts = new Tally();

export async function holdAddress(request, env) {
  const address = addressOf(request);
  if (!address) return;
  if (reads.add(address, 0) > READ_A_DAY || (await fast(env.ADDRESS_LIMIT, address))) throw slower();
  if (addresses.add(address, 1) > FAST_A_DAY && (await fast(env.SLOW_LIMIT, address))) throw slower();
}

/** (Whoever moderates may go as fast as they need to.) */
export async function holdAccount(did, role, env) {
  if (role === "owner" || role === "admin") return;
  if (accounts.add(did, 0) > ACCOUNT_A_DAY || (await fast(env.ACCOUNT_LIMIT, did))) throw slower();
}

export const read = (request, rows) => reads.add(addressOf(request), rows);
export const wrote = (did, rows) => accounts.add(did, rows);
