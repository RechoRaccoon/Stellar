import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { meet, tagsFrom } from "../src/born.js";
import { dropAccounts } from "../src/store.js";
import { link, unlink } from "../src/links.js";
import { aiInPace, inPace, slowDown, takeUp } from "../src/pace.js";
import { addedBy, approveStaffTags, named, postKey, readAgain, search, slipped, tagPage, tagsFor, tagsForAll, tagsOf, takeIn, judge, judged, update, wait } from "../src/tags.js";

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
    ai: (who, key, posts) => takeIn(db, who, key, { posts }),
    day: async (now = NOW) => { sql.exec("INSERT OR IGNORE INTO born (did, at) SELECT DISTINCT did, 0 FROM inbox WHERE did <> ''"); while (!(await update(db, now)).done); },
    tags: async (n) => (await tagsFor(db, uri(n))).tags,
    names: async (q) => (await named(db, q)).tags,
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
  assert.deepEqual(await w.names("su"), [{ tag: "sunset", posts: 2 }]);
  assert.deepEqual((await w.names("")).map((t) => t.tag)[0], "sunset");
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
  assert.deepEqual(await w.names("do"), []);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 0, bad: 1 });
  await w.said(ANN, 0, null);
  await w.day();
  assert.deepEqual(await w.find("dog"), [uri(0)]);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 1, bad: 0 });
});

test("what only an AI found is apart, until a person says it too", async () => {
  const w = world(), ai = async (...tags) => (await search(w.db, { groups: tags.map((t) => [t]), ai: true })).posts;
  await w.ai(BOB, "1", [{ uri: uri(0), tags: ["fox", "tree"] }, { uri: uri(1), tags: ["fox"] }, { uri: "nonsense", tags: ["x"] }]);
  await w.day();
  assert.deepEqual([await w.find("fox"), await ai("fox"), await ai("fox", "tree")], [[], [uri(1), uri(0)], [uri(0)]]);
  assert.deepEqual(await w.names("fo"), [{ tag: "fox", posts: 0, ai: 2 }]);
  // Voted for, or added too: it's a person's. Voted off: it's gone.
  await w.said(CAT, 0, { down: ["tree"], up: ["fox"], add: ["art"] });
  await w.day();
  assert.deepEqual([await w.find("fox"), await ai("fox"), await ai("tree")], [[uri(0)], [uri(1), uri(0)], []]);
  assert.deepEqual(await w.names("fo"), [{ tag: "fox", posts: 1, ai: 1 }]);
  assert.deepEqual([(await tagPage(w.db, "fox")).posts, (await tagPage(w.db, "fox", true)).posts], [1, 2]);
  // Under a post people's come first, and what only an AI's add is an AI's.
  await w.said(CAT, 1, { add: ["zebra"] }); await w.day();
  await link(w.db, { kind: "adds", tag: "fox", other: "canine", by: OWNER, now: NOW });
  const under = await tagsFor(w.db, uri(1));
  assert.deepEqual([under.tags, under.ai, under.posts.fox], [["zebra", "fox", "canine"], ["fox", "canine"], 1]);
  assert.deepEqual([await w.find("canine"), await ai("canine")], [[uri(0)], [uri(1), uri(0)]]);
  assert.deepEqual((await search(w.db, { by: ANN, groups: [["fox"]] })).posts, [uri(0)]);
  assert.deepEqual((await search(w.db, { by: ANN, groups: [["fox"]], ai: true })).posts, [uri(1), uri(0)]);
  // Taken back, it's only the AI's again.
  await w.said(CAT, 0, null); await w.day();
  assert.deepEqual([await w.find("fox"), await ai("fox"), await w.names("fo")], [[], [uri(1), uri(0)], [{ tag: "fox", posts: 0, ai: 2, adds: ["canine"] }]]);
});

test("a person adding a tag an AI found makes it a person's", async () => {
  const w = world();
  await w.ai(BOB, "1", [{ uri: uri(0), tags: ["male", "vrchat"] }]);
  await w.day();
  let under = await tagsFor(w.db, uri(0));
  assert.deepEqual([under.tags, under.ai], [["male", "vrchat"], ["male", "vrchat"]]);
  // Adding it by hand: the same name is a person's, the other stays the AI's.
  await w.said(CAT, 0, { add: ["male"] });
  await w.day();
  under = await tagsFor(w.db, uri(0));
  assert.ok(under.tags.includes("male"));
  assert.ok(!(under.ai ?? []).includes("male"));
  assert.ok((under.ai ?? []).includes("vrchat"));
  const all = await tagsForAll(w.db, [uri(0)]);
  assert.ok(!(all[0].ai ?? []).includes("male"));
  assert.ok((all[0].ai ?? []).includes("vrchat"));
  assert.deepEqual(await w.find("male"), [uri(0)]);
});

test("a tag voted down stays listed, and one taken off is off until it's put back", async () => {
  const w = world(), key = postKey(uri(0)), under = () => tagsFor(w.db, uri(0));
  await w.said(ANN, 0, { add: ["wolf", "tree"] }); await w.said(BOB, 0, { down: ["wolf"], up: ["tree"] }); await w.said(CAT, 0, { down: ["wolf"] });
  await w.day();
  let u = await under();
  assert.deepEqual([u.tags, u.low, u.votes.wolf, u.votes.tree, u.removed], [["tree"], ["wolf"], [1, 2], [2, 0], undefined]);
  assert.deepEqual(await w.find("wolf"), []);
  // Off at once under the post, and out of search with the next update.
  await judge(w.db, { did: CAT, admin: true }, key, ["tree"], false, NOW);
  u = await under();
  assert.deepEqual([u.tags, u.removed, await w.find("tree")], [[], ["tree"], [uri(0)]]);
  await w.day();
  assert.deepEqual([(await under()).removed, await w.find("tree"), await w.names("tr")], [["tree"], [], []]);
  // However many add it, and also when everyone took theirs back first.
  await w.said(BOB, 0, { add: ["tree"] }); await w.day();
  assert.deepEqual(await w.find("tree"), []);
  for (const who of [ANN, BOB, CAT]) await w.said(who, 0, null);
  await w.day(); await w.said(ANN, 0, { add: ["tree"] }); await w.day();
  assert.deepEqual(await w.find("tree"), []);
  await judge(w.db, { did: BOB, admin: true }, key, ["tree"], null, NOW + 1); await w.day();
  assert.deepEqual([await w.find("tree"), (await under()).removed], [[uri(0)], undefined]);
  assert.deepEqual([await addedBy(w.db, key, ["tree"]), await addedBy(w.db, key, ["wolf"])], [[ANN], []]);
  // Both on one day, and one that nobody counted yet.
  await judge(w.db, { did: ANN, admin: true }, key, ["tree"], false, NOW + 2); await judge(w.db, { did: CAT, admin: true }, key, ["tree"], null, NOW + 3); await w.day();
  assert.deepEqual(await w.find("tree"), [uri(0)]);
  await w.said(ANN, 1, { add: ["fox"] }); await judge(w.db, { did: CAT, admin: true }, postKey(uri(1)), ["fox"], false, NOW); await w.day();
  assert.deepEqual([await w.find("fox"), (await tagsFor(w.db, uri(1))).removed], [[], ["fox"]]);
  // Approved, no vote takes it out, also when nobody says it any more.
  await judge(w.db, { did: CAT, admin: true }, key, ["wolf"], true, NOW);
  assert.deepEqual([(await under()).approved, (await under()).tags.includes("wolf")], [["wolf"], true]);
  await w.day();
  assert.deepEqual(await w.find("wolf"), [uri(0)]);
  assert.equal(await judge(w.db, { did: BOB, admin: false }, key, ["wolf"], false, NOW), "An admin decided on this tag");
  assert.deepEqual((await judged(w.db, key))[0], { tag: "wolf", ok: true, by: CAT, at: NOW });
  // An AI's: off, and the others of its finds stay.
  await w.ai(BOB, "k1", [{ uri: uri(1), tags: ["sky", "sea"] }]); await w.day(); await judge(w.db, { did: CAT, admin: true }, postKey(uri(1)), ["sky"], false, NOW); await w.day();
  assert.deepEqual((await tagsFor(w.db, uri(1))).tags, ["sea"]);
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

test("everyone's word is one point, an AI's is none", () => {
  const who = { 3: { not: new Set(["voting"]) } }, tags = (said) => tagsOf(said, who).map(([t]) => t);
  assert.deepEqual(tagsOf({ o: ["a"], ob: 1, i: ["a", "b"], p: { 1: { a: ["a"] }, 2: { u: ["a", "b"] } } }), [["a", 2], ["b", 1]]);
  assert.deepEqual([tags({ i: ["a"] }), tags({ i: ["a"], p: { 2: { d: ["a"] } } }), tags({ i: ["a"], p: { 3: { d: ["a"] } } })], [["a"], [], ["a"]]);
  assert.deepEqual(tags({ o: ["a"], ob: 1, p: { 2: { d: ["a"] } } }), ["a"]);
  // What was decided is so, whatever everyone says.
  assert.deepEqual(tags({ p: { 1: { a: ["a", "b"] }, 2: { d: ["a"] }, 4: { d: ["a"] } }, k: { a: 1, b: 0, c: 1 } }), ["c", "a"]);
});

test("a new account's tags wait for a week", async () => {
  const w = world(), day = 86400;
  const ask = async (did) => { if (did === CAT) throw new Error("down"); return did === ANN ? 0 : NOW - 5 * day; };
  await w.said(ANN, 0, { add: ["tree"] }); await w.said(BOB, 0, { add: ["fox"] }); await w.said(CAT, 0, { add: ["sky"] });
  const go = async (now) => { while (await meet(w.db, now, 1, ask) && true); await meet(w.db, now, 20, ask); while (!(await update(w.db, now)).done); };
  await go(NOW);
  assert.deepEqual(await w.tags(0), ["tree"]);
  assert.ok(await tagsFrom(w.db, BOB, NOW, ask) === NOW + 2 * day && await tagsFrom(w.db, CAT, NOW, ask) === null && await tagsFrom(w.db, ANN, NOW, ask) === 0);
  await go(NOW + 2 * day);
  assert.deepEqual(await w.tags(0), ["fox", "tree"]);
  assert.equal(w.sql.prepare("SELECT did FROM inbox").all().length, 1);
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
  await w.find("furry", "dog"); await w.names("fu"); await w.tags(0); await tagPage(w.db, "furry");
  assert.deepEqual({ ...w.sql.prepare("SELECT good, bad FROM taggers WHERE did = ?").get(BOB) }, { good: 1, bad: 0 });
  const whole = [...new Set(w.plans)].map((q) => [q.slice(0, 90), w.sql.prepare("EXPLAIN QUERY PLAN " + q).all().map((r) => r.detail)])
    .filter(([q, d]) => !/row_number\(\)/.test(q) && d.some((l) => /^SCAN (?!CONSTANT|[a-z] VIRTUAL|v$|\(|t VIRTUAL|m VIRTUAL)/.test(l)));
  assert.deepEqual(whole, []);
});

test("what's sent privately counts, without anyone's name, and once", async () => {
  const w = world(), send = (who, key, posts) => takeIn(w.db, who, key, { posts });
  await send(BOB, "1", [{ uri: uri(0), tags: ["tree", "fox"] }, { uri: "nonsense", tags: ["x"] }]);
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
});

test("a thousand posts cost few rows, whatever's in them and however old they are", async () => {
  const w = world(), ABC = "234567abcdefghijklmnopqrstuvwxyz";
  const key = (at) => { let n = BigInt(at) * 1_000_000n << 10n, s = ""; for (let j = 0; j < 13; j++) { s = ABC[Number(n & 31n)] + s; n >>= 5n; } return s; };
  const made = [];
  for (let b = 0; b < 10; b++) {
    const posts = Array.from({ length: 100 }, (_, i) => { const n = b * 100 + i, at = 1_700_000_000 + n * 80_000; made.push(n); return { uri: `at://${ANN}/app.bsky.feed.post/${key(at)}`, tags: Array.from({ length: 40 }, (_, t) => `t${(n * 7 + t * t * 13) % 3000}`) }; });
    await takeIn(w.db, BOB, `${b}`, { posts });
  }
  await w.day();
  assert.equal(w.sql.prepare("SELECT count(*) n FROM tagged").get().n, 1000);
  assert.ok(w.sql.prepare("SELECT count(*) n FROM packed").get().n <= 64 * 13);
  const bytes = w.sql.prepare("SELECT (SELECT sum(length(said) + length(tags) + length(did) * 2 + length(rkey) * 2) FROM tagged) + (SELECT sum(length(posts)) FROM packed) n").get().n;
  assert.ok(bytes / 1000 < 1000, `${bytes / 1000} a post`);
});

test("another name is the tag itself, everywhere, and undone it never was", async () => {
  const w = world(), is = (kind, tag, other) => link(w.db, { kind, tag, other, by: OWNER, now: NOW });
  await w.author(0, ["wolfy", "tree"]); await w.author(1, ["wolf"]); await w.author(2, ["werewolf"]);
  await w.day();
  assert.equal(await is("is", "wolfy", "wolf"), undefined);
  assert.equal(await is("adds", "werewolf", "wolf"), undefined);
  assert.equal(await is("adds", "wolf", "canine"), undefined);
  assert.equal(await is("finds", "howling", "wolf"), undefined);
  assert.deepEqual(await w.find("wolf"), [uri(2), uri(1), uri(0)]);
  assert.deepEqual(await w.find("wolfy"), [uri(2), uri(1), uri(0)]);
  assert.deepEqual(await w.find("canine", "tree"), [uri(0)]);
  assert.deepEqual((await search(w.db, { groups: [["wolf"]], not: ["werewolf"] })).posts, [uri(1), uri(0)]);
  assert.deepEqual((await search(w.db, { groups: [["canine"]], by: ANN })).posts.length, 3);
  const { tags, from, words, posts } = await tagsFor(w.db, uri(0));
  assert.deepEqual([tags, { ...from }, { ...words }, posts.wolf], [["tree", "wolf", "canine"], { canine: "wolf" }, { wolf: ["wolfy"] }, 2]);
  assert.deepEqual((await tagsForAll(w.db, [uri(0), "x", uri(2)])).map((p) => [p.uri, p.tags.length]).sort(), [[uri(0), 3], [uri(2), 3]]);
  // Typing any of its words finds it, and says what else comes with it.
  assert.deepEqual(await w.names("wolfy"), [{ tag: "wolf", posts: 2, is: ["wolfy"], adds: ["canine"] }]);
  assert.deepEqual((await w.names("how"))[0], { tag: "wolf", posts: 2, finds: ["howling"], adds: ["canine"] });
  assert.deepEqual((await w.names("wo")).map((t) => t.tag), ["wolf"]);
  assert.deepEqual((await w.names("can"))[0]?.tag, undefined);
  const page = await tagPage(w.db, "wolfy");
  assert.deepEqual([page.tag, page.posts, page.links.map((l) => l.kind)], ["wolf", 3, ["is", "adds", "adds", "finds"]]);
  assert.ok(await is("adds", "canine", "werewolf"), "around in a circle");
  assert.ok(await is("is", "wolf", "wolfy")); assert.ok(await is("is", "wolfy", "fox")); assert.ok(await is("adds", "wolf", "wolf"));
  await unlink(w.db, { id: 1, by: OWNER, now: NOW });
  assert.deepEqual(await w.find("wolf"), [uri(2), uri(1)]);
  assert.equal(await unlink(w.db, { did: OWNER, by: ANN, now: NOW }), 3);
  assert.deepEqual(await w.find("wolf"), [uri(1)]);
  assert.deepEqual((await tagsFor(w.db, uri(0))).tags, ["tree", "wolfy"]);
});

test("a word every object has is only a word", async () => {
  const w = world(), odd = ["constructor", "__proto__", "tostring"];
  await w.author(0, odd); await w.day();
  assert.deepEqual((await w.tags(0)).sort(), [...odd].sort());
  for (const t of odd) { assert.equal(await link(w.db, { kind: "adds", tag: t, other: "x", by: OWNER, now: NOW }), undefined); assert.deepEqual(await w.find(t), [uri(0)]); assert.ok((await w.names(t.slice(0, 3))).length); }
  assert.deepEqual(await w.find("x"), [uri(0)]);
});


test("who agreed with whom is counted, and since when", async () => {
  const w = world(), ofBob = () => w.sql.prepare("SELECT t.did, a.n FROM agreed a JOIN taggers t ON t.id = a.by WHERE a.n > 0 AND a.tagger = (SELECT id FROM taggers WHERE did = ?) ORDER BY t.did").all(BOB).map((r) => [r.did, r.n]);
  await w.said(BOB, 0, { add: ["fox", "tree"] }); await w.said(CAT, 0, { up: ["fox"] }); await w.said(ANN, 0, { add: ["fox", "tree"] });
  await w.day();
  assert.deepEqual(ofBob(), [[ANN, 2], [CAT, 1]]);
  await w.said(CAT, 0, null); await w.said(BOB, 1, { add: ["x"] });
  await w.day(NOW + 50);
  assert.deepEqual(ofBob(), [[ANN, 2]]);
  assert.deepEqual({ ...w.sql.prepare("SELECT good, posts, since FROM taggers WHERE did = ?").get(BOB) }, { good: 3, posts: 2, since: NOW });
});

test("what was done to many posts at once can be taken back, and the rest stays", async () => {
  const w = world(), v = { add: ["fox", "spam"], down: ["tree"], many: ["spam", "tree"], createdAt: new Date((NOW - 100) * 1000).toISOString() };
  await w.author(0, ["tree"]); await w.said(BOB, 0, v);
  await w.day();
  assert.deepEqual((await w.tags(0)).sort(), ["fox", "spam", "tree"]);
  w.sql.prepare("UPDATE taggers SET void = ? WHERE did = ?").run(NOW, BOB);
  await w.said(BOB, 0, v); await w.day();
  assert.deepEqual((await w.tags(0)).sort(), ["fox", "tree"]);
  await w.said(BOB, 0, { ...v, createdAt: new Date((NOW + 9) * 1000).toISOString() }); await w.day();
  assert.ok((await w.tags(0)).includes("spam"));
});

test("faster than by hand is counted later, never lost, and not for who's trusted", async () => {
  const w = world(), ev = (did, n, record = {}) => Array.from({ length: n }, (_, i) => ({ did, coll: "com.rechoraccoon.stellar.tags", rkey: `k${i}`, record }));
  assert.equal(inPace([...ev(BOB, 100), ...ev(BOB, 100)], 600).late.size, 0);
  assert.equal(inPace(ev(BOB, 700), 3600).late.size, 100);
  assert.equal(inPace(ev(BOB, 700, null), 600).late.size, 0);
  w.sql.prepare("INSERT INTO roles (did, role, invited_at, joined_at) VALUES (?, 'trusted', 1, 1)").run(CAT);
  const now = await slowDown(w.db, [...ev(BOB, 150), ...ev(CAT, 150), ...ev(OWNER, 150)], 600, OWNER);
  assert.deepEqual([BOB, CAT, OWNER].map((d) => now.filter((e) => e.did === d).length), [100, 150, 150]);
  assert.deepEqual(w.sql.prepare("SELECT did FROM behind").all().map((r) => r.did), [BOB]);
  await takeUp(w.db);
  assert.deepEqual(w.sql.prepare("SELECT did FROM todo").all().map((r) => r.did), [BOB]);
  // Again while it's going on: once more after it.
  await slowDown(w.db, ev(BOB, 150), 600, OWNER); await takeUp(w.db);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM behind").get().n, 1);
});

test("an AI's finds come no faster than one can look", async () => {
  const w = world(), send = (now) => aiInPace(w.db, BOB, 100, now);
  const sent = [];
  for (let i = 0; i < 8; i++) sent.push(await send(NOW));
  assert.deepEqual(sent, [true, true, true, true, true, true, false, false]);
  assert.ok(!(await send(NOW + 90)) && (await send(NOW + 100)) && !(await send(NOW + 101)));
});

test("everyone's turn comes, however much somebody else says", async () => {
  const w = world();
  await wait(w.db, Array.from({ length: 1500 }, (_, i) => ({ did: ANN, kind: "said", rkey: `${ANN}_x${i}`, v: { post: `at://${ANN}/app.bsky.feed.post/x${i}`, add: ["spam"] } })));
  await w.said(CAT, 0, { add: ["fox"] });
  w.sql.exec(`INSERT INTO born VALUES ('${ANN}', 0), ('${CAT}', 0)`);
  await update(w.db, NOW);
  assert.deepEqual(await w.find("fox"), [uri(0)]);
});

test("a tag the owner, an admin or a trusted tagger adds is approved, and a removal stays", async () => {
  const w = world(), under = (n = 0) => tagsFor(w.db, uri(n), false, OWNER, NOW);
  w.sql.prepare("INSERT INTO roles (did, role, invited_at, joined_at) VALUES (?, 'trusted', 1, 1), (?, 'admin', 1, 1)").run(CAT, BOB);
  await w.said(ANN, 0, { add: ["tree"] });
  await w.said(CAT, 0, { add: ["wolf"] });
  await w.said(BOB, 1, { add: ["fox"] });
  await wait(w.db, [{ did: OWNER, kind: "said", rkey: `${ANN}_${KEYS[2]}`, v: { post: uri(2), add: ["sky"] } }]);
  w.sql.exec("INSERT OR IGNORE INTO born (did, at) SELECT DISTINCT did, 0 FROM inbox WHERE did <> ''");
  while (!(await update(w.db, NOW, 1000, "all", OWNER)).done);
  assert.deepEqual([(await under(0)).approved, (await under(0)).tags.includes("wolf"), (await under(0)).approved?.includes("tree")], [["wolf"], true, false]);
  assert.deepEqual((await under(1)).approved, ["fox"]);
  assert.deepEqual((await under(2)).approved, ["sky"]);
  // Votes can't take an approved tag out of search.
  await w.said(ANN, 0, { down: ["wolf"] }); await w.said(BOB, 0, { down: ["wolf"] });
  w.sql.exec("INSERT OR IGNORE INTO born (did, at) SELECT DISTINCT did, 0 FROM inbox WHERE did <> ''");
  while (!(await update(w.db, NOW, 1000, "all", OWNER)).done);
  assert.deepEqual([await w.find("wolf"), (await under(0)).approved], [[uri(0)], ["wolf"]]);
  // A removal already decided is left alone.
  await judge(w.db, { did: BOB, admin: true }, postKey(uri(1)), ["fox"], false, NOW);
  await approveStaffTags(w.db, NOW, OWNER);
  assert.deepEqual([(await under(1)).removed, (await under(1)).approved], [["fox"], undefined]);
});

test("existing tags those roles already added are approved on the next rollup", async () => {
  const w = world(), under = () => tagsFor(w.db, uri(0), false, OWNER, NOW);
  await w.said(CAT, 0, { add: ["wolf"] });
  await w.said(ANN, 0, { down: ["wolf"] }); await w.said(BOB, 0, { down: ["wolf"] });
  await w.day();
  assert.deepEqual([await w.find("wolf"), (await tagsFor(w.db, uri(0))).approved], [[], undefined]);
  w.sql.prepare("INSERT INTO roles (did, role, invited_at, joined_at) VALUES (?, 'trusted', 1, 1)").run(CAT);
  // (/tagged already treats it as approved; search catches up once the backfill is counted.)
  assert.deepEqual((await under()).approved, ["wolf"]);
  const first = await approveStaffTags(w.db, NOW, OWNER);
  assert.equal(first.posts > 0, true);
  while (!(await update(w.db, NOW, 1000, "all", OWNER)).done);
  assert.deepEqual([await w.find("wolf"), (await under()).approved], [[uri(0)], ["wolf"]]);
  // Again: nothing more to write on that post.
  const said = w.sql.prepare("SELECT said FROM tagged WHERE did = ? AND rkey = ?").get(ANN, KEYS[0]).said;
  await approveStaffTags(w.db, NOW, OWNER);
  assert.equal(w.sql.prepare("SELECT said FROM tagged WHERE did = ? AND rkey = ?").get(ANN, KEYS[0]).said, said);
});

test("a trusted tagger whose tags go bad has slipped", () => {
  const is = (o) => slipped({ role: "trusted", ...o });
  assert.ok(!is({ good: 5, bad: 5 }) && is({ good: 30, bad: 10 }) && !is({ good: 300, bad: 10 }));
  assert.ok(is({ good: 520, bad: 30, good0: 500, bad0: 10 }) && !is({ good: 520, bad: 30, good0: 520, bad0: 30 }) && !slipped({ role: "admin", good: 1, bad: 99 }));
});
