// What a day may cost. The free plan stops the whole account, other sites' parts
// of it too, at any one of these, and this stops long before each:
//   5,000,000 rows read and 100,000 written (D1)
//   100,000 calls to durable objects (20 messages they receive are one), and
//   about 100,000 seconds of them running
//   100,000 requests to workers, which nothing in here can refuse: they count
//   before they get here. Past ours they're at least answered without the rest.
// Both days start at midnight, UTC.

/** Old records stop being read for the day here… */
export const OLDER = { read: 400_000, written: 10_000 };
/** …the day's tags are added up until here, and go on tomorrow (a thousand posts
 *  at a time, for 3,000 written or so: the last ones fit before the next)… */
export const ADDING_UP = { read: 500_000, written: 11_000 };
/** …new ones here… */
export const LIVE = { read: 600_000, written: 18_000, messages: 20_000, seconds: 3_600 };
/** …and the app's questions aren't answered any more here. (The last 2,000
 *  written are for what people send: votes, reports, appeals…) */
export const ASKED = { read: 1_000_000, written: 20_000, requests: 50_000, calls: 8_000 };
/** …and of what's written, what people send may be this much, so it never takes
 *  the reader's part. (sent: of written.) */
export const SENT = { sent: 6_000 };
/** …of which what AIs found stops here (the app sends it again later): the rest is
 *  kept for reports, appeals, votes and links. */
export const AI_SENT = { sent: 4_000 };
/** One in this many requests tells the reader what it cost, for all of them: telling
 *  it is a call too. */
const TELLS = 10;
/** Rows one worker still reads while the reader can't be told. */
export const UNTOLD = 100_000;

const NOTHING = { read: 0, written: 0, requests: 0, calls: 0, messages: 0, seconds: 0, sent: 0 };
const day = (now) => new Date(now).toISOString().slice(0, 10);

export class Budget {
  /** [saved]: what [today] gave before. */
  constructor(saved, now = Date.now()) {
    this.saved = { ...NOTHING, day: day(now), ...saved };
  }

  today(now = Date.now()) {
    if (this.saved.day !== day(now)) this.saved = { ...NOTHING, day: day(now) };
    return this.saved;
  }

  spend({ rows_read = 0, rows_written = 0 } = {}, now = Date.now()) {
    const t = this.today(now);
    t.read += rows_read;
    t.written += rows_written;
  }

  /** [what]: requests, calls, messages or seconds. */
  use(what, now = Date.now()) {
    const t = this.today(now);
    for (const [k, n] of Object.entries(what)) t[k] += n;
  }

  /** Whether there's any left of [cap]. */
  allows(cap, now = Date.now()) {
    const t = this.today(now);
    return Object.entries(cap).every(([k, most]) => t[k] < most);
  }
}

/** What one request tells the reader: null for most, ten times as much for one in
 *  ten. (One that cost a lot always tells.) */
export function share({ rows_read, rows_written = 0 }, chance = Math.random()) {
  if (rows_read > 5_000 || rows_written) return { rows_read, rows_written, requests: 1 };
  return chance * TELLS < 1 ? { rows_read: rows_read * TELLS, rows_written: 0, requests: TELLS } : null;
}

/** [db], telling [spend] what each question of it cost. */
export function metered(db, spend) {
  const told = (r) => (spend(r.meta), r);
  const wrap = (s) => ({
    raw: s,
    bind: (...a) => wrap(s.bind(...a)),
    all: async () => told(await s.all()),
    run: async () => told(await s.run()),
    first: async () => told(await s.all()).results[0] ?? null,
  });
  return {
    prepare: (sql) => wrap(db.prepare(sql)),
    batch: async (list) => (await db.batch(list.map((s) => s.raw))).map(told),
  };
}
