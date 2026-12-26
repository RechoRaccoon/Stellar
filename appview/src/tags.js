// The community's tags: what people say is in a post, whoever's post it is.
//
// Everyone's tags and votes are records of their own (LEXICON.md section 6).
// What comes in waits in "inbox" until it's added up: which tags each post has,
// and for each tag which posts have it. That's packed (a row has a 64th of all
// tags, and their posts of three months), so a search reads a few rows and the
// update writes few, whatever the posts are tagged with. People's tags, votes
// and decisions every ten minutes; what an AI found every six hours, so those
// packed rows aren't rewritten all day.
import { meet, OLD_ENOUGH } from "./born.js";
import { ADDING_FOUND, ADDING_HOURLY, ADDING_UP } from "./budget.js";
import { links } from "./links.js";
import { POST, TAGS, anyTag, timeOf } from "./records.js";
import { getState, putState } from "./store.js";

// ── What counts ──

/** Whether a trusted tagger's own tags did badly since somebody last looked at
 *  them ([good0], [bad0]: how they did then). */
export function slipped({ role, good = 0, bad = 0, good0 = 0, bad0 = 0 }) {
  const g = Math.max(0, good - good0), b = Math.max(0, bad - bad0);
  return role === "trusted" && g + b >= 30 && b / (g + b) > 0.1;
}

/** Who can be asked to be a trusted tagger: a month of it, this many tags on
 *  this many posts, nearly all still there, and more than a friend agreeing. */
export const TRUST = { days: 30, tags: 500, posts: 100, right: 0.95, people: 3 };

/** Everything that was said of a post → its tags, most agreed on first.
 *  said: { o: the author's, ob: who that is, i: an AI's, p: { person: { a: added, u: agreed, d: not so } },
 *  k: { tag: 1 approved, 0 removed } (judge), m: [who may not tag, who may not vote] (for votesOf) }.
 *  [who]: person → { not: Set of limits, staff: owner, admin or trusted tagger }.
 *  Everyone's word is one point, whoever they are, and what an AI found is none.
 *  A tag is there as soon as somebody adds it, and gone once more is said against
 *  it than for it, unless it was decided. One that a trusted tagger, an admin or
 *  the owner added is approved: it stays whatever the votes are. */
export function tagsOf(said, who = {}) {
  const sums = new Map(), k = said.k ?? {};
  const add = (tags, n) => tags?.forEach((t) => sums.set(t, (sums.get(t) ?? 0) + n));
  add(said.i, 0);
  const all = votesIn(said, who);
  for (const s of all) add(s.a, 1);
  // (A vote is about a tag that's there: nobody adds one by voting for it.)
  const there = new Set(sums.keys());
  for (const s of all) { add(s.u?.filter((t) => there.has(t)), 1); add(s.d?.filter((t) => there.has(t)), -1); }
  const auto = staffAdded(said, who);
  for (const t in k) if (k[t]) add([t], 0);
  for (const t of auto) if (!Object.hasOwn(k, t)) add([t], 0);
  return [...sums].filter(([t, n]) => (Object.hasOwn(k, t) ? k[t] : auto.has(t) || n >= 0)).sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : 1));
}

/** Tags [said] that a trusted tagger, an admin or the owner added. A removal
 *  already decided stays decided. */
export function staffAdded(said, who = {}) {
  const out = new Set(), k = said.k ?? {};
  const take = (tags, id) => { if (id != null && who[id]?.staff) tags?.forEach((t) => { if (k[t] !== 0) out.add(t); }); };
  if (!(said.ob != null && (who[said.ob]?.not?.has("app") || who[said.ob]?.not?.has("tagging")))) take(said.o, said.ob);
  for (const [p, s] of Object.entries(said.p ?? {})) {
    if (who[p]?.not?.has("app") || who[p]?.not?.has("tagging")) continue;
    take(s.a, p);
  }
  return out;
}

/** Writes those as approved on [said], unless that tag was already decided. */
function approveStaff(said, who) {
  const add = [...staffAdded(said, who)].filter((t) => !Object.hasOwn(said.k ?? {}, t));
  if (add.length) decided(said, add, true);
  return add;
}

/** What counts of what each person said: { a, u, d }, one for each of them. */
function votesIn(said, who = {}) {
  const not = (p, limit) => who[p]?.not?.has("app") || who[p]?.not?.has(limit);
  const people = { ...said.p };
  // (The author's: what they posted it with, and what they said later, once.)
  if (said.o) { const p = people[said.ob] ?? {}; people[said.ob] = { ...p, a: [...new Set([...said.o, ...(p.a ?? [])])], u: p.u?.filter((t) => !said.o.includes(t)), d: p.d?.filter((t) => !said.o.includes(t)) }; }
  return Object.entries(people).map(([p, { a, u, d }]) => ({ ...(!not(p, "tagging") && { a }), ...(!not(p, "voting") && { u, d }) }));
}

/** Those of a post's tags that a person said or agreed with. The others are
 *  only what an AI found. */
const byPeople = (said, who) => new Set([...votesIn(said, who).flatMap(({ a = [], u = [] }) => [...a, ...u]), ...Object.keys(said.k ?? {}).filter((t) => said.k[t]), ...staffAdded(said, who)]);
/** One that only an AI found is written down as "~tag" (no tag starts with
 *  that), next to the same one that people said: whoever doesn't want those
 *  just isn't shown them, and it costs nothing more. */
const isAi = (t) => t[0] === "~", bare = (t) => (isAi(t) ? t.slice(1) : t);

// ── What comes in ──

/** The most tags one person, or an AI, can say one post has. (A record can be
 *  up to a megabyte.) */
const MOST = 200;
const clean = (list) => (Array.isArray(list) ? [...new Set(list.slice(0, MOST).map(anyTag).filter(Boolean))] : []);
const POST_URI = /^at:\/\/(did:(?:plc:[a-z2-7]{24}|web:[a-zA-Z0-9.-]{1,200}))\/app\.bsky\.feed\.post\/([A-Za-z0-9.~-]{1,100})$/;
/** A post's address, as "did/rkey"; null if it isn't one. */
export const postKey = (uri) => { const m = typeof uri === "string" ? POST_URI.exec(uri) : null; return m && `${m[1]}/${m[2]}`; };

/** Someone's record about one post. The post is its key too, so there's one
 *  for each, and a deleted one still says which it was. [from]: see "void" in
 *  schema.sql. */
export function saidRow(rkey, v, from = 0) {
  const at = rkey.indexOf("_"), key = postKey(`at://${rkey.slice(0, at)}/app.bsky.feed.post/${rkey.slice(at + 1)}`);
  if (!key) return null;
  if (!v || postKey(v.post) !== key) return { key, said: null };
  // (What was done to many posts at once, by someone who had all of that taken back.)
  const many = from && !(Date.parse(v.createdAt) / 1000 >= from) ? clean(v.many) : [];
  const [add, down, up] = [v.add, v.down, v.up].map((l) => clean(l).filter((t) => !many.includes(t)));
  const a = add, d = down.filter((t) => !a.includes(t)), u = up.filter((t) => !a.includes(t) && !d.includes(t));
  const said = { ...(a.length && { a }), ...(u.length && { u }), ...(d.length && { d }) };
  return { key, said: Object.keys(said).length ? said : null };
}

/** What an AI found in up to 100 posts, sent at once. */
export const aiRows = (v) =>
  (Array.isArray(v?.posts) ? v.posts.slice(0, 100) : []).map((p) => ({ key: postKey(p?.uri), tags: clean(p?.tags).sort() })).filter((p) => p.key && p.tags.length);

const each = "FROM json_each(?1) j";

/** What an AI found on [me]'s device, sent by the app and not written down
 *  anywhere public (LEXICON.md section 6). It waits without a name on it: from
 *  here on nobody can tell who had an AI look at which posts, us included. */
export async function takeIn(db, me, key, v) {
  const posts = aiRows(v).map((p) => ({ uri: `at://${p.key.replace("/", "/app.bsky.feed.post/")}`, tags: p.tags }));
  if (!posts.length) return;
  // (Sent twice, it's there once.)
  await wait(db, [{ did: "", kind: "found", rkey: await sha(`${me} ${key}`), v: { posts } }]);
}

/** [rows]: { did, kind: "said"|"post"|"found"|"decided", rkey, v } waits for the next update. */
export async function wait(db, rows) {
  if (!rows.length) return 0;
  let written = 0;
  for (const l of pieces(rows.map((x) => ({ ...x, v: x.v == null ? null : JSON.stringify(x.v) })))) {
    const r = await db.prepare(`INSERT INTO inbox (did, kind, rkey, v) SELECT j.value->>'did', j.value->>'kind', j.value->>'rkey', j.value->>'v' ${each} WHERE true
      ON CONFLICT (did, kind, rkey) DO UPDATE SET v = excluded.v`).bind(`[${l.join()}]`).run();
    written += r.meta?.rows_written ?? 0;
  }
  return written;
}

// ── How posts are packed ──

/** Bluesky's own beginning, more or less: nothing is older. */
const FIRST_YEAR = 2022, EPOCH = Date.UTC(FIRST_YEAR) / 1000;
/** A post's number says when it was made, so newest first is by number, and
 *  there's room for this many a second. */
const SAME = 32;
const timeIn = (id) => Math.floor(id / SAME) + EPOCH;
/** Which three months, counted from the first. */
const quarter = (at) => { const d = new Date(at * 1000); return Math.max(0, (d.getUTCFullYear() - FIRST_YEAR) * 4 + Math.floor(d.getUTCMonth() / 3)); };
/** The row of "packed" that has a tag's posts of [q]. */
const ROWS = 64;
const rowOf = (marked, q) => { const tag = bare(marked); let h = 2166136261; for (let i = 0; i < tag.length; i++) h = Math.imul(h ^ tag.charCodeAt(i), 16777619); return q * ROWS + ((h ^ (h >>> 15)) >>> 0) % ROWS; };
/** Numbers, highest first, as how far each is from the one before. */
const pack = (ids) => ids.map((id, i) => (i ? ids[i - 1] - id : id).toString(36)).join();
const unpack = (s) => { let id = 0; return s ? s.split(",").map((x, i) => (id = i ? id - parseInt(x, 36) : parseInt(x, 36))) : []; };
/** [asked]: [row, tag] → "row/tag" → its posts' numbers. */
async function unpacked(db, asked) {
  // (Each row is only read once, however many of its tags are asked for.)
  const rows = new Map();
  for (const [k, tag] of asked) rows.set(k, [...(rows.get(k) ?? []), tag]);
  const { results } = await db.prepare(`SELECT p.k, (SELECT json_group_array(json_array(t.value, json_extract(p.posts, '$."' || t.value || '"'))) FROM json_each(j.value->'tags') t) AS has ${each} JOIN packed p ON p.k = j.value->>'k'`)
    .bind(JSON.stringify([...rows].map(([k, tags]) => ({ k, tags })))).all();
  return new Map(results.flatMap((r) => JSON.parse(r.has).filter(([, ids]) => ids).map(([tag, ids]) => [`${r.k}/${tag}`, unpack(ids)])));
}
/** What a post's tags are, those only an AI found marked. (What only an AI looked at has what it found: that's
 *  most of them, and it isn't kept twice.) */
const tagsIn = (row) => JSON.parse(row.tags || "null") ?? JSON.parse(row.said).i.map((t) => `~${t}`);

// ── Adding up ──

const sha = async (key) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(key)))].slice(0, 16).map((b) => b.toString(16).padStart(2, "0")).join("");
/** Where a tag's name is looked up: its first two letters, and its first. */
const starts = (tag) => { const l = [...tag]; return l.length > 1 ? [l[0] + l[1], l[0], ""] : [l[0], ""]; };
const TOP = 60;

/** Adds up some of what waits (as much as [posts] posts). [which]: "all",
 *  "said" (people's tags, votes, posts and decisions) or "found" (what an AI
 *  found). Nothing is lost if it fails half way: it's all written at once. */
export async function update(db, now, posts = 1000, which = "all", ownerDid = "") {
  const waiting = [];
  let n = 0;
  const only = which === "found" ? 1 : which === "said" ? 2 : 0;
  // (Accounts that are too new wait, see born.js. Everyone in turn: nobody waits behind someone who has a lot to say.)
  for (const r of (await db.prepare(`SELECT i.did, i.kind, i.rkey, i.v FROM (SELECT did, kind, rkey, row_number() OVER (PARTITION BY did ORDER BY kind, rkey) AS turn FROM inbox WHERE (did = '' OR did IN (SELECT did FROM born WHERE at <= ?1)) AND (?2 = 0 OR (?2 = 1 AND kind = 'found') OR (?2 = 2 AND kind <> 'found')) ORDER BY turn LIMIT 1000) t
    JOIN inbox i ON (i.did, i.kind, i.rkey) = (t.did, t.kind, t.rkey) ORDER BY t.turn`).bind(now - OLD_ENOUGH, only).all()).results) {
    const v = r.v == null ? null : JSON.parse(r.v);
    const size = r.kind === "found" ? Math.max(1, v?.posts?.length ?? 1) : 1;
    if (n && n + size > posts) break;
    waiting.push({ ...r, v });
    n += size;
  }
  if (!waiting.length) return { done: true, posts: 0 };

  // Who's talking, how much that counts, and whether it does at all.
  const dids = [...new Set(waiting.map((r) => r.did).filter(Boolean))];
  await db.prepare(`INSERT OR IGNORE INTO taggers (did) SELECT j.value ${each}`).bind(JSON.stringify(dids)).run();

  // What each of them says now.
  const changes = new Map();
  const change = (key, f) => changes.set(key, [...(changes.get(key) ?? []), f]);
  const people = new Map((await db.prepare(`SELECT t.id, t.did, t.void ${each} JOIN taggers t ON t.did = j.value`).bind(JSON.stringify(dids)).all()).results.map((r) => [r.did, r]));
  for (const { did, kind, rkey, v } of waiting) {
    const { id: me, void: from } = people.get(did) ?? {};
    if (kind === "post") change(`${did}/${rkey}`, (s) => { if (v?.length) s.o = v, s.ob = me; else delete s.o, delete s.ob; });
    // (No name on it: the first to have found something is as good as any.)
    else if (kind === "found") { for (const { key, tags } of aiRows(v)) change(key, (s) => { if (!s.i) s.i = tags; }); }
    else if (kind === "decided") { const at = rkey.indexOf(" "); change(rkey.slice(0, at), (s) => decided(s, [rkey.slice(at + 1)], v.ok)); }
    else {
      const { key, said } = saidRow(rkey, v, from) ?? {};
      if (key) change(key, (s) => { s.p = { ...s.p }; if (said) s.p[me] = said; else delete s.p[me]; });
    }
  }

  // What was said before of those posts, by everyone.
  const keys = await Promise.all([...changes.keys()].map(async (key) => { const [did, rkey] = key.split("/"); return { key, did, rkey, h: await sha(key) }; }));
  const json = JSON.stringify(keys);
  const rows = new Map((await db.prepare(`SELECT t.id, t.did, t.rkey, t.said, t.tags ${each} JOIN tagged t ON t.did = j.value->>'did' AND t.rkey = j.value->>'rkey'`).bind(json).all()).results.map((r) => [`${r.did}/${r.rkey}`, r]));
  const apart = new Map((await db.prepare(`SELECT a.h, a.said, a.tags ${each} JOIN apart a ON a.h = j.value->>'h'`).bind(json).all()).results.map((r) => [r.h, r]));
  // New ones get a number by their time. (Where in that second is up to the
  // address: hardly ever one that's taken, or was.)
  for (const k of keys) { k.at = Math.max(EPOCH, timeOf(k.rkey) ?? now); k.first = (k.at - EPOCH) * SAME; k.slot = parseInt(k.h.slice(0, 4), 16) % SAME; }
  const fresh = keys.filter((k) => !rows.has(k.key));
  const taken = new Set((await db.prepare(`SELECT t.id ${each} JOIN tagged t ON t.id >= j.value AND t.id < j.value + ${SAME}`).bind(JSON.stringify([...new Set(fresh.map((k) => k.first))])).all()).results.map((r) => r.id));
  const number = ({ first, slot }) => {
    for (let i = 0; i < SAME; i++) { const id = first + ((slot + i) % SAME); if (!taken.has(id)) { taken.add(id); return id; } }
    return null;
  };

  const found = keys.map((k) => {
    const row = rows.get(k.key), hid = apart.get(k.h), old = row ?? hid;
    const said = old ? JSON.parse(old.said) : {}, was = old ? tagsIn(old) : [];
    const credit = credits(said, was.map(bare)), agree = agreed(said);
    changes.get(k.key).forEach((f) => f(said));
    return { ...k, row, hid, said, was, credit, agree };
  });
  const who = await about(db, [...new Set(found.flatMap(({ said }) => [...Object.keys(said.p ?? {}), ...[said.ob].filter(Boolean).map(String)]))], now, ownerDid);

  // What that makes of each post.
  const keep = [], noRow = [], noHid = [], moves = new Map(), good = new Map(), pairs = new Map();
  const move = (tag, id, on) => { const k = `${rowOf(tag, quarter(timeIn(id)))}/${tag}`; if (!moves.has(k)) moves.set(k, []); moves.get(k).push({ id, on }); };
  for (const { did, rkey, h, first, slot, row, hid, said, was, credit, agree } of found) {
    if (said.p && !Object.keys(said.p).length) delete said.p;
    const mute = (limit) => [...Object.keys(said.p ?? {}), ...(said.o ? [String(said.ob)] : [])].filter((p) => who[p]?.not.has("app") || who[p]?.not.has(limit));
    said.m = [mute("tagging"), mute("voting")];
    if (!said.m.flat().length) delete said.m;
    approveStaff(said, who);
    const empty = !said.o && !said.i && !said.p && !said.k;
    const names = empty ? [] : tagsOf(said, who).map(([t]) => t), people = byPeople(said, who);
    const marked = [...names.filter((t) => people.has(t)), ...names.filter((t) => !people.has(t)).map((t) => `~${t}`)];
    for (const [of, sign] of [[credits(said, names), 1], [credit, -1]])
      for (const [p, [g, b]] of of) { const c = good.get(p) ?? [0, 0, 0]; good.set(p, [c[0] + sign * g, c[1] + sign * b, c[2] + sign]); }
    for (const [of, sign] of [[agreed(said), 1], [agree, -1]])
      for (const [pair, n] of of) pairs.set(pair, (pairs.get(pair) ?? 0) + sign * n);
    const id = row?.id ?? (empty ? null : number({ first, slot }));
    // (Over thirty posts made in one second can't be told apart: made up ones.)
    if (id === null && !empty) continue;
    const shown = empty ? [] : marked;
    const old = row ? was : [];
    for (const t of old) if (!shown.includes(t)) move(t, id, false);
    for (const t of shown) if (!old.includes(t)) move(t, id, true);
    if (row && empty) noRow.push(row.id);
    if (hid) noHid.push(h);
    if (empty) continue;
    const kept = { said: JSON.stringify(said), tags: said.i && !said.o && !said.p && !said.k && names.join() === said.i.join() ? "" : JSON.stringify(marked) };
    keep.push({ id, did, rkey, ...kept });
  }

  // Each tag's posts, and how many it has.
  const asked = [...moves.keys()].map((k) => { const at = k.indexOf("/"); return [Number(k.slice(0, at)), k.slice(at + 1)]; });
  const packed = await unpacked(db, asked);
  const counts = new Map(), packs = new Map();
  for (const [k, tag] of asked) {
    const had = packed.get(`${k}/${tag}`) ?? [], ids = new Set(had);
    for (const { id, on } of moves.get(`${k}/${tag}`)) on ? ids.add(id) : ids.delete(id);
    const n = counts.get(bare(tag)) ?? [0, 0];
    n[isAi(tag) ? 1 : 0] += ids.size - had.length;
    counts.set(bare(tag), n);
    if (!packs.has(k)) packs.set(k, Object.create(null));
    packs.get(k)[tag] = ids.size ? pack([...ids].sort((a, b) => b - a)) : null;
  }
  const names = await renamed(db, [...counts].filter(([, n]) => n.some(Boolean)));

  // (One statement can be handed two megabytes at most.)
  const some = (list, sql) => pieces(list).map((l) => db.prepare(sql).bind(`[${l.join()}]`));
  const g = (x) => `j.value->>'${x}'`;
  await db.batch([
    ...some(noRow, `DELETE FROM tagged WHERE id IN (SELECT j.value ${each})`),
    ...some(noHid, `DELETE FROM apart WHERE h IN (SELECT j.value ${each})`),
    ...some(keep, `INSERT INTO tagged (id, did, rkey, said, tags) SELECT ${["id", "did", "rkey", "said", "tags"].map(g)} ${each} WHERE true
      ON CONFLICT (id) DO UPDATE SET said = excluded.said, tags = excluded.tags WHERE said IS NOT excluded.said OR tags IS NOT excluded.tags`),
    // (Only what changed is sent, and a tag with no posts left goes.)
    ...some([...packs].map(([k, posts]) => ({ k, posts })), `INSERT INTO packed (k, posts) SELECT ${g("k")}, json_patch('{}', j.value->'posts') ${each} WHERE true
      ON CONFLICT (k) DO UPDATE SET posts = (SELECT json_patch(packed.posts, j.value->'posts') ${each} WHERE j.value->>'k' = packed.k)`),
    ...some([...packs].filter(([, posts]) => Object.values(posts).includes(null)).map(([k]) => k), `DELETE FROM packed WHERE k IN (SELECT j.value ${each}) AND posts = '{}'`),
    ...some(names, `INSERT OR REPLACE INTO names (start, tags) SELECT ${g("start")}, ${g("tags")} ${each}`),
    ...some([...good].filter(([, n]) => n.some(Boolean)).map(([id, [a, b, n]]) => ({ id: Number(id), a, b, n })), `UPDATE taggers SET good = max(0, good + v.a), bad = max(0, bad + v.b), posts = max(0, posts + v.n), since = ifnull(since, ${Math.floor(now)}) FROM (SELECT ${g("id")} id, ${g("a")} a, ${g("b")} b, ${g("n")} n ${each}) v WHERE taggers.id = v.id`),
    ...some([...pairs].filter(([, n]) => n).map(([pair, n]) => ({ t: Number(pair.split("/")[0]), by: Number(pair.split("/")[1]), n })), `INSERT INTO agreed (tagger, by, n) SELECT ${g("t")}, ${g("by")}, ${g("n")} ${each} WHERE true
      ON CONFLICT (tagger, by) DO UPDATE SET n = max(0, agreed.n + excluded.n)`),
    // (Nothing comes in meanwhile: there's one Reader, and it does one thing at a time.)
    ...some(waiting.map(({ did, kind, rkey }) => ({ did, kind, rkey })), `DELETE FROM inbox WHERE (did, kind, rkey) IN (SELECT ${g("did")}, ${g("kind")}, ${g("rkey")} ${each})`),
  ]);
  return { posts: found.length, tags: asked.length };
}

/** Six hours: what an AI found is added up this often, four times a day. */
const FOUND_EVERY = 6 * 3600;
/** People's tags go on every ten minutes, or every hour once writes are high. */
const HOUR = 3600;

/** Whose time was up since the last look. Writes only when something ended, or
 *  the first time it's asked. */
async function endedLimits(db, now) {
  const stored = await getState(db, "limits_until");
  const last = Number(stored ?? now);
  const { results } = await db.prepare("SELECT DISTINCT did FROM actions WHERE until > ?1 AND until <= ?2").bind(last, now).all();
  if (results.length) {
    await readAgain(db, results.map((r) => r.did));
    await putState(db, "limits_until", now);
  } else if (stored == null) await putState(db, "limits_until", now);
  return results.length;
}

/** The table authors' own tags were in before they were added up with the rest. */
async function movedTags(db, day) {
  if (await getState(db, "tags_moved")) return false;
  if (await db.prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'tags'").bind().first()) {
    await db.batch([
      db.prepare("INSERT OR IGNORE INTO inbox (did, kind, rkey, v) SELECT did, 'post', rkey, json_group_array(tag) FROM tags GROUP BY did, rkey"),
      db.prepare("DROP TABLE tags"),
    ]);
  }
  await putState(db, "tags_moved", day);
  return true;
}

/** People's tags, votes and decisions: every ten minutes, or every hour once
 *  the day's writes are already high. Nothing waiting: no writes. */
async function rollUpSaid(db, now, { budget, lastHuman = 0, ownerDid = "" } = {}) {
  if (budget && !budget.allows(ADDING_UP)) return { report: { waiting: "tomorrow" }, lastHuman };
  if (budget && !budget.allows(ADDING_HOURLY) && lastHuman && now - lastHuman < HOUR)
    return { report: { waiting: "hourly" }, lastHuman };
  const day = budget?.today?.()?.day ?? new Date(now * 1000).toISOString().slice(0, 10);
  const moved = await getState(db, "tags_moved");
  const until = await getState(db, "limits_until");
  // (Existing tags of theirs, a few posts at a time: queued as decisions so
  // the same update writes search.)
  const staff = await approveStaffTags(db, now, ownerDid);
  const waiting = await db.prepare("SELECT 1 AS n FROM inbox WHERE kind <> 'found' LIMIT 1").bind().first();
  const last = Number(until ?? now);
  const expired = (await db.prepare("SELECT DISTINCT did FROM actions WHERE until > ?1 AND until <= ?2").bind(last, now).all()).results;
  // (Nothing of theirs waiting, nothing ended, the one-time move already done,
  // and every existing staff tag already approved.)
  if (moved && until != null && !waiting && !expired.length && staff.done) return { report: { done: true, posts: 0 }, lastHuman };
  await movedTags(db, day);
  const ended = await endedLimits(db, now);
  if (waiting) await meet(db, now);
  const did = waiting ? await update(db, now, 1000, "said", ownerDid) : { done: true, posts: 0 };
  return { report: { ...did, ...(ended && { ended }), ...(staff.posts && { staff: staff.posts }) }, lastHuman: now };
}

/** What an AI found: once in each six-hour slot, then it waits. Nothing waiting:
 *  no writes. A slot that isn't finished goes on the next ten minutes. */
async function rollUpFound(db, now, { budget, foundSlot = null, ownerDid = "" } = {}) {
  const slot = Math.floor(now / FOUND_EVERY);
  if (foundSlot === slot) return { report: { done: slot }, foundSlot };
  if (budget && !budget.allows(ADDING_FOUND)) return { report: { waiting: "tomorrow" }, foundSlot };
  const waiting = await db.prepare("SELECT 1 AS n FROM inbox WHERE kind = 'found' LIMIT 1").bind().first();
  if (!waiting) return { report: { done: true, posts: 0 }, foundSlot: slot };
  const did = await update(db, now, 1000, "found", ownerDid);
  const left = await db.prepare("SELECT 1 AS n FROM inbox WHERE kind = 'found' LIMIT 1").bind().first();
  return { report: did, foundSlot: left ? foundSlot : slot };
}

/** Adds up what's waiting. [pace]: { foundSlot, lastHuman } from last time.
 *  People's first, then what an AI found. */
export async function rollUpTags(db, now, pace = {}) {
  const human = await rollUpSaid(db, now, pace);
  const found = await rollUpFound(db, now, { ...pace, foundSlot: pace.foundSlot });
  return { human: human.report, found: found.report, foundSlot: found.foundSlot, lastHuman: human.lastHuman };
}

/** [list] as JSON, in pieces that aren't too long. */
function pieces(list, most = 900_000) {
  const all = [];
  let size = Infinity;
  for (const x of list) {
    const one = JSON.stringify(x);
    if (size + one.length > most) { all.push([]); size = 0; }
    all.at(-1).push(one);
    size += one.length + 1;
  }
  return all;
}

/** How each person's own tags did on one post: person → [there, voted off]. */
function credits(said, names) {
  const on = new Set(names);
  return Object.entries(said.p ?? {}).filter(([, s]) => s.a).map(([p, { a }]) => { const n = a.filter((t) => on.has(t)).length; return [p, [n, a.length - n]]; });
}

/** Who else said, or voted for, how many of somebody's tags on one post:
 *  "person/who" → how many. */
function agreed(said) {
  const all = Object.entries(said.p ?? {}), pairs = new Map();
  for (const [p, { a }] of all) {
    if (!a) continue;
    for (const [q, s] of all) {
      const n = q === p ? 0 : a.filter((t) => s.a?.includes(t) || s.u?.includes(t)).length;
      if (n) pairs.set(`${p}/${q}`, n);
    }
  }
  return pairs;
}

/** Person → { not, staff } (see tagsOf). */
async function about(db, ids, now, ownerDid = "") {
  if (!ids.length) return {};
  const { results } = await db.prepare(`SELECT t.id, t.did, r.role, r.joined_at, r.good AS good0, r.bad AS bad0, t.good, t.bad,
      (SELECT json_group_array(a.limits) FROM actions a WHERE a.did = t.did AND a.undone_at IS NULL AND (a.until IS NULL OR a.until > ?2)) AS limits
    ${each} JOIN taggers t ON t.id = j.value LEFT JOIN roles r ON r.did = t.did`).bind(JSON.stringify(ids.map(Number)), now).all();
  return Object.fromEntries(results.map((r) => {
    const not = new Set(JSON.parse(r.limits).flatMap((l) => JSON.parse(l)));
    return [r.id, { not, staff: isStaff(r, ownerDid, not) }];
  }));
}

/** Owner always; an admin or a trusted tagger who has joined, isn't banned,
 *  may still tag, and (if trusted) hasn't slipped. */
function isStaff(r, ownerDid, not) {
  if (ownerDid && r.did === ownerDid) return true;
  if (!r.joined_at || (r.role !== "admin" && r.role !== "trusted")) return false;
  if (not.has("app") || not.has("tagging")) return false;
  return !(r.role === "trusted" && slipped({ role: r.role, good: r.good, bad: r.bad, good0: r.good0, bad0: r.bad0 }));
}

/** Whose tags already on posts still have to be approved: owner, admins and
 *  trusted taggers. Re-runs when that set changes. */
async function staffKey(db, ownerDid) {
  const { results } = await db.prepare("SELECT did, role FROM roles WHERE joined_at IS NOT NULL AND (role = 'admin' OR role = 'trusted')").bind().all();
  return [ownerDid || "", ...results.map((r) => `${r.role}:${r.did}`)].sort().join(",");
}

/** Approves tags already on posts that the owner, an admin or a trusted tagger
 *  added. Idempotent: a tag already decided stays as it is. A few posts a
 *  tick, so a day's reads stay well under the free plan. */
export async function approveStaffTags(db, now, ownerDid = "", posts = 200) {
  const set = await staffKey(db, ownerDid);
  const had = JSON.parse((await getState(db, "staff_tags")) ?? "null");
  let cursor = 0;
  if (had?.set === set && had.done) return { done: true, posts: 0 };
  if (had?.set === set) cursor = had.cursor ?? 0;
  const { results } = await db.prepare("SELECT id, did, rkey, said FROM tagged WHERE id > ? ORDER BY id LIMIT ?").bind(cursor, posts).all();
  if (!results.length) {
    await putState(db, "staff_tags", JSON.stringify({ set, done: true, cursor }));
    return { done: true, posts: 0 };
  }
  const parsed = results.map((r) => ({ ...r, said: JSON.parse(r.said) }));
  const ids = [...new Set(parsed.flatMap(({ said }) => [...Object.keys(said.p ?? {}), ...[said.ob].filter(Boolean).map(String)]))];
  const who = await about(db, ids, now, ownerDid);
  const decidedRows = [];
  for (const row of parsed) {
    const add = approveStaff(row.said, who);
    if (!add.length) continue;
    await db.prepare("UPDATE tagged SET said = ? WHERE id = ?").bind(JSON.stringify(row.said), row.id).run();
    for (const t of add) decidedRows.push({ did: "", kind: "decided", rkey: `${row.did}/${row.rkey} ${t}`, v: { ok: true } });
  }
  if (decidedRows.length) await wait(db, decidedRows);
  const next = results.at(-1).id, done = results.length < posts;
  await putState(db, "staff_tags", JSON.stringify({ set, done, cursor: next }));
  return { done, posts: results.length };
}

/** The rows of names that change when these tags' numbers do. */
async function renamed(db, changed) {
  const wanted = [...new Set(changed.flatMap(([t]) => starts(t)))];
  const rows = new Map(wanted.map((s) => [s, new Map()]));
  for (const r of (await db.prepare(`SELECT n.start, n.tags ${each} JOIN names n ON n.start = j.value`).bind(JSON.stringify(wanted)).all()).results) rows.set(r.start, new Map(JSON.parse(r.tags).map(([t, n, ai = 0]) => [t, [n, ai]])));
  for (const [tag, [n, ai]] of changed) {
    const [whole, ...tops] = starts(tag), all = rows.get(whole), had = all.get(tag) ?? [0, 0];
    const now = [Math.max(0, had[0] + n), Math.max(0, had[1] + ai)], there = now.some(Boolean);
    there ? all.set(tag, now) : all.delete(tag);
    // (The shorter ones only have the most used.)
    for (const s of tops) there ? rows.get(s).set(tag, now) : rows.get(s).delete(tag);
  }
  return [...rows].map(([start, tags]) => {
    const list = [...tags].sort(([, a], [, b]) => b[0] - a[0] || b[1] - a[1]).map(([t, [n, ai]]) => (ai ? [t, n, ai] : [t, n]));
    return { start, tags: JSON.stringify([...start].length > 1 ? list : list.slice(0, [...start].length ? 1000 : TOP)) };
  });
}

/** What these accounts said is read again, and counted the way it is now:
 *  something changed about what they may do. */
export const readAgain = (db, dids) =>
  db.prepare(`INSERT OR IGNORE INTO todo (did, coll) SELECT t.did, c.value ${each} JOIN taggers t ON t.did = j.value JOIN json_each(?2) c`)
    .bind(JSON.stringify(dids), JSON.stringify([TAGS, POST])).run();

// ── What's asked ──

/** How many posts each of [tags] has, by that very word: [people's, only an AI's]. */
async function countsOf(db, tags) {
  const by = new Map();
  for (const t of new Set(tags)) by.set(starts(t)[0], [...(by.get(starts(t)[0]) ?? []), t]);
  if (!by.size) return new Map();
  const { results } = await db.prepare(`SELECT (SELECT json_group_array(e.value) FROM json_each(n.tags) e WHERE e.value->>0 IN (SELECT t.value FROM json_each(j.value->'tags') t)) AS has ${each} JOIN names n ON n.start = j.value->>'start'`)
    .bind(JSON.stringify([...by].map(([start, tags]) => ({ start, tags })))).all();
  return new Map(results.flatMap((r) => JSON.parse(r.has).map((x) => (typeof x === "string" ? JSON.parse(x) : x)).map(([t, n, ai = 0]) => [t, [n, ai]])));
}

/** The same for tags by their real names, whatever they're called on a post.
 *  (One that others add has at least as many as each of those.) */
async function postsOf(db, l, tags) {
  const words = new Map(tags.map((t) => [t, l.none ? [t] : l.saidBy(t)])), counts = await countsOf(db, [...words.values()].flat());
  return new Map([...words].map(([t, all]) => {
    const by = new Map();
    for (const w of all) { const [n, ai] = counts.get(w) ?? [0, 0], had = by.get(l.name(w)) ?? [0, 0]; by.set(l.name(w), [had[0] + n, had[1] + ai]); }
    const n = Math.max(0, ...[...by.values()].map((x) => x[0]));
    return [t, [n, Math.max(n, ...[...by.values()].map((x) => x[0] + x[1])) - n]];
  }));
}

/** The most suggestions sent at once: enough for the app to go on by itself
 *  for the next letters. */
const SUGGESTED = 400;

/** Tags that start with [q], or have another word that does, most used first.
 *  is: those of its other names that do; finds: words that suggest it;
 *  adds: what comes with it; ai: how many more posts have it if what only an
 *  AI found counts. */
export async function named(db, q) {
  const start = [...q].slice(0, 2).join(""), l = await links(db);
  const row = await db.prepare("SELECT tags FROM names WHERE start = ?").bind(start).first();
  const found = new Map(), at = (tag) => { if (!found.has(tag)) found.set(tag, { tag, posts: 0 }); return found.get(tag); };
  for (const [t, n, ai = 0] of row ? JSON.parse(row.tags) : []) if (t.startsWith(q)) { const o = at(l.name(t)); o.posts += n; if (ai) o.ai = (o.ai ?? 0) + ai; }
  // (Without a letter it's just what's used most.)
  for (const kind of q ? ["is", "finds"] : [])
    for (const word of Object.keys(l[kind])) if (word.startsWith(q)) for (const o of [l[kind][word]].flat()) (at(l.name(o))[kind] ??= []).push(word);
  // Those a link has a say in have posts under other words too.
  const linked = [...found.keys()].filter((t) => found.get(t).is || found.get(t).finds || (!l.none && l.saidBy(t).length > 1));
  for (const [t, [n, ai]] of await postsOf(db, l, linked)) { const o = at(t); o.posts = n; delete o.ai; if (ai) o.ai = ai; }
  const all = [...found.values()].filter((t) => t.posts || t.ai || t.is || t.finds).sort((a, b) => b.posts - a.posts || (b.ai ?? 0) - (a.ai ?? 0) || (a.tag < b.tag ? -1 : 1));
  for (const t of all.slice(0, SUGGESTED)) { const adds = l.says(t.tag).filter((o) => o !== t.tag && l.name(o) === o); if (adds.length) t.adds = adds; }
  // (more: not all of them, ask again with another letter.)
  return { tags: all.slice(0, SUGGESTED), more: all.length > SUGGESTED || (!!row && [...start].length < 2) || undefined };
}

/** [n] of postsOf as one number: with what only an AI found, or without. */
const total = ([n, more] = [0, 0], ai) => n + (ai ? more : 0);
/** [tags] as they're looked up, with what only an AI found or without. */
const asked = (tags, ai) => (ai ? tags.flatMap((t) => [t, `~${t}`]) : tags);

/** How many posts a search for [tag] finds. (One that very many others add is
 *  only known to have as many as the most used of them.) */
async function postsWith(db, l, tag, ai) {
  const words = l.none ? [tag] : l.saidBy(tag), last = quarter(Date.now() / 1000 + 3600);
  if (words.length === 1 || words.length > 40) return total((await postsOf(db, l, [tag])).get(tag), ai);
  const has = await unpacked(db, asked(words, ai).flatMap((t) => Array.from({ length: last + 1 }, (_, q) => [rowOf(t, q), t])));
  return new Set([...has.values()].flat()).size;
}

/** A tag's own page: its links, both ways, and how many posts it and what it's linked to have. */
export async function tagPage(db, tag, ai) {
  const l = await links(db), name = l.name(tag), words = [name, ...l.names(name)];
  const { results } = await db.prepare(`SELECT id, kind, tag, other, at FROM links WHERE undone_at IS NULL AND id IN (SELECT k.id ${each} JOIN links k ON k.tag = j.value UNION SELECT k.id ${each} JOIN links k ON k.other = j.value) ORDER BY id`).bind(JSON.stringify(words)).all();
  return { tag: name, posts: await postsWith(db, l, name, ai), links: results };
}

const PAGE = 100, AT_ONCE = 4;

/** Posts newest first, from before [cursor] (seconds). [groups]: a post has
 *  one tag of each; [not]: it has none of these; [by]: it's this account's; [ai]: also
 *  by what only an AI found. */
export async function search(db, { groups = [], not = [], by, cursor, ai }) {
  const until = Number(cursor) || 1e12;
  const l = await links(db), wider = (g) => asked(l.none ? g : [...new Set(g.flatMap((t) => l.saidBy(t)))], ai);
  groups = groups.map(wider);
  not = wider(not);
  if (by) return byAccount(db, l, groups, not, by, until);
  const all = [...new Set([...groups.flat(), ...not])], found = [];
  // A year at a time, until there's enough.
  let from = quarter(Math.min(until, Date.now() / 1000 + 3600));
  for (; from >= 0 && found.length < PAGE; from -= AT_ONCE) {
    const quarters = Array.from({ length: Math.min(AT_ONCE, from + 1) }, (_, i) => from - i);
    const has = await unpacked(db, quarters.flatMap((q) => all.map((t) => [rowOf(t, q), t])));
    for (const q of quarters) {
      const of = (t) => has.get(`${rowOf(t, q)}/${t}`) ?? [];
      const others = groups.slice(1).map((g) => new Set(g.flatMap(of))), none = new Set(not.flatMap(of));
      found.push(...[...new Set(groups[0].flatMap(of))].filter((id) => timeIn(id) < until && others.every((g) => g.has(id)) && !none.has(id)).sort((a, b) => b - a));
    }
  }
  // (Those made in the same second go together, or the next page would miss some.)
  let end = Math.min(PAGE, found.length);
  while (end < found.length && end && timeIn(found[end]) === timeIn(found[end - 1])) end++;
  const shown = found.slice(0, end);
  const rows = new Map((await db.prepare(`SELECT t.id, t.did, t.rkey ${each} JOIN tagged t ON t.id = j.value`).bind(JSON.stringify(shown)).all()).results.map((r) => [r.id, r]));
  return {
    posts: shown.map((id) => rows.get(id)).filter(Boolean).map(uriOf),
    cursor: found.length > end || (found.length && from >= 0) ? timeIn(shown.at(-1)) : undefined,
  };
}

const uriOf = (r) => `at://${r.did}/app.bsky.feed.post/${r.rkey}`;

/** One account's posts: there are few enough to look through them. (Their
 *  keys are in the order they were made.) */
async function byAccount(db, l, groups, not, did, until) {
  const rows = (await db.prepare("SELECT id, did, rkey, said, tags FROM tagged WHERE did = ?1 AND rkey < ?2 ORDER BY rkey DESC LIMIT 500").bind(did, until >= 1e12 ? "~" : keyAt(until)).all()).results;
  const fits = (r) => { const has = new Set(tagsIn(r)); return groups.every((g) => g.some((t) => has.has(t))) && !not.some((t) => has.has(t)); };
  return { posts: rows.filter(fits).map(uriOf), cursor: rows.length === 500 ? timeIn(rows.at(-1).id) : undefined };
}

/** The first key a post made at [at] (seconds) could have (timeOf's other way). */
function keyAt(at) {
  let n = BigInt(at) * 1_000_000n << 10n, s = "";
  for (let i = 0; i < 13; i++) { s = "234567abcdefghijklmnopqrstuvwxyz"[Number(n & 31n)] + s; n >>= 5n; }
  return s;
}

/** A post's tags with what they add: people's first, then what only an AI
 *  found ([ai] says which those are). */
function shownOf(l, row, auto = []) {
  // (What was decided is so at once, though search has it with the next update.)
  const said = JSON.parse(row.said), k = said.k ?? {};
  const yes = [...new Set([...Object.keys(k).filter((t) => k[t]), ...auto.filter((t) => !Object.hasOwn(k, t))])];
  const tags = [...tagsIn(row).filter((t) => !Object.hasOwn(k, bare(t)) && !yes.includes(bare(t))), ...yes];
  const people = tags.filter((t) => !isAi(t)), spoken = new Set(people.flatMap((t) => l.says(t)));
  const shown = l.shown([...people, ...tags.filter(isAi).map(bare)]), ai = shown.tags.filter((t) => !spoken.has(t));
  return { ...shown, ...(ai.length && { ai }) };
}

/** [said], with [tags] approved (ok: true), removed (false), or up to everyone
 *  again (null). */
function decided(said, tags, ok) {
  const k = { ...said.k };
  for (const t of tags) if (ok === null) delete k[t]; else k[t] = ok ? 1 : 0;
  if (Object.keys(k).length) said.k = k; else delete said.k;
}

/** A trusted tagger or an admin decides about one tag of a post ([words]: each
 *  name it was given, the shown one first). Under the post that's so at once;
 *  search has it with the next update. [me]: { did, admin }. Says what's wrong
 *  with that, or nothing. */
export async function judge(db, me, key, words, ok, now) {
  const [did, rkey] = key.split("/");
  const last = await db.prepare(`SELECT d.by, d.admin, d.ok ${each} JOIN decisions d ON d.did = ?2 AND d.rkey = ?3 AND d.tag = j.value ORDER BY d.id DESC LIMIT 1`).bind(JSON.stringify(words), did, rkey).first();
  if (last && last.ok !== null && last.admin && !me.admin && last.by !== me.did) return "An admin decided on this tag";
  const row = await db.prepare("SELECT id, said, tags FROM tagged WHERE did = ? AND rkey = ?").bind(did, rkey).first();
  const said = JSON.parse(row?.said ?? "{}"), was = new Set([...(said.o ?? []), ...(said.i ?? []), ...Object.values(said.p ?? {}).flatMap(({ a }) => a ?? [])]);
  // (Approved by the name it really has there; the others are only free again.)
  const has = words.filter((t) => was.has(t)), yes = ok ? (has.length ? has : words.slice(0, 1)) : [];
  const each1 = words.map((t) => [t, ok && !yes.includes(t) ? null : ok]);
  if (row) {
    for (const [t, o] of each1) decided(said, [t], o);
    await db.prepare("UPDATE tagged SET said = ?1, tags = ?2 WHERE id = ?3").bind(JSON.stringify(said), row.tags || JSON.stringify(tagsIn(row)), row.id).run();
  }
  await db.prepare("INSERT INTO decisions (did, rkey, tag, ok, by, admin, at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)").bind(did, rkey, words[0], ok === null ? null : ok ? 1 : 0, me.did, me.admin ? 1 : 0, now).run();
  // (Nobody's name on it, so the last one is the one that counts.)
  await wait(db, each1.map(([t, o]) => ({ did: "", kind: "decided", rkey: `${key} ${t}`, v: { ok: o } })));
}

/** Everything that was decided about a post's tags, newest first. */
export async function judged(db, key) {
  const { results } = await db.prepare("SELECT tag, ok, by, at FROM decisions WHERE did = ? AND rkey = ? ORDER BY id DESC LIMIT 200").bind(...key.split("/")).all();
  return results.map((r) => ({ ...r, ok: r.ok === null ? undefined : !!r.ok }));
}

/** How a post's list says what isn't simply there. votes: tag → [how many
 *  people said or liked it, how many didn't]; low: more is said against it than
 *  for it, so it isn't in search; approved, removed: that was decided. */
function votesOf(l, row, shown, auto = []) {
  const said = JSON.parse(row.said), k = said.k ?? {}, on = new Set(shown.tags);
  const named = (yes) => [...new Set(Object.keys(k).filter((t) => !k[t] === !yes).map((t) => l.name(t)))];
  const approved = [...new Set([...named(true), ...auto.filter((t) => k[t] !== 0).map((t) => l.name(t))])];
  const removed = named(false).filter((t) => !approved.includes(t) && !on.has(t));
  const who = Object.create(null), votes = Object.create(null), words = Object.create(null);
  said.m?.forEach((ids, i) => ids.forEach((p) => (who[p] ??= { not: new Set() }).not.add(i ? "voting" : "tagging")));
  const all = votesIn(said, who);
  for (const t of new Set([...(said.i ?? []), ...all.flatMap(({ a }) => a ?? [])])) (words[l.name(t)] ??= []).push(t);
  for (const n in words) {
    const has = (list) => list?.some((t) => words[n].includes(t));
    votes[n] = [all.filter(({ a, u }) => has(a) || has(u)).length, all.filter(({ d }) => has(d)).length];
  }
  const low = Object.keys(votes).filter((n) => !on.has(n) && !removed.includes(n) && votes[n][1]);
  for (const n of [...low, ...removed]) if (words[n] && (words[n].length > 1 || words[n][0] !== n)) shown.words[n] ??= words[n];
  return { votes, ...(low.length && { low }), ...(approved.length && { approved }), ...(removed.length && { removed }) };
}

/** Who gave the post [key] any of [words] (what was really said, not what that
 *  adds). For admins' eyes only. An AI's has nobody. */
export async function addedBy(db, key, words) {
  const [did, rkey] = key.split("/");
  const row = await db.prepare("SELECT said FROM tagged WHERE did = ? AND rkey = ?").bind(did, rkey).first(), said = JSON.parse(row?.said ?? "{}");
  const has = (list) => list?.some((t) => words.includes(t));
  const ids = Object.entries(said.p ?? {}).filter(([, { a }]) => has(a)).map(([p]) => Number(p)).slice(0, 100);
  if (has(said.o) && said.ob && !ids.includes(said.ob)) ids.unshift(said.ob);
  if (!ids.length) return [];
  const { results } = await db.prepare(`SELECT t.did ${each} JOIN taggers t ON t.id = j.value`).bind(JSON.stringify(ids)).all();
  return results.map((r) => r.did);
}

/** The same for many posts at once, without how many posts each tag has. */
async function autoOf(db, row, now, ownerDid) {
  const said = JSON.parse(row.said);
  const ids = [...Object.keys(said.p ?? {}), ...[said.ob].filter(Boolean).map(String)];
  return [...staffAdded(said, await about(db, ids, now, ownerDid))];
}

export async function tagsForAll(db, uris, ownerDid = "", now = Math.floor(Date.now() / 1000)) {
  const keys = uris.map(postKey).filter(Boolean).map((k) => ({ did: k.split("/")[0], rkey: k.split("/")[1] })), l = await links(db);
  const { results } = await db.prepare(`SELECT t.did, t.rkey, t.said, t.tags ${each} JOIN tagged t ON t.did = j.value->>'did' AND t.rkey = j.value->>'rkey'`).bind(JSON.stringify(keys)).all();
  return Promise.all(results.map(async (r) => ({ uri: uriOf(r), ...shownOf(l, r, await autoOf(db, r, now, ownerDid)) })));
}

/** What a post is tagged with, most agreed on first, then what those add
 *  (from: which one did). words: what was really said, for one that's there by
 *  another name: votes are about that. */
export async function tagsFor(db, uri, ai, ownerDid = "", now = Math.floor(Date.now() / 1000)) {
  const key = postKey(uri);
  if (!key) return null;
  const [did, rkey] = key.split("/");
  const row = await db.prepare("SELECT said, tags FROM tagged WHERE did = ? AND rkey = ?").bind(did, rkey).first(), l = await links(db);
  if (!row) return { tags: [], from: {}, words: {}, posts: {} };
  const auto = await autoOf(db, row, now, ownerDid);
  const shown = shownOf(l, row, auto);
  return { ...shown, ...votesOf(l, row, shown, auto), posts: Object.fromEntries([...await postsOf(db, l, shown.tags)].map(([t, n]) => [t, total(n, ai)])) };
}
