// The community's tags: what people say is in a post, whoever's post it is.
//
// Everyone's tags and votes are records of their own (LEXICON.md section 6).
// What comes in waits in "inbox" until the day's update, which adds it all up:
// which tags each post has, and for each tag which posts have it. That's packed
// (a row has a 64th of all tags, and their posts of three months), so a search
// reads a few rows and the update writes few, whatever the posts are tagged with.
import { POST, TAGS, anyTag, timeOf } from "./records.js";

// ── What counts for how much ──

/** The author's own tags, what an AI found, and one person's word. */
const AUTHOR = 2, AI = 0.5;
/** What's said by who has a role. */
const ROLES = { owner: 5, admin: 5, trusted: 3 };

/** One person's word, by how their own tags did: [good] are still there,
 *  [bad] were voted off. Nobody has to do anything for it. */
export function weight({ good = 0, bad = 0, role } = {}) {
  if (role) return ROLES[role] ?? 1;
  const all = good + bad;
  if (all >= 10 && bad / all > 0.6) return 0.25;
  if (all >= 10 && bad / all > 0.3) return 0.5;
  if (good >= 200 && bad / all < 0.1) return 2;
  return 1;
}

/** Everything that was said of a post → its tags, most agreed on first.
 *  said: { o: the author's, ob: who that is, i: an AI's, p: { person: { a: added, u: agreed, d: not so } } }.
 *  [who]: person → { w: weight, not: Set of limits }. A tag is there as soon as
 *  somebody adds it, and gone once more is said against it than for it. */
export function tagsOf(said, who = {}) {
  const sums = new Map();
  const add = (tags, n) => tags?.forEach((t) => sums.set(t, (sums.get(t) ?? 0) + n));
  const not = (p, limit) => who[p]?.not?.has("app") || who[p]?.not?.has(limit);
  if (!not(said.ob, "tagging")) add(said.o, AUTHOR);
  add(said.i, AI);
  for (const [p, { a }] of Object.entries(said.p ?? {})) if (!not(p, "tagging")) add(a, who[p]?.w ?? 1);
  // (A vote is about a tag that's there: nobody adds one by voting for it.)
  const there = new Set(sums.keys());
  for (const [p, { u, d }] of Object.entries(said.p ?? {})) {
    if (not(p, "voting")) continue;
    const w = who[p]?.w ?? 1;
    add(u?.filter((t) => there.has(t)), w);
    add(d?.filter((t) => there.has(t)), -w);
  }
  return [...sums].filter(([, n]) => n >= 0).sort((a, b) => b[1] - a[1] || (a[0] < b[0] ? -1 : 1));
}

// ── The one rule ──
//
// A post whose tags say both that a character is a child and that it's sexual
// isn't in the tag search, and its address isn't kept. It takes both. When a
// tag that was wrong is voted off, the post is back with the next update.
// Nothing else is left out, here or anywhere.

const CHILD = /^(?:(?:cub|loli|shota|toddler|preteen|underage)(?:_.*|con)?|young(?:_(?!adults?$).*)?|(?:.*_)?(?:loli|shota)|child|children|kids?|baby|babies|infants?|toddlers|cubs|lolis|shotas|minors?|tweens?|teens?|teenagers?|little_(?:girl|boy)s?|(?:[0-9]|1[0-7])_?(?:yo|y_o|years?_old))$/;
const SEXUAL = new RegExp(
  "(?:^|[_():-])(?:sex|sexual|nsfw|explicit|porn|pornography|yiff|hentai|lewd|nude|nudity|naked|bottomless|topless|genitals?|genitalia|penis|penises|cock|dick|pussy|vagina|vaginal|vulva|clitoris|" +
  "anus|anal|testicles|scrotum|nipples?|areola|erection|arousal|aroused|horny|masturbation|masturbating|orgasm|cum|cumshot|creampie|ejaculation|precum|semen|" +
  "oral|fellatio|blowjob|cunnilingus|rimming|handjob|footjob|fingering|fucked|fucking|penetration|penetrating|penetrated|intercourse|threesome|gangbang|rape|molestation|" +
  "dildo|vibrator|buttplug|condom|bdsm|bondage|fetish|kink|incest)(?:$|[_():-])|^(?:knotting|bulge|presenting|spread_legs)$");

/** (e621 puts two in one, cub/adult, and says which with a word after it.) */
const parts = (tag) => tag.split("/").map((t) => t.replace(/_\([^()]*\)$/, ""));
export const leftOut = (tags) => { const all = tags.flatMap(parts); return all.some((t) => CHILD.test(t)) && all.some((t) => SEXUAL.test(t)); };

// ── What comes in ──

/** The most tags one person, or an AI, can say one post has. (A record can be
 *  up to a megabyte.) */
const MOST = 200;
const clean = (list) => (Array.isArray(list) ? [...new Set(list.slice(0, MOST).map(anyTag).filter(Boolean))] : []);
const POST_URI = /^at:\/\/(did:(?:plc:[a-z2-7]{24}|web:[a-zA-Z0-9.-]{1,200}))\/app\.bsky\.feed\.post\/([A-Za-z0-9.~-]{1,100})$/;
/** A post's address, as "did/rkey"; null if it isn't one. */
export const postKey = (uri) => { const m = typeof uri === "string" ? POST_URI.exec(uri) : null; return m && `${m[1]}/${m[2]}`; };

/** Someone's record about one post. The post is its key too, so there's one
 *  for each, and a deleted one still says which it was. */
export function saidRow(rkey, v) {
  const at = rkey.indexOf("_"), key = postKey(`at://${rkey.slice(0, at)}/app.bsky.feed.post/${rkey.slice(at + 1)}`);
  if (!key) return null;
  if (!v || postKey(v.post) !== key) return { key, said: null };
  const a = clean(v.add), d = clean(v.down).filter((t) => !a.includes(t)), u = clean(v.up).filter((t) => !a.includes(t) && !d.includes(t));
  const said = { ...(a.length && { a }), ...(u.length && { u }), ...(d.length && { d }) };
  return { key, said: Object.keys(said).length ? said : null };
}

/** What an AI found in up to 100 posts, sent at once. */
export const aiRows = (v) =>
  (Array.isArray(v?.posts) ? v.posts.slice(0, 100) : []).map((p) => ({ key: postKey(p?.uri), tags: clean(p?.tags).sort() })).filter((p) => p.key && p.tags.length);

const each = "FROM json_each(?1) j";

/** The most posts' worth of these one account can send in a day, a hundred at
 *  a time: about what a day's update has room for. */
export const BATCHES = 50;

/** What an AI found on [me]'s device, sent by the app and not written down
 *  anywhere public (LEXICON.md section 6). It waits without a name on it: from
 *  here on nobody can tell who had an AI look at which posts, us included. Only
 *  how many they sent today is kept. False: that's enough for today. */
export async function takeIn(db, me, key, v, now) {
  const posts = aiRows(v).map((p) => ({ uri: `at://${p.key.replace("/", "/app.bsky.feed.post/")}`, tags: p.tags }));
  if (!posts.length) return true;
  const { meta } = await db.prepare(`INSERT INTO sent (did, day, n) VALUES (?1, ?2, 1) ON CONFLICT (did) DO UPDATE SET n = CASE WHEN day = excluded.day THEN n + 1 ELSE 1 END, day = excluded.day WHERE day <> excluded.day OR n < ${BATCHES}`)
    .bind(me, Math.floor(now / 86400)).run();
  if (!meta.changes) return false;
  // (Sent twice, it's there once.)
  await wait(db, [{ did: "", kind: "found", rkey: await sha(`${me} ${key}`), v: { posts } }]);
  return true;
}

/** [rows]: { did, kind: "said"|"post"|"found", rkey, v } waits for the next update. */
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
const rowOf = (tag, q) => { let h = 2166136261; for (let i = 0; i < tag.length; i++) h = Math.imul(h ^ tag.charCodeAt(i), 16777619); return q * ROWS + ((h ^ (h >>> 15)) >>> 0) % ROWS; };
/** Numbers, highest first, as how far each is from the one before. */
const pack = (ids) => ids.map((id, i) => (i ? ids[i - 1] - id : id).toString(36)).join();
const unpack = (s) => { let id = 0; return s ? s.split(",").map((x, i) => (id = i ? id - parseInt(x, 36) : parseInt(x, 36))) : []; };
/** [asked]: [row, tag] → "row/tag" → its posts' numbers. */
async function unpacked(db, asked) {
  // (Row after row, so each is only taken apart once.)
  const sorted = [...asked].sort((a, b) => a[0] - b[0]);
  const { results } = await db.prepare(`SELECT p.k, j.value->>1 AS tag, json_extract(p.posts, '$."' || (j.value->>1) || '"') AS ids ${each} JOIN packed p ON p.k = j.value->>0`).bind(JSON.stringify(sorted)).all();
  return new Map(results.filter((r) => r.ids).map((r) => [`${r.k}/${r.tag}`, unpack(r.ids)]));
}
/** What a post's tags are. (What only an AI looked at has what it found: that's
 *  most of them, and it isn't kept twice.) */
const tagsIn = (row) => JSON.parse(row.tags || "null") ?? JSON.parse(row.said).i;

// ── The day's update ──

const sha = async (key) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(key)))].slice(0, 16).map((b) => b.toString(16).padStart(2, "0")).join("");
/** Where a tag's name is looked up: its first two letters, and its first. */
const starts = (tag) => { const l = [...tag]; return l.length > 1 ? [l[0] + l[1], l[0], ""] : [l[0], ""]; };
const TOP = 60;

/** Adds up some of what waits (as much as [posts] posts). Nothing is lost if
 *  it fails half way: it's all written at once. */
export async function update(db, now, ownerDid, posts = 1000) {
  const waiting = [];
  let n = 0;
  for (const r of (await db.prepare("SELECT did, kind, rkey, v FROM inbox LIMIT 1000").bind().all()).results) {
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
  const ids = await idsOf(db, dids);
  for (const { did, kind, rkey, v } of waiting) {
    const me = ids.get(did);
    if (kind === "post") change(`${did}/${rkey}`, (s) => { if (v?.length) s.o = v, s.ob = me; else delete s.o, delete s.ob; });
    // (No name on it: the first to have found something is as good as any.)
    else if (kind === "found") { for (const { key, tags } of aiRows(v)) change(key, (s) => { if (!s.i) s.i = tags; }); }
    else {
      const { key, said } = saidRow(rkey, v) ?? {};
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
    const credit = credits(said, was);
    changes.get(k.key).forEach((f) => f(said));
    return { ...k, row, hid, said, was, credit };
  });
  const who = await about(db, [...new Set(found.flatMap(({ said }) => [...Object.keys(said.p ?? {}), ...[said.ob].filter(Boolean).map(String)]))], now, ownerDid);

  // What that makes of each post.
  const keep = [], hide = [], noRow = [], noHid = [], moves = new Map(), good = new Map();
  const move = (tag, id, on) => { const k = `${rowOf(tag, quarter(timeIn(id)))}/${tag}`; if (!moves.has(k)) moves.set(k, []); moves.get(k).push({ id, on }); };
  for (const { did, rkey, h, first, slot, row, hid, said, was, credit } of found) {
    if (said.p && !Object.keys(said.p).length) delete said.p;
    const empty = !said.o && !said.i && !said.p;
    const tags = empty ? [] : tagsOf(said, who), names = tags.map(([t]) => t), out = leftOut(names);
    for (const [p, [g, b]] of credits(said, names)) { const c = good.get(p) ?? [0, 0]; good.set(p, [c[0] + g, c[1] + b]); }
    for (const [p, [g, b]] of credit) { const c = good.get(p) ?? [0, 0]; good.set(p, [c[0] - g, c[1] - b]); }
    const id = row?.id ?? (empty || out ? null : number({ first, slot }));
    // (Over thirty posts made in one second can't be told apart: made up ones.)
    if (id === null && !empty && !out) continue;
    const shown = empty || out ? [] : names;
    const old = row ? was : [];
    for (const t of old) if (!shown.includes(t)) move(t, id, false);
    for (const t of shown) if (!old.includes(t)) move(t, id, true);
    if (row && (empty || out)) noRow.push(row.id);
    if (hid && (empty || !out)) noHid.push(h);
    if (empty) continue;
    const kept = { said: JSON.stringify(said), tags: !said.o && !said.p && names.join() === said.i.join() ? "" : JSON.stringify(names) };
    // (What's left out is kept without saying which post it was: only
    // something new about that post finds it again.)
    if (out) hide.push({ h, ...kept });
    else keep.push({ id, did, rkey, ...kept });
  }

  // Each tag's posts, and how many it has.
  const asked = [...moves.keys()].map((k) => { const at = k.indexOf("/"); return [Number(k.slice(0, at)), k.slice(at + 1)]; });
  const packed = await unpacked(db, asked);
  const counts = new Map(), packs = new Map();
  for (const [k, tag] of asked) {
    const had = packed.get(`${k}/${tag}`) ?? [], ids = new Set(had);
    for (const { id, on } of moves.get(`${k}/${tag}`)) on ? ids.add(id) : ids.delete(id);
    counts.set(tag, (counts.get(tag) ?? 0) + ids.size - had.length);
    if (!packs.has(k)) packs.set(k, {});
    packs.get(k)[tag] = ids.size ? pack([...ids].sort((a, b) => b - a)) : null;
  }
  const names = await renamed(db, [...counts].filter(([, n]) => n));

  // (One statement can be handed two megabytes at most.)
  const some = (list, sql) => pieces(list).map((l) => db.prepare(sql).bind(`[${l.join()}]`));
  const g = (x) => `j.value->>'${x}'`;
  await db.batch([
    ...some(noRow, `DELETE FROM tagged WHERE id IN (SELECT j.value ${each})`),
    ...some(noHid, `DELETE FROM apart WHERE h IN (SELECT j.value ${each})`),
    ...some(keep, `INSERT INTO tagged (id, did, rkey, said, tags) SELECT ${["id", "did", "rkey", "said", "tags"].map(g)} ${each} WHERE true
      ON CONFLICT (id) DO UPDATE SET said = excluded.said, tags = excluded.tags WHERE said IS NOT excluded.said OR tags IS NOT excluded.tags`),
    ...some(hide, `INSERT OR REPLACE INTO apart (h, said, tags) SELECT ${g("h")}, ${g("said")}, ${g("tags")} ${each}`),
    // (Only what changed is sent, and a tag with no posts left goes.)
    ...some([...packs].map(([k, posts]) => ({ k, posts })), `INSERT INTO packed (k, posts) SELECT ${g("k")}, json_patch('{}', j.value->'posts') ${each} WHERE true
      ON CONFLICT (k) DO UPDATE SET posts = (SELECT json_patch(packed.posts, j.value->'posts') ${each} WHERE j.value->>'k' = packed.k)`),
    ...some([...packs].filter(([, posts]) => Object.values(posts).includes(null)).map(([k]) => k), `DELETE FROM packed WHERE k IN (SELECT j.value ${each}) AND posts = '{}'`),
    ...some(names, `INSERT OR REPLACE INTO names (start, tags) SELECT ${g("start")}, ${g("tags")} ${each}`),
    ...some([...good].filter(([, [a, b]]) => a || b).map(([id, [a, b]]) => ({ id: Number(id), a, b })), `UPDATE taggers SET good = max(0, good + v.a), bad = max(0, bad + v.b) FROM (SELECT ${g("id")} id, ${g("a")} a, ${g("b")} b ${each}) v WHERE taggers.id = v.id`),
    // (Nothing comes in meanwhile: there's one Reader, and it does one thing at a time.)
    ...some(waiting.map(({ did, kind, rkey }) => ({ did, kind, rkey })), `DELETE FROM inbox WHERE (did, kind, rkey) IN (SELECT ${g("did")}, ${g("kind")}, ${g("rkey")} ${each})`),
  ]);
  return { posts: found.length, tags: asked.length };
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

const idsOf = async (db, dids) => new Map((await db.prepare(`SELECT t.id, t.did ${each} JOIN taggers t ON t.did = j.value`).bind(JSON.stringify(dids)).all()).results.map((r) => [r.did, r.id]));

/** Person → { w, not } (see tagsOf). */
async function about(db, ids, now, ownerDid) {
  const { results } = await db.prepare(`SELECT t.id, t.did, t.good, t.bad, r.role, (SELECT json_group_array(a.limits) FROM actions a WHERE a.did = t.did AND a.undone_at IS NULL AND (a.until IS NULL OR a.until > ?2)) AS limits
    ${each} JOIN taggers t ON t.id = j.value LEFT JOIN roles r ON r.did = t.did AND r.joined_at IS NOT NULL`).bind(JSON.stringify(ids.map(Number)), now).all();
  return Object.fromEntries(results.map((r) => [r.id, { w: weight({ ...r, role: r.did === ownerDid ? "owner" : r.role }), not: new Set(JSON.parse(r.limits).flatMap((l) => JSON.parse(l))) }]));
}

/** The rows of names that change when these tags' numbers do. */
async function renamed(db, changed) {
  const wanted = [...new Set(changed.flatMap(([t]) => starts(t)))];
  const rows = new Map(wanted.map((s) => [s, new Map()]));
  for (const r of (await db.prepare(`SELECT n.start, n.tags ${each} JOIN names n ON n.start = j.value`).bind(JSON.stringify(wanted)).all()).results) rows.set(r.start, new Map(JSON.parse(r.tags)));
  for (const [tag, n] of changed) {
    const [whole, ...tops] = starts(tag), all = rows.get(whole), now = Math.max(0, (all.get(tag) ?? 0) + n);
    now ? all.set(tag, now) : all.delete(tag);
    // (The shorter ones only have the most used.)
    for (const s of tops) now ? rows.get(s).set(tag, now) : rows.get(s).delete(tag);
  }
  return [...rows].map(([start, tags]) => {
    const list = [...tags].sort((a, b) => b[1] - a[1]);
    return { start, tags: JSON.stringify([...start].length > 1 ? list : list.slice(0, [...start].length ? 1000 : TOP)) };
  });
}

/** What these accounts said is read again, and counted the way it is now:
 *  something changed about what they may do. */
export const readAgain = (db, dids) =>
  db.prepare(`INSERT OR IGNORE INTO todo (did, coll) SELECT t.did, c.value ${each} JOIN taggers t ON t.did = j.value JOIN json_each(?2) c`)
    .bind(JSON.stringify(dids), JSON.stringify([TAGS, POST])).run();

// ── What's asked ──

/** Tags that start with [q], most used first. */
export async function named(db, q) {
  const start = [...q].slice(0, 2).join("");
  const row = await db.prepare("SELECT tags FROM names WHERE start = ?").bind(start).first();
  return (row ? JSON.parse(row.tags) : []).filter(([t]) => t.startsWith(q)).slice(0, 20).map(([tag, posts]) => ({ tag, posts }));
}

const PAGE = 100, AT_ONCE = 4;

/** Posts newest first, from before [cursor] (seconds). [groups]: a post has
 *  one tag of each; [not]: it has none of these; [by]: it's this account's. */
export async function search(db, { groups = [], not = [], by, cursor }) {
  const until = Number(cursor) || 1e12;
  if (by) return byAccount(db, groups, not, by, until);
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
async function byAccount(db, groups, not, did, until) {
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

/** What a post is tagged with, most agreed on first. */
export async function tagsFor(db, uri) {
  const key = postKey(uri);
  if (!key) return null;
  const [did, rkey] = key.split("/");
  const row = await db.prepare("SELECT said, tags FROM tagged WHERE did = ? AND rkey = ?").bind(did, rkey).first();
  return row ? tagsIn(row) : [];
}
