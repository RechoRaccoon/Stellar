import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { dropAccounts } from "../src/store.js";
import { BATCHES, leftOut, named, readAgain, search, tagsFor, takeIn, update, wait, weight } from "../src/tags.js";

const did = (c) => "did:plc:" + c.repeat(24);
const ANN = did("a"), BOB = did("b"), CAT = did("c"), OWNER = did("o");
/** Keys of posts made one after the other. */
const KEYS = ["3maaaaaaaaa2a", "3mbbbbbbbbb2b", "3mccccccccc2c"], NOW = 1_800_000_000;
const uri = (n, by = ANN) => `at://${by}/app.bsky.feed.post/${KEYS[n]}`;

function world() {
  const sql = new DatabaseSync(":memory:"), plans = [];
  sql.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  const prepare = (q) => {
    plans.push(q);
    const s = sql.prepare(q);
    return { bind: (...a) => ({ reads: /^SELECT/.test(q), run: () => { const n = Number(s.run(...a).changes); return { meta: { rows_written: n, changes: n } }; }, all: () => ({ results: s.all(...a).map((r) => ({ ...r })) }), first: () => s.get(...a) ?? null }) };
  };
  const db = { prepare, batch: async (list) => { sql.exec("BEGIN"); try { const r = list.map((s) => (s.reads ? s.all() : s.run())); sql.exec("COMMIT"); return r; } catch (e) { sql.exec("ROLLBACK"); throw e; } } };
  const said = (who, n, v, by = ANN) => wait(db, [{ did: who, kind: "said", rkey: `${by}_${KEYS[n]}`, v: v && { post: uri(n, by), ...v } }]);
  const w = {
    sql, db, plans, said,
    author: (n, tags) => wait(db, [{ did: ANN, kind: "post", rkey: KEYS[n], v: tags }]),
    ai: (who, key, posts) => takeIn(db, who, key, { posts }, NOW),
    day: async (now = NOW) => { while (!(await update(db, now, OWNER)).done); },
    tags: (n) => tagsFor(db, uri(n)),
    find: async (...tags) => (await search(db, { groups: tags.map((t) => t.split("|")) })).posts,
  };
  return w;
}

test("a tag is there right away, whoever's post it is, and searchable", async () => {
  const w = world();
  await w.author(0, ["furry"]);
  await w.said(BOB, 0, { add: ["Red Panda", "sunset"] });
  await w.said(BOB, 1, { add: ["sunset"] });
  await w.day();
  assert.deepEqual(await w.tags(0), ["furry", "red_panda", "sunset"]);
  assert.deepEqual(await w.find("sunset"), [uri(1), uri(0)]);
  assert.deepEqual(await w.find("sunset", "furry"), [uri(0)]);
  assert.deepEqual(await w.find("furry", "nothing"), []);
  assert.deepEqual(await named(w.db, "su"), [{ tag: "sunset", posts: 2 }]);
  assert.deepEqual((await named(w.db, "")).map((t) => t.tag)[0], "sunset");
  assert.equal(w.sql.prepare("SELECT count(*) n FROM inbox").get().n, 0);
});

test("a search can say either, not, and whose", async () => {
  const w = world(), ask = async (o) => (await search(w.db, o)).posts;
  await w.author(0, ["cat"]); await w.author(1, ["dog", "wet"]); await w.said(CAT, 2, { add: ["dog", "male/male"] }, BOB);
  await w.day();
  assert.deepEqual(await ask({ groups: [["cat", "dog"]] }), [uri(2, BOB), uri(1), uri(0)]);
  assert.deepEqual(await ask({ groups: [["cat", "dog"]], not: ["wet"] }), [uri(2, BOB), uri(0)]);
  assert.deepEqual(await ask({ by: ANN }), [uri(1), uri(0)]);
  assert.deepEqual(await ask({ by: ANN, groups: [["dog"]] }), [uri(1)]);
  assert.deepEqual(await w.find("male/male"), [uri(2, BOB)]);
});

test("every post is on one page or the next", async () => {
  const w = world(), key = (i) => { let n = BigInt(1_700_000_000 + i * 40_000) * 1_000_000n << 10n, s = ""; for (let j = 0; j < 13; j++) { s = "234567abcdefghijklmnopqrstuvwxyz"[Number(n & 31n)] + s; n >>= 5n; } return s; };
  await wait(w.db, Array.from({ length: 350 }, (_, i) => ({ did: ANN, kind: "post", rkey: key(i), v: i % 3 ? ["x", "y"] : ["x"] })));
  await w.day();
  for (const [ask, n] of [[{ groups: [["x"]] }, 350], [{ groups: [["x"], ["y"]] }, 233], [{ groups: [["x"]], not: ["y"] }, 117], [{ by: ANN }, 350]]) {
    const all = [];
    let cursor, pages = 0;
    do { const r = await search(w.db, { ...ask, cursor }); all.push(...r.posts); cursor = r.cursor; } while (cursor && ++pages < 30);
    assert.equal(all.length, n);
    assert.equal(new Set(all).size, n);
    assert.deepEqual(all, [...all].sort().reverse());
  }
});

test("votes hide a tag, and taking them back shows it again", async () => {
  const w = world();
  await w.said(BOB, 0, { add: ["dog"] });
  await w.said(CAT, 0, { down: ["dog", "never_there"], up: ["also_not"] });
  await w.day();
  assert.deepEqual(await w.tags(0), ["dog"]);
  await w.said(ANN, 0, { down: ["dog"] });
  await w.day();
  assert.deepEqual(await w.tags(0), []);
  assert.deepEqual(await w.find("dog"), []);
  assert.deepEqual(await named(w.db, "do"), []);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 0, bad: 1 });
  await w.said(ANN, 0, null);
  await w.day();
  assert.deepEqual(await w.find("dog"), [uri(0)]);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 1, bad: 0 });
});

test("an AI's tags count until they're voted off", async () => {
  const w = world();
  await w.ai(BOB, "1", [{ uri: uri(0), tags: ["fox", "tree"] }, { uri: uri(1), tags: ["fox"] }, { uri: "nonsense", tags: ["x"] }]);
  await w.day();
  assert.deepEqual(await w.find("fox"), [uri(1), uri(0)]);
  await w.said(CAT, 0, { down: ["tree"] });
  await w.day();
  assert.deepEqual(await w.find("fox"), [uri(1), uri(0)]);
  assert.deepEqual(await w.find("tree"), []);
});

test("the one rule takes both, keeps no address, and ends with the wrong tag", async () => {
  assert.ok(!leftOut(["cub", "forest"]) && !leftOut(["nude", "fox"]) && leftOut(["cub", "nude"]));
  assert.ok(!leftOut(["young_adult", "sex"]) && !leftOut(["babyfur", "nude"]) && !leftOut(["club", "nude"]) && !leftOut(["cub", "essex", "analog"]));
  assert.ok(leftOut(["adult/cub", "nude"]) && !leftOut(["male/male", "nude"]));
  const w = world();
  await w.author(0, ["cub", "forest"]);
  await w.day();
  assert.deepEqual(await w.find("forest"), [uri(0)]);
  await w.said(BOB, 0, { add: ["nude"] });
  await w.day();
  assert.deepEqual(await w.find("forest"), []);
  assert.deepEqual(await w.tags(0), []);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM tagged").get().n, 0);
  assert.ok(!JSON.stringify(w.sql.prepare("SELECT * FROM apart").all()).includes(KEYS[0]));
  await w.said(CAT, 0, { down: ["nude"] });
  await w.said(OWNER, 0, { down: ["nude"] });
  await w.day();
  assert.deepEqual(await w.find("forest"), [uri(0)]);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM apart").get().n, 0);
});

test("who may not tag or vote isn't counted, until they may again", async () => {
  const w = world();
  await w.said(BOB, 0, { add: ["spam"] });
  await w.day();
  w.sql.prepare("INSERT INTO actions (did, by, at, limits, reason) VALUES (?, ?, ?, '[\"tagging\"]', 'x')").run(BOB, OWNER, NOW);
  await readAgain(w.db, [BOB]);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM todo WHERE did = ?").get(BOB).n, 2);
  await w.said(BOB, 0, { add: ["spam"] });
  await w.day();
  assert.deepEqual(await w.find("spam"), []);
  w.sql.exec(`UPDATE actions SET undone_at = ${NOW}`);
  await w.said(BOB, 0, { add: ["spam"] });
  await w.day();
  assert.deepEqual(await w.find("spam"), [uri(0)]);
});

test("trust is earned", () => {
  assert.equal(weight({}), 1);
  assert.equal(weight({ good: 300, bad: 5 }), 2);
  assert.equal(weight({ good: 2, bad: 20 }), 0.25);
  assert.equal(weight({ good: 2, bad: 20, role: "admin" }), 5);
});

test("a deleted account's posts are gone from the search", async () => {
  const w = world();
  await w.author(0, ["furry"]);
  await w.day();
  await dropAccounts(w.db, [ANN]);
  assert.deepEqual(await w.find("furry"), []);
});

test("a second time changes nothing, and nothing reads a whole table", async () => {
  const w = world();
  for (let i = 0; i < 2; i++) {
    await w.author(0, ["furry"]); await w.said(BOB, 0, { add: ["dog"], up: ["furry"] }); await w.ai(CAT, "1", [{ uri: uri(1), tags: ["fox"] }]);
    await w.day();
  }
  await w.find("furry", "dog"); await named(w.db, "fu"); await w.tags(0);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 1, bad: 0 });
  const whole = [...new Set(w.plans)].map((q) => [q.slice(0, 90), w.sql.prepare("EXPLAIN QUERY PLAN " + q).all().map((r) => r.detail)])
    .filter(([q, d]) => !/FROM inbox LIMIT/.test(q) && d.some((l) => /^SCAN (?!CONSTANT|[a-z] VIRTUAL|v$|\(|t VIRTUAL|m VIRTUAL)/.test(l)));
  assert.deepEqual(whole, []);
});

test("what's sent privately counts, without anyone's name, and once", async () => {
  const w = world(), send = (who, key, posts, now = NOW) => takeIn(w.db, who, key, { posts }, now);
  assert.ok(await send(BOB, "1", [{ uri: uri(0), tags: ["tree", "fox"] }, { uri: "nonsense", tags: ["x"] }]));
  await send(BOB, "1", [{ uri: uri(0), tags: ["tree", "fox"] }]);
  await send(CAT, "1", [{ uri: uri(0), tags: ["dog"] }]);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM inbox").get().n, 2);
  await w.day();
  const first = await w.tags(0);
  assert.ok([["fox", "tree"], ["dog"]].some((t) => t.join() === [...first].join()));
  for (const t of ["inbox", "tagged", "taggers", "packed"]) assert.ok(!JSON.stringify(w.sql.prepare(`SELECT * FROM ${t}`).all()).match(new RegExp(`${BOB}|${CAT}`)), t);
  // Everyone can still say it's wrong, and hand tags stay apart from it.
  await w.said(ANN, 0, { add: ["mine"], down: await w.tags(0) });
  await w.day();
  assert.deepEqual(await w.tags(0), ["mine"]);
  assert.ok(JSON.parse(w.sql.prepare("SELECT said FROM tagged").get().said).i.length);
  for (let i = 2; i < BATCHES; i++) assert.ok(await send(BOB, `${i}`, [{ uri: uri(1), tags: ["fox"] }]));
  assert.equal(await send(BOB, "x", [{ uri: uri(1), tags: ["fox"] }]), false);
  assert.equal(await send(BOB, "x", [{ uri: uri(1), tags: ["fox"] }], NOW + 86400), true);
});

test("a thousand posts cost few rows, whatever's in them and however old they are", async () => {
  const w = world(), ABC = "234567abcdefghijklmnopqrstuvwxyz";
  const key = (at) => { let n = BigInt(at) * 1_000_000n << 10n, s = ""; for (let j = 0; j < 13; j++) { s = ABC[Number(n & 31n)] + s; n >>= 5n; } return s; };
  const made = [];
  for (let b = 0; b < 10; b++) {
    const posts = Array.from({ length: 100 }, (_, i) => { const n = b * 100 + i, at = 1_700_000_000 + n * 80_000; made.push(n); return { uri: `at://${ANN}/app.bsky.feed.post/${key(at)}`, tags: Array.from({ length: 40 }, (_, t) => `t${(n * 7 + t * t * 13) % 3000}`) }; });
    await takeIn(w.db, BOB, `${b}`, { posts }, NOW);
  }
  await w.day();
  assert.equal(w.sql.prepare("SELECT count(*) n FROM tagged").get().n, 1000);
  assert.ok(w.sql.prepare("SELECT count(*) n FROM packed").get().n <= 64 * 13);
  const bytes = w.sql.prepare("SELECT (SELECT sum(length(said) + length(tags) + length(did) * 2 + length(rkey) * 2) FROM tagged) + (SELECT sum(length(posts)) FROM packed) n").get().n;
  assert.ok(bytes / 1000 < 1000, `${bytes / 1000} a post`);
});
