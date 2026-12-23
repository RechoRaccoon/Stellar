// What a day may cost. The free plan stops the whole account's databases, other
// sites' too, at 5,000,000 rows read or 100,000 written, so this stops long
// before that. Both days start at midnight, UTC.

/** Old records stop being read for the day here… */
export const OLDER = { read: 400_000, written: 10_000 };
/** …the day's tags are added up until here, and go on tomorrow (a thousand posts
 *  at a time, for 3,000 written or so: the last ones fit before the next)… */
export const ADDING_UP = { read: 500_000, written: 11_000 };
/** …new ones here… */
export const LIVE = { read: 600_000, written: 18_000 };
/** …and the app's questions aren't answered any more here. (The last 2,000
 *  written are for what people send: votes, reports, appeals.) */
export const ASKED = { read: 1_000_000, written: 20_000 };

const day = (now) => new Date(now).toISOString().slice(0, 10);

export class Budget {
  /** [saved]: what [today] gave before. */
  constructor(saved, now = Date.now()) {
    this.saved = saved ?? { day: day(now), read: 0, written: 0 };
  }

  today(now = Date.now()) {
    if (this.saved.day !== day(now)) this.saved = { day: day(now), read: 0, written: 0 };
    return this.saved;
  }

  spend({ rows_read = 0, rows_written = 0 } = {}, now = Date.now()) {
    const t = this.today(now);
    t.read += rows_read;
    t.written += rows_written;
  }

  /** Whether there's any left of [cap]. */
  allows(cap, now = Date.now()) {
    const t = this.today(now);
    return t.read < cap.read && t.written < cap.written;
  }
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
