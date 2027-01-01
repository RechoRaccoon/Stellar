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
  ]);
}

/** [gone]: [{did, rkey}] */
export const dropReviews = (db, gone) => (gone.length ? run(db, ["reviews", "covers"].map((t) => db.prepare(`DELETE FROM ${t} WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone)))) : 0);

export const dropPosts = (db, gone) =>
  gone.length ? run(db, [db.prepare(`DELETE FROM posts WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone))]) : 0;

export const saveThemes = (db, rows) =>
  rows.length ? run(db, [db.prepare(`INSERT INTO themes (did, rkey, at, name, look) SELECT ${f("did")}, ${f("rkey")}, ${f("at")}, ${f("name")}, ${f("look")} ${each} WHERE true
    ON CONFLICT (did, rkey) DO UPDATE SET name = excluded.name, look = excluded.look WHERE name IS NOT excluded.name OR look IS NOT excluded.look`).bind(JSON.stringify(rows))]) : 0;

export const dropThemes = (db, gone) =>
  gone.length ? run(db, [db.prepare(`DELETE FROM themes WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone))]) : 0;

export const saveBlogs = (db, rows) =>
  rows.length ? run(db, [db.prepare(`INSERT INTO blogs (did, rkey, at, title, tags) SELECT ${f("did")}, ${f("rkey")}, ${f("at")}, ${f("title")}, ${f("tags")} ${each} WHERE true
    ON CONFLICT (did, rkey) DO UPDATE SET title = excluded.title, tags = excluded.tags WHERE title IS NOT excluded.title OR tags IS NOT excluded.tags`).bind(JSON.stringify(rows))]) : 0;

export const dropBlogs = (db, gone) =>
  gone.length ? run(db, [db.prepare(`DELETE FROM blogs WHERE (did, rkey) IN (SELECT ${f("did")}, ${f("rkey")} ${each})`).bind(JSON.stringify(gone))]) : 0;

export const saveIcons = (db, rows) =>
  rows.length ? run(db, [db.prepare(`INSERT INTO icons (did, square, video) SELECT ${f("did")}, ${f("square")}, ${f("video")} ${each} WHERE true
    ON CONFLICT (did) DO UPDATE SET square = excluded.square, video = excluded.video WHERE square IS NOT excluded.square OR video IS NOT excluded.video`).bind(JSON.stringify(rows))]) : 0;

export const saveColors = (db, rows) =>
  rows.length ? run(db, [db.prepare(`INSERT INTO colors (did, color) SELECT ${f("did")}, ${f("color")} ${each} WHERE true
    ON CONFLICT (did) DO UPDATE SET color = excluded.color WHERE color IS NOT excluded.color`).bind(JSON.stringify(rows))]) : 0;

export const dropColors = (db, dids) => (dids.length ? run(db, [db.prepare("DELETE FROM colors WHERE did IN (SELECT value FROM json_each(?1))").bind(JSON.stringify(dids))]) : 0);

export const dropIcons = (db, dids) => (dids.length ? run(db, [db.prepare("DELETE FROM icons WHERE did IN (SELECT value FROM json_each(?1))").bind(JSON.stringify(dids))]) : 0);

export const saveUsers = (db, dids, now) =>
  dids.length ? run(db, [db.prepare("INSERT OR IGNORE INTO users (did, since) SELECT value, ?2 FROM json_each(?1)").bind(JSON.stringify(dids), Math.floor(now / 1000))]) : 0;

/** Accounts that were deleted: everything of theirs goes too. (What they said
 *  of others' posts is only a number's from then on.) */
export const dropAccounts = (db, dids) =>
  dids.length ? run(db, [
    db.prepare("DELETE FROM agreed WHERE tagger IN (SELECT t.id FROM json_each(?1) j JOIN taggers t ON t.did = j.value)").bind(JSON.stringify(dids)),
    ...["reviews", "covers", "posts", "tagged", "inbox", "taggers", "icons", "colors", "themes", "blogs", "users", "todo", "behind", "ai_pace"].map((t) => db.prepare(`DELETE FROM ${t} WHERE did IN (SELECT value FROM json_each(?1))`).bind(JSON.stringify(dids))),
  ]) : 0;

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
