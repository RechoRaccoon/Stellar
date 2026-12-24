// How much one person may ask and send, so nobody can use up what there is for
// everyone (budget.js). Far above what the app asks for by itself. Kept in
// memory only: no address is ever written down.
import { Refused } from "./auth.js";

/** Requests a day from one address. (A minute's are in wrangler.toml.) */
export const ADDRESS_A_DAY = 3_000;
/** Rows a day that what one account sends may write. */
export const ACCOUNT_A_DAY = 2_000;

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

const addresses = new Tally(), accounts = new Tally();

export async function holdAddress(request, env) {
  const address = addressOf(request);
  if (!address) return;
  if (addresses.add(address, 1) > ADDRESS_A_DAY || (await fast(env.ADDRESS_LIMIT, address))) throw slower();
}

/** (Whoever moderates may go as fast as they need to.) */
export async function holdAccount(did, role, env) {
  if (role === "owner" || role === "admin") return;
  if (accounts.add(did, 0) > ACCOUNT_A_DAY || (await fast(env.ACCOUNT_LIMIT, did))) throw slower();
}

export const wrote = (did, rows) => accounts.add(did, rows);
