// Writes rows. Each kind goes in one statement however many there are: the
// free plan counts statements as well as rows.

/** What [batch] wrote, in rows. */
async function run(db, statements) {
  if (!statements.length) return 0;
  const done = await db.batch(statements);
  return done.reduce((n, r) => n + (r.meta?.rows_written ?? 0), 0);
}

const each = "FROM json_each(?1) j";
const f = (name) => `j.value->>'${name}'`;

export async function saveReviews(db, rows) {
  if (!rows.length) return 0;
  const json = JSON.stringify(rows);
  return run(db, [
    db.prepare(`INSERT INTO titles (key, kind, title, year, ids) SELECT ${f("key")}, ${f("kind")}, ${f("title")}, ${f("year")}, ${f("ids")} ${each} WHERE true ON CONFLICT (key) DO NOTHING`).bind(json),
    // (Read again unchanged, a review writes nothing.)
    db.prepare(`INSERT INTO reviews (title, did, rkey, rating, spoiler, text, at)
      SELECT t.id, ${f("did")}, ${f("rkey")}, ${f("rating")}, ${f("spoiler")}, ${f("text")}, ${f("at")} ${each} JOIN titles t ON t.key = ${f("key")} WHERE true
      ON CONFLICT (did, rkey) DO UPDATE SET title = excluded.title, rating = excluded.rating, spoiler = excluded.spoiler, text = excluded.text, at = excluded.at
      WHERE title IS NOT excluded.title OR rating IS NOT excluded.rating OR spoiler IS NOT excluded.spoiler OR text IS NOT excluded.text OR at IS NOT excluded.at`).bind(json),
    db.prepare(`INSERT INTO covers (title, did, rkey, cid) SELECT t.id, ${f("did")}, ${f("rkey")}, ${f("cover")} ${each} JOIN titles t ON t.key = ${f("key")}
      WHERE ${f("cover")} IS NOT NULL ON CONFLICT (title) DO NOTHING`).bind(json),
  ]);
}

export async function savePosts(db, rows) {
  if (!rows.length) return 0;
  const posts = JSON.stringify(rows);
  return run(db, [
    db.prepare(`INSERT OR IGNORE INTO posts (did, rkey, at) SELECT ${f("did")}, ${f("rkey")}, ${f("at")} ${each}`).bind(posts),
    // Tags its author took off again. (Ours stay as we put them.)
    db.prepare(`DELETE FROM tags WHERE by_us = 0 AND (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})
      AND NOT EXISTS (SELECT 1 ${each}, json_each(j.value, '$.tags') g WHERE ${f("did")} = tags.did AND ${f("rkey")} = tags.rkey AND g.value = tags.tag)`).bind(posts),
    db.prepare(`INSERT OR IGNORE INTO tags (tag, at, did, rkey) SELECT g.value, ${f("at")}, ${f("did")}, ${f("rkey")} ${each}, json_each(j.value, '$.tags') g`).bind(posts),
  ]);
}

/** [gone]: [{did, rkey}] */
export const dropReviews = (db, gone) => (gone.length ? run(db, ["reviews", "covers"].map((t) => db.prepare(`DELETE FROM ${t} WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone)))) : 0);

export const dropPosts = (db, gone) =>
  gone.length ? run(db, ["posts", "tags"].map((t) => db.prepare(`DELETE FROM ${t} WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone)))) : 0;

export const saveIcons = (db, rows) =>
  rows.length ? run(db, [db.prepare(`INSERT INTO icons (did, square, video) SELECT ${f("did")}, ${f("square")}, ${f("video")} ${each} WHERE true
    ON CONFLICT (did) DO UPDATE SET square = excluded.square, video = excluded.video WHERE square IS NOT excluded.square OR video IS NOT excluded.video`).bind(JSON.stringify(rows))]) : 0;

export const dropIcons = (db, dids) => (dids.length ? run(db, [db.prepare("DELETE FROM icons WHERE did IN (SELECT value FROM json_each(?1))").bind(JSON.stringify(dids))]) : 0);

export const saveUsers = (db, dids, now) =>
  dids.length ? run(db, [db.prepare("INSERT OR IGNORE INTO users (did, since) SELECT value, ?2 FROM json_each(?1)").bind(JSON.stringify(dids), Math.floor(now / 1000))]) : 0;

/** Accounts that were deleted: everything of theirs goes too. */
export const dropAccounts = (db, dids) =>
  dids.length ? run(db, ["reviews", "covers", "posts", "tags", "icons", "users", "todo"].map((t) => db.prepare(`DELETE FROM ${t} WHERE did IN (SELECT value FROM json_each(?1))`).bind(JSON.stringify(dids)))) : 0;

/** The [n] accounts we have anything of that come after [did]. (One row read
 *  for each, not all of their reviews.) */
export async function nextAccounts(db, did, n) {
  const after = (x) => `(SELECT min(d) FROM (SELECT min(did) AS d FROM reviews WHERE did > ${x} UNION ALL SELECT min(did) FROM users WHERE did > ${x}))`;
  const { results } = await db.prepare(
    `WITH RECURSIVE a(did) AS (SELECT ${after("?1")} UNION ALL SELECT ${after("a.did")} FROM a WHERE a.did IS NOT NULL LIMIT ?2)
     SELECT did FROM a WHERE did IS NOT NULL`,
  ).bind(did, n).all();
  return results.map((r) => r.did);
}

export async function getState(db, k) {
  return (await db.prepare("SELECT v FROM state WHERE k = ?").bind(k).first())?.v ?? null;
}

export const putState = (db, k, v) => run(db, [db.prepare("INSERT INTO state (k, v) VALUES (?1, ?2) ON CONFLICT (k) DO UPDATE SET v = excluded.v").bind(k, String(v))]);
