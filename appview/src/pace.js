// How fast one person's tags are counted. There's no end to how many posts
// anyone can tag, only to how fast: as fast as somebody goes who looks at each.
// What a tool does faster than that isn't lost, it's counted later, at this
// pace. Trusted taggers and whoever moderates can go as fast as they like.
//
// Measured by when things reach us: the time in a record is its author's to make up.
import { isDid } from "./auth.js";
import { POST, PROFILE, REVIEW, TAGS } from "./records.js";
import { slipped } from "./tags.js";

/** Posts a minute, by hand… */
export const BY_HAND = 10;
/** …and by an AI on somebody's own device, seconds a post, after a first few at once. */
const AI_SECONDS = 1, AI_AT_ONCE = 600;

/** Reviews, posts and profile changes of one account that are taken in as they
 *  come: in one go, and in a day. */
export const IN_ONE_GO = 100, IN_A_DAY = 300;

/** [events] that are taken in now, and whose come later ([{ did, coll }]). had:
 *  how many each account had today, added to here. */
export function inTurn(events, had) {
  const here = new Map(), later = new Map();
  const now = events.filter(({ did, coll, record }) => {
    // (What's deleted goes at once.)
    if (!record || ![REVIEW, POST, PROFILE].includes(coll)) return true;
    const go = here.get(did) ?? 0, day = had.get(did) ?? 0;
    if (go < IN_ONE_GO && day < IN_A_DAY) return here.set(did, go + 1), had.set(did, day + 1), true;
    later.set(did + coll, { did, coll });
    return false;
  });
  return { now, later: [...later.values()] };
}

/** What of [events] is counted now, of [seconds] of everything. too: who had
 *  more to say than that. */
export function inPace(events, seconds) {
  const most = Math.max(100, Math.ceil((seconds / 60) * BY_HAND)), posts = new Map(), too = new Set();
  const late = events.filter(({ did, coll, rkey, record }) => {
    // (One post is one, however often it changes. What's deleted can't be read again later.)
    if (coll !== TAGS || !record) return false;
    if (!posts.has(did)) posts.set(did, new Set());
    const mine = posts.get(did);
    if (mine.has(rkey)) return false;
    if (mine.size < most) return mine.add(rkey), false;
    too.add(did);
    return true;
  });
  return { late: new Set(late), too: [...too] };
}

/** Whichever of [dids] aren't held to any pace. */
async function free(db, dids, ownerDid) {
  const { results } = await db.prepare("SELECT r.did, r.role, r.good AS good0, r.bad AS bad0, t.good, t.bad FROM json_each(?1) j JOIN roles r ON r.did = j.value AND r.joined_at IS NOT NULL LEFT JOIN taggers t ON t.did = r.did").bind(JSON.stringify(dids)).all();
  return new Set([...results.filter((r) => !slipped(r)).map((r) => r.did), ...(isDid(ownerDid) ? [ownerDid] : [])]);
}

/** [events] without what came too fast. Whose that was is read again from
 *  their own records, a hundred every ten minutes (reader.js). */
export async function slowDown(db, events, seconds, ownerDid) {
  const { late, too } = inPace(events, seconds);
  if (!too.length) return events;
  const as = await free(db, too, ownerDid), slow = too.filter((d) => !as.has(d));
  // (Who may not tag is read again once they may.)
  if (slow.length)
    await db.prepare(`INSERT OR IGNORE INTO behind (did) SELECT j.value FROM json_each(?1) j WHERE NOT EXISTS (SELECT 1 FROM actions a, json_each(a.limits) l
      WHERE a.did = j.value AND l.value IN ('app', 'tagging') AND a.undone_at IS NULL AND (a.until IS NULL OR a.until > unixepoch()))`).bind(JSON.stringify(slow)).run();
  return events.filter((e) => !late.has(e) || as.has(e.did));
}

/** Whoever is behind has their records read from the start, once that isn't
 *  going on already. */
export async function takeUp(db, limit = 20) {
  const { results } = await db.prepare("SELECT did FROM behind b WHERE NOT EXISTS (SELECT 1 FROM todo t WHERE t.did = b.did AND t.coll = ?1) LIMIT ?2").bind(TAGS, limit).all();
  if (!results.length) return;
  const dids = JSON.stringify(results.map((r) => r.did));
  await db.batch([
    db.prepare("INSERT OR IGNORE INTO todo (did, coll) SELECT j.value, ?2 FROM json_each(?1) j").bind(dids, TAGS),
    db.prepare("DELETE FROM behind WHERE did IN (SELECT j.value FROM json_each(?1) j)").bind(dids),
  ]);
}

/** Whether an AI can have looked at [n] more posts by now. (If not, the app
 *  sends them again in a while.) */
export async function aiInPace(db, did, n, now, free) {
  if (free) return true;
  const { meta } = await db.prepare(`INSERT INTO ai_pace (did, until) VALUES (?1, ?3 - ${AI_AT_ONCE} + ?2) ON CONFLICT (did) DO UPDATE SET until = max(until, ?3 - ${AI_AT_ONCE}) + ?2 WHERE max(until, ?3 - ${AI_AT_ONCE}) + ?2 <= ?3`)
    .bind(did, Math.ceil(n * AI_SECONDS), now).run();
  return meta.changes > 0;
}
