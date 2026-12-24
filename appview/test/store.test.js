import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { blogRow, cleanTag, eventOf, iconRow, postRow, reviewRow, themeRow, timeOf } from "../src/records.js";
import { dropAccounts, dropBlogs, dropIcons, dropPosts, dropReviews, dropThemes, nextAccounts, saveBlogs, saveIcons, savePosts, saveReviews, saveThemes } from "../src/store.js";

/** As much of D1 as store.js uses, on Node's own SQLite. */
function database() {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  return {
    all: (sql, ...a) => db.prepare(sql).all(...a).map((r) => ({ ...r })),
    prepare: (sql) => ({ bind: (...a) => ({ run: () => ({ meta: { rows_written: db.prepare(sql).run(...a).changes } }) }) }),
    batch: async (list) => list.map((s) => s.run()),
  };
}

const review = (rkey, rating, more = {}) =>
  reviewRow("did:plc:a", rkey, { title: "Dune", creativeWorkType: "movie", rating, identifiers: { tmdbId: "438631", imdbId: "tt1" }, createdAt: "2026-01-01T00:00:00Z", posterUrl: "https://image.tmdb.org/x.jpg", ...more });
const numbers = (db) => db.all("SELECT title, reviews, rated, stars FROM titles ORDER BY id");
const RKEY = "3mabcdefghi2x", AT = `at://did:plc:a/app.bsky.feed.post/${RKEY}`;

test("a review never keeps a picture", () => assert.ok(!/poster|image/.test(JSON.stringify(review("1", 8)))));

test("a title's cover is the first one kept on Bluesky, and goes with its review", async () => {
  const db = database(), cid = "bafkrei" + "a".repeat(52);
  const poster = { $type: "blob", ref: { $link: cid }, mimeType: "image/jpeg", size: 1 };
  await saveReviews(db, [review("1", 8), review("2", 8, { poster }), review("3", 8, { poster: { ...poster, mimeType: "text/html" } })]);
  assert.deepEqual(db.all("SELECT rkey, cid FROM covers"), [{ rkey: "2", cid }]);
  await dropReviews(db, [{ did: "did:plc:a", rkey: "2" }]);
  assert.equal(db.all("SELECT * FROM covers").length, 0);
});

test("the same work is one title, whoever has more ids", () => {
  assert.equal(review("1", 8).key, review("2", 8, { identifiers: { tmdbId: "438631" }, title: "Dune: Part One" }).key);
  assert.notEqual(review("1", 8).key, review("1", 8, { creativeWorkType: "tv_show" }).key);
});

test("a title's numbers follow its reviews", async () => {
  const db = database();
  await saveReviews(db, [review("1", 8), review("2", 5), review("3", undefined)]);
  assert.deepEqual(numbers(db), [{ title: "Dune", reviews: 3, rated: 2, stars: 13 }]);
  assert.equal(await saveReviews(db, [review("1", 8)]), 0, "unchanged: nothing written");
  await saveReviews(db, [review("1", 10)]);
  assert.deepEqual(numbers(db), [{ title: "Dune", reviews: 3, rated: 2, stars: 15 }]);
  await saveReviews(db, [review("1", 10, { title: "Arrival", identifiers: { tmdbId: "329865" } })]);
  await dropReviews(db, [{ did: "did:plc:a", rkey: "2" }]);
  assert.deepEqual(numbers(db), [{ title: "Dune", reviews: 1, rated: 0, stars: 0 }, { title: "Arrival", reviews: 1, rated: 1, stars: 10 }]);
  assert.equal(db.all("SELECT rowid FROM titles_fts WHERE titles_fts MATCH 'arr*'").length, 1);
});

test("someone else's post, or one from the future, isn't kept", () => {
  assert.equal(postRow("did:plc:b", RKEY, { post: AT }), null);
  assert.equal(postRow("did:plc:a", RKEY, { post: AT }, 0), null);
});

test("a deleted account leaves nothing", async () => {
  const db = database();
  await saveReviews(db, [review("1", 8)]);
  await dropAccounts(db, ["did:plc:a"]);
  assert.deepEqual(numbers(db), [{ title: "Dune", reviews: 0, rated: 0, stars: 0 }]);
});

test("tags are written one way", () => {
  assert.equal(cleanTag(" Virtual Reality "), "virtual_reality");
  assert.equal(cleanTag("a".repeat(65)), null);
  assert.equal(cleanTag(3), null);
});

test("icons: only those that aren't round and still", async () => {
  const db = database(), cid = "bafkrei" + "b".repeat(52), video = { ref: { $link: cid }, mimeType: "video/mp4" };
  assert.equal(iconRow("did:plc:a", { iconShape: "circle" }), null);
  assert.equal(iconRow("did:plc:a", { iconVideo: { ...video, mimeType: "image/png" } }), null);
  await saveIcons(db, [iconRow("did:plc:a", { iconShape: "square", iconVideo: video }), iconRow("did:plc:b", { iconVideo: video })]);
  assert.equal(await saveIcons(db, [iconRow("did:plc:b", { iconVideo: video })]), 0);
  await saveIcons(db, [iconRow("did:plc:a", { iconShape: "square" })]);
  await dropIcons(db, ["did:plc:b"]);
  assert.deepEqual(db.all("SELECT * FROM icons"), [{ did: "did:plc:a", square: 1, video: null }]);
  await dropAccounts(db, ["did:plc:a"]);
  assert.equal(db.all("SELECT * FROM icons").length, 0);
});

test("a theme keeps what its card shows, however its record is written", () => {
  const cid = "bafkrei" + "a".repeat(52), blob = (mimeType) => ({ $type: "blob", ref: { $link: cid }, mimeType, size: 1 });
  const row = themeRow("did:plc:a", RKEY, { name: "  Mossy ", fill: { vivid: 420, light: 5000 }, page: { vivid: 0.4 }, strength: 500, icons: ["mail", "cup", "home"], preview: { background: blob("image/png"), icons: blob("text/html") } });
  assert.equal(row.name, "Mossy");
  assert.deepEqual(JSON.parse(row.look), { fill: [420, 1000], background: cid, strength: 500, has: ["home", "mail"], count: 3 });
  assert.equal(themeRow("did:plc:a", RKEY, { name: " " }), null);
  assert.equal(themeRow("did:plc:a", "mine", { name: "Mossy" }), null);
});

test("a theme is changed in place, and goes with its account", async () => {
  const db = database(), row = (name) => themeRow("did:plc:a", RKEY, { name });
  await saveThemes(db, [row("Mossy")]);
  assert.equal(await saveThemes(db, [row("Mossy")]), 0, "unchanged: nothing written");
  await saveThemes(db, [row("Fern")]);
  assert.deepEqual(db.all("SELECT name FROM themes"), [{ name: "Fern" }]);
  await dropThemes(db, [{ did: "did:plc:a", rkey: RKEY }]);
  assert.equal(db.all("SELECT * FROM themes").length, 0);
  await saveThemes(db, [row("Fern")]);
  await dropAccounts(db, ["did:plc:a"]);
  assert.equal(db.all("SELECT * FROM themes").length, 0);
});

test("a message of Jetstream's", () => {
  const say = (type, more) => JSON.stringify({ $type: "message", payload: { $type: "network.bsky.jetstream.subscribeEvents#" + type, ...more } });
  const it = { seq: 5, did: "did:plc:a", time: "2026-12-24T00:00:01.000002Z", rev: "r", operation: "create", collection: "x.y.z", rkey: "1", record: { a: 1 }, cid: "c" };
  assert.deepEqual(eventOf(say("commit", it)), { time: Date.parse("2026-12-24T00:00:01Z") * 1000 + 2, did: "did:plc:a", coll: "x.y.z", rkey: "1", record: { a: 1 } });
  assert.equal(eventOf(say("commit", { ...it, operation: "delete", record: undefined })).record, null);
  assert.deepEqual(eventOf(say("info", { name: "OutdatedCursor" })), { missed: "OutdatedCursor" });
  assert.equal(eventOf(say("account", it)), null);
});

test("accounts are gone through a few at a time", async () => {
  const db = database(), all = db.all;
  const of = (did, n) => Array.from({ length: n }, (_, i) => reviewRow(did, "r" + i, { title: "T" + i, createdAt: "2026-01-01T00:00:00Z" }));
  await saveReviews(db, [...of("did:a", 3), ...of("did:c", 2), ...of("did:d", 1)]);
  all("INSERT INTO users VALUES ('did:b', 1), ('did:c', 1)");
  const d1 = { prepare: (sql) => ({ bind: (...a) => ({ all: async () => ({ results: all(sql, ...a) }) }) }) };
  assert.deepEqual(await nextAccounts(d1, "", 3), ["did:a", "did:b", "did:c"]);
  assert.deepEqual(await nextAccounts(d1, "did:c", 3), ["did:d"]);
  assert.deepEqual(await nextAccounts(d1, "did:d", 3), []);
});

test("a blog is kept with its title and tags, and follows its record", async () => {
  const db = database(), all = () => db.all("SELECT did, rkey, title, tags FROM blogs");
  const row = (more) => blogRow("did:plc:a", RKEY, { document: `at://did:plc:a/site.standard.document/${RKEY}`, title: " My trip ", tags: ["Road Trip", "road_trip", "a|b", 5], ...more });
  assert.equal(row({ document: `at://did:plc:b/site.standard.document/${RKEY}` }), null, "someone else's");
  assert.equal(row({ title: "" }), null);
  await saveBlogs(db, [row()]);
  assert.deepEqual(all(), [{ did: "did:plc:a", rkey: RKEY, title: "My trip", tags: '["road_trip"]' }]);
  assert.equal(await saveBlogs(db, [row()]), 0, "unchanged: nothing written");
  await saveBlogs(db, [row({ title: "Our trip", tags: undefined })]);
  assert.deepEqual(all().map((b) => [b.title, b.tags]), [["Our trip", "[]"]]);
  await dropBlogs(db, [{ did: "did:plc:a", rkey: RKEY }]);
  assert.equal(all().length, 0);
  await saveBlogs(db, [row()]);
  await dropAccounts(db, ["did:plc:a"]);
  assert.equal(all().length, 0);
});
