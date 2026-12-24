import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { p256 } from "@noble/curves/p256";
import { secp256k1 } from "@noble/curves/secp256k1";
import { forget, signingKey } from "../src/auth.js";
import { browse, themeAt } from "../src/themes.js";
import { ALWAYS, METHOD, OPEN, SIGNED, signed } from "../src/mod.js";

const ABC = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
const to58 = (b) => { let n = BigInt("0x" + Buffer.from(b).toString("hex")), s = ""; while (n) { s = ABC[Number(n % 58n)] + s; n /= 58n; } return s; };
const b64 = (x) => Buffer.from(typeof x === "string" ? x : JSON.stringify(x)).toString("base64url");
const ME = "did:web:stellar.example", NOW = 1_800_000_000;
const did = (c) => `did:plc:${c.repeat(24)}`;
const POST = `at://${did("x")}/app.bsky.feed.post/3mabcdefghi2x`;

/** Someone with an account, and the token their server would sign. */
function person(c, curve = secp256k1) {
  const key = curve.utils.randomPrivateKey(), k1 = curve === secp256k1;
  const doc = { id: did(c), verificationMethod: [{ id: `${did(c)}#atproto`, type: "Multikey", controller: did(c), publicKeyMultibase: "z" + to58([...(k1 ? [0xe7, 1] : [0x80, 0x24]), ...curve.getPublicKey(key, true)]) }] };
  const token = (name, over = {}, head = {}) => {
    const said = `${b64({ typ: "JWT", alg: k1 ? "ES256K" : "ES256", ...head })}.${b64({ iss: did(c), aud: ME, lxm: METHOD + name, exp: NOW + 60, ...over })}`;
    return `${said}.${Buffer.from(curve.sign(new TextEncoder().encode(said), key, { prehash: true, lowS: true }).toCompactRawBytes()).toString("base64url")}`;
  };
  return { did: did(c), doc, token };
}

function world() {
  forget();
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  // (As much of D1 as mod.js uses.)
  const statement = (sql, a = []) => ({
    bind: (...b) => statement(sql, b),
    all: async () => ({ results: db.prepare(sql).all(...a).map((r) => ({ ...r })) }),
    first: async () => { const r = db.prepare(sql).get(...a); return r ? { ...r } : null; },
    run: async () => ({ meta: { changes: Number(db.prepare(sql).run(...a).changes) } }),
  });
  const DB = { prepare: statement, batch: async (l) => { for (const s of l) await s.run(); } };
  const people = { owner: person("a"), ann: person("b", p256), bob: person("c"), cat: person("d"), dan: person("e") };
  const env = { DB, SERVICE_DID: ME, OWNER_DID: people.owner.did, now: NOW, born: async () => 0 };
  const docs = Object.fromEntries(Object.values(people).map((p) => [p.did, p.doc]));
  const look = async (d) => docs[d] ?? {};
  const raw = (name, token, body = {}) => signed(name, new Request("https://x/", { method: "POST", headers: token ? { Authorization: `Bearer ${token}` } : {}, body: JSON.stringify(body) }), env, look);
  const as = (who, name, body) => raw(name, people[who].token(name), body);
  const admin = async (...names) => { for (const n of names) { await as("owner", "invite", { did: people[n].did, role: "admin" }); await as(n, "join", { accept: true }); } };
  const list = async () => (await OPEN["GET /mod/actions"](new URLSearchParams(), env)).actions;
  const limits = async (d) => (await OPEN["GET /limits"](new URLSearchParams({ did: d }), env)).actions.flatMap((a) => a.limits);
  return { db, env, people, docs, raw, as, admin, list, limits };
}
const refused = (status) => (e) => e.status === status;
const BAN = { limits: ["app"], reason: "Spam" };

test("only a token that's exactly right says who you are", async () => {
  const w = world(), { owner, dan } = w.people;
  assert.equal((await w.as("owner", "me")).role, "owner");
  const good = owner.token("me");
  const [h, p, s] = good.split(".");
  const bad = {
    none: null,
    words: "x".repeat(40),
    "signed by someone else": dan.token("me", { iss: owner.did }),
    "changed after": `${h}.${b64({ ...JSON.parse(Buffer.from(p, "base64url")), exp: NOW + 61 })}.${s}`,
    unsigned: `${b64({ alg: "none" })}.${p}.`,
    "alg none": owner.token("me", {}, { alg: "none" }),
    "another curve": owner.token("me", {}, { alg: "ES256" }),
    "for another service": owner.token("me", { aud: "did:web:api.bsky.app" }),
    "for another method": owner.token("act"),
    "for any method": owner.token("me", { lxm: undefined }),
    old: owner.token("me", { exp: NOW }),
    "no end": owner.token("me", { exp: undefined }),
    "lasts for ever": owner.token("me", { exp: NOW + 1e6 }),
    "no such account": owner.token("me", { iss: did("z") }),
    "not an account": owner.token("me", { iss: "did:web:localhost" }),
  };
  for (const [name, token] of Object.entries(bad)) await assert.rejects(w.raw("me", token), refused(401), name);
  // The same signature the other way up (high S) isn't one.
  const n = secp256k1.CURVE.n, sig = Buffer.from(s, "base64url"), S = n - BigInt("0x" + sig.subarray(32).toString("hex"));
  await assert.rejects(w.raw("me", `${h}.${p}.${Buffer.concat([sig.subarray(0, 32), Buffer.from(S.toString(16).padStart(64, "0"), "hex")]).toString("base64url")}`), refused(401));
});

test("an account that moved has a new key at once, and its old one is over", async () => {
  const w = world(), old = w.people.dan.token("me"), moved = person("e");
  await w.raw("me", old);
  w.docs[moved.did] = moved.doc;
  await w.raw("me", moved.token("me"));
  await assert.rejects(w.raw("me", old), refused(401));
});

test("a document about someone else has no key", () => {
  const { doc } = person("a");
  assert.throws(() => signingKey(did("b"), doc));
  assert.throws(() => signingKey(did("a"), { ...doc, verificationMethod: [{ ...doc.verificationMethod[0], controller: did("b") }] }));
});

test("nobody but admins can do or see what's theirs", async () => {
  const w = world();
  await w.admin("ann");
  await w.as("ann", "act", { did: w.people.bob.did, ...BAN });
  // Invited isn't in, trusted isn't an admin.
  await w.as("owner", "invite", { did: w.people.cat.did, role: "admin" });
  await w.as("owner", "invite", { did: w.people.dan.did, role: "trusted" });
  await w.as("dan", "join", { accept: true });
  assert.equal((await w.as("dan", "me")).role, "trusted");
  const everyones = ["me", "aiTags", "vote", "voted", "report", "appeal", "join"], linking = ["link", "unlink", "judge", "judged"];
  const theirs = Object.keys(SIGNED).filter((n) => ![...everyones, ...linking].includes(n));
  assert.deepEqual([...theirs, "unlink"].sort(), [...ALWAYS].sort());
  const body = { did: w.people.bob.did, ...BAN, action: 1, why: "x", appeal: 1, accept: true, answer: "x", report: 1, role: "admin" };
  for (const who of ["bob", "cat", "dan"]) for (const name of theirs) await assert.rejects(w.as(who, name, body), refused(403), `${who} ${name}`);
  for (const who of ["bob", "cat"]) for (const name of linking) await assert.rejects(w.as(who, name, { kind: "is", tag: "a", other: "b", id: 1 }), refused(403), `${who} ${name}`);
  await assert.rejects(w.as("ann", "invite", { did: w.people.dan.did, role: "admin" }), refused(403));
  await assert.rejects(w.as("ann", "constructor", {}), refused(404));
  assert.equal((await w.list()).length, 1);
});

test("without an owner, nobody is it", async () => {
  const w = world();
  for (const none of ["", undefined]) {
    w.env.OWNER_DID = none;
    assert.equal((await w.as("owner", "me")).role, undefined);
    await assert.rejects(w.as("owner", "people"), refused(403));
  }
});

test("the public never gets who did it, who reported, or who voted", async () => {
  const w = world();
  await w.admin("ann", "cat");
  await w.as("dan", "report", { did: w.people.bob.did, post: POST, text: "SECRET-REPORT" });
  const [{ id: report }] = (await w.as("ann", "reports")).reports;
  await w.as("ann", "act", { did: w.people.bob.did, ...BAN, post: POST, report });
  assert.equal((await w.as("ann", "reports")).reports.length, 0);
  await w.as("dan", "vote", { action: 1, agree: true });
  await w.as("bob", "appeal", { action: 1, text: "SECRET-APPEAL" });
  await w.as("cat", "decide", { appeal: 1, accept: true, answer: "A mistake" });
  const hidden = [w.people.ann.did, w.people.cat.did, w.people.dan.did, "SECRET", '"by"', "_by"];
  const all = JSON.stringify([await w.list(), await OPEN["GET /limits"](new URLSearchParams({ did: w.people.bob.did }), w.env)]);
  const bobs = JSON.stringify(await w.as("bob", "me"));
  for (const h of hidden) assert.ok(!all.includes(h), h);
  for (const h of hidden.filter((h) => h !== "SECRET")) assert.ok(!bobs.includes(h), h);
  assert.ok(bobs.includes("SECRET-APPEAL") && !bobs.includes("SECRET-REPORT"));
  const [whole] = (await w.as("ann", "history")).actions;
  assert.deepEqual([whole.by, whole.appeal_by, whole.undone_by], [w.people.ann.did, w.people.cat.did, w.people.cat.did]);
});

test("an action can be about many posts, and older apps still get the first", async () => {
  const w = world(), { bob } = w.people;
  await w.admin("ann");
  const many = (n) => Array.from({ length: n }, (_, i) => `at://${bob.did}/app.bsky.feed.post/spam${i}`);
  await w.as("ann", "act", { did: bob.did, ...BAN, posts: [...many(100), many(1)[0]] });
  await w.as("ann", "act", { did: bob.did, ...BAN, post: POST });
  await w.as("ann", "act", { did: bob.did, ...BAN });
  const [none, one, all] = await w.list();
  assert.deepEqual([none.post, none.posts, one.post, one.posts], [undefined, undefined, POST, [POST]]);
  assert.deepEqual([all.post, all.posts], [many(1)[0], many(100)]);
  for (const posts of [many(101), ["https://evil"], "x"]) await assert.rejects(w.as("ann", "act", { did: bob.did, ...BAN, posts }), refused(400));
  // A theme is taken down by itself.
  const theme = `at://${bob.did}/com.rechoraccoon.stellar.theme/a`;
  await assert.rejects(w.as("ann", "act", { did: bob.did, limits: ["theme"], reason: "x", posts: [theme, POST] }), refused(400));
});

test("a reported tag is about whoever added it, and only admins learn who", async () => {
  const w = world(), { bob, dan } = w.people, post = POST, key = post.slice(5).replace("app.bsky.feed.post/", "").split("/");
  await w.admin("ann");
  await w.env.DB.prepare("INSERT INTO taggers (id, did) VALUES (7, ?)").bind(bob.did).run();
  await w.env.DB.prepare("INSERT INTO tagged (id, did, rkey, said, tags) VALUES (1, ?, ?, ?, ?)").bind(...key, JSON.stringify({ p: { 7: { a: ["wolf", "fox"] } }, i: ["sky"] }), '["fox","wolf","~sky"]').run();
  assert.deepEqual(await w.as("dan", "report", { post, tags: ["wolf"], text: "Spam" }), {});
  await w.as("dan", "report", { post, tags: ["fox"], text: "Rude" });
  await w.as("dan", "report", { post, tags: ["fox"], text: "Rude" });
  const { reports } = await w.as("ann", "reports");
  assert.deepEqual(reports.map((r) => [r.did, r.by, r.post, r.text]), [[bob.did, dan.did, post, "wolf: Spam\nfox: Rude"]]);
  await assert.rejects(w.as("dan", "report", { post, tags: ["sky"], text: "x" }), refused(400));
  assert.deepEqual(await w.as("ann", "addedBy", { post, tags: ["wolf"] }), { added: [bob.did] });
  for (const [name, b] of [["addedBy", {}], ["judge", { ok: false }], ["judge", { ok: true }], ["judged", {}]]) await assert.rejects(w.as("dan", name, { post, tags: ["wolf"], ...b }), refused(403));
  // An admin can change anyone's decision, a trusted tagger not an admin's.
  await w.as("owner", "invite", { did: dan.did, role: "trusted" }); await w.as("dan", "join", { accept: true });
  await w.as("dan", "judge", { post, tags: ["wolf"], ok: true });
  await w.as("ann", "judge", { post, tags: ["wolf"], ok: false });
  await assert.rejects(w.as("dan", "judge", { post, tags: ["wolf"], ok: true }), refused(403));
  await w.as("owner", "judge", { post, tags: ["wolf"], ok: null });
  await w.as("dan", "judge", { post, tags: ["wolf"], ok: false });
  await assert.rejects(w.as("dan", "judge", { post, tags: ["wolf"] }), refused(400));
  assert.deepEqual((await w.as("dan", "judged", { post })).decisions.map((d) => [d.tag, d.ok, d.by]),
    [["wolf", false, dan.did], ["wolf", undefined, w.people.owner.did], ["wolf", false, w.people.ann.did], ["wolf", true, dan.did]]);
});

test("somebody else judges an appeal, and what was undone stays listed", async () => {
  const w = world(), { bob } = w.people;
  await w.admin("ann", "cat");
  await w.as("ann", "act", { did: bob.did, limits: ["posting", "commenting"], reason: "Spam" });
  assert.deepEqual(await w.limits(bob.did), ["posting", "commenting"]);
  await assert.rejects(w.as("dan", "appeal", { action: 1, text: "Let them" }), refused(403));
  await w.as("bob", "appeal", { action: 1, text: "Sorry" });
  await assert.rejects(w.as("bob", "appeal", { action: 1, text: "Again" }), refused(400));
  assert.equal((await w.as("ann", "appeals")).appeals[0].yours, true);
  assert.equal((await w.as("cat", "appeals")).appeals[0].yours, undefined);
  await assert.rejects(w.as("ann", "decide", { appeal: 1, accept: true, answer: "ok" }), refused(403));
  await assert.rejects(w.as("ann", "undo", { action: 1, why: "ok" }), refused(403));
  await w.as("cat", "decide", { appeal: 1, accept: false, answer: "No" });
  assert.deepEqual(await w.limits(bob.did), ["posting", "commenting"]);
  assert.deepEqual((await w.list())[0].appeal, { at: NOW, decided: NOW, accepted: false, answer: "No" });
  await w.as("bob", "appeal", { action: 1, text: "Please" });
  await w.as("owner", "undo", { action: 1, why: "Enough" });
  assert.equal((await w.as("cat", "appeals")).appeals.length, 0);
  assert.deepEqual(await w.limits(bob.did), []);
  const [a] = await w.list();
  assert.equal(a.reason, "Spam");
  assert.deepEqual(a.undone, { at: NOW, why: "Enough" });
  assert.equal(a.appeal.accepted, true);
  await assert.rejects(w.as("owner", "undo", { action: 1, why: "Twice" }), refused(400));
});

test("the owner can undo their own; nobody acts on the owner, themselves or (but the owner) an admin", async () => {
  const w = world(), { owner, ann, cat, bob } = w.people;
  await w.admin("ann", "cat");
  await assert.rejects(w.as("ann", "act", { did: owner.did, ...BAN }), refused(403));
  await assert.rejects(w.as("ann", "act", { did: ann.did, ...BAN }), refused(403));
  await assert.rejects(w.as("ann", "act", { did: cat.did, ...BAN }), refused(403));
  await w.as("owner", "act", { did: bob.did, ...BAN });
  await w.as("owner", "undo", { action: 1, why: "Oops" });
  // A banned admin isn't one, can't let themselves back in, and other admins can't either.
  await w.as("owner", "act", { did: cat.did, ...BAN });
  await assert.rejects(w.as("cat", "undo", { action: 2, why: "Me" }), refused(403));
  await assert.rejects(w.as("ann", "undo", { action: 2, why: "Friend" }), refused(403));
  await w.as("owner", "undo", { action: 2, why: "Fine" });
  assert.equal((await w.as("cat", "me")).role, "admin");
  await w.as("owner", "invite", { did: cat.did, role: null });
  await assert.rejects(w.as("cat", "history"), refused(403));
});

test("becoming an admin is always said yes to", async () => {
  const w = world(), { dan } = w.people;
  await w.as("owner", "invite", { did: dan.did, role: "trusted" });
  await w.as("dan", "join", { accept: true });
  await w.as("owner", "invite", { did: dan.did, role: "admin" });
  assert.deepEqual(await w.as("dan", "me"), { role: undefined, links: undefined, tagsFrom: undefined, invite: "admin", actions: [] });
  await w.as("dan", "join", { accept: false });
  assert.equal((await w.as("dan", "me")).invite, undefined);
});

test("votes: one each, changed or taken back, and not by who may not", async () => {
  const w = world(), { bob, dan } = w.people;
  await w.as("owner", "act", { did: bob.did, ...BAN });
  const numbers = async () => { const [a] = await w.list(); return [a.agree, a.disagree]; };
  await w.as("dan", "vote", { action: 1, agree: true });
  await w.as("dan", "vote", { action: 1, agree: true });
  await w.as("cat", "vote", { action: 1, agree: false });
  assert.deepEqual(await numbers(), [1, 1]);
  await w.as("dan", "vote", { action: 1, agree: false });
  assert.deepEqual(await numbers(), [0, 2]);
  assert.deepEqual((await w.as("dan", "voted", { actions: [1] })).votes, [{ action: 1, agree: false }]);
  await w.as("dan", "vote", { action: 1, agree: null });
  assert.deepEqual(await numbers(), [0, 1]);
  await assert.rejects(w.as("bob", "vote", { action: 1, agree: false }), refused(403));
  await w.as("owner", "act", { did: dan.did, limits: ["voting"], reason: "x" });
  await assert.rejects(w.as("dan", "vote", { action: 1, agree: true }), refused(403));
  await assert.rejects(w.as("cat", "vote", { action: 9, agree: true }), refused(404));
});

test("one with an end is over then", async () => {
  const w = world(), { bob } = w.people;
  await w.as("owner", "act", { did: bob.did, ...BAN, until: NOW + 10 });
  assert.deepEqual(await w.limits(bob.did), ["app"]);
  w.env.now = NOW + 10;
  assert.deepEqual(await w.limits(bob.did), []);
});

test("nothing half-filled is written", async () => {
  const w = world(), { bob } = w.people;
  for (const b of [{ limits: ["app"] }, { limits: [], reason: "x" }, { limits: ["everything"], reason: "x" }, { ...BAN, reason: " " }, { ...BAN, post: "https://evil" }, { ...BAN, until: 1 }, { ...BAN, reason: "x".repeat(1001) }])
    await assert.rejects(w.as("owner", "act", { did: bob.did, ...b }), refused(400), JSON.stringify(b).slice(0, 60));
  assert.equal((await w.list()).length, 0);
});

test("no question reads a whole table", async () => {
  const w = world(), plans = [];
  const { prepare } = w.env.DB;
  w.env.DB.prepare = (sql) => { plans.push([sql, w.db.prepare("EXPLAIN QUERY PLAN " + sql).all().map((r) => r.detail)]); return prepare(sql); };
  await w.admin("ann");
  await w.as("dan", "report", { did: w.people.bob.did, text: "x" });
  await w.as("ann", "act", { did: w.people.bob.did, ...BAN, report: 1 });
  await w.as("bob", "appeal", { action: 1, text: "x" });
  for (const n of ["history", "reports", "appeals", "people"]) await w.as("ann", n);
  await w.as("dan", "voted", { actions: [1] });
  await browse(w.env.DB, null, NOW); await themeAt(w.env.DB, `at://${w.people.bob.did}/com.rechoraccoon.stellar.theme/x`);
  await w.list(); await w.limits(w.people.bob.did); await w.as("bob", "me");
  await w.as("owner", "decide", { appeal: 1, accept: true, answer: "x" });
  // (The list of admins is one, and short, and who could be a trusted tagger is
  // only looked for by an admin.)
  const whole = plans.filter(([sql, d]) => d.some((l) => /^SCAN (?!CONSTANT|j |j$|c VIRTUAL)/.test(l) && !/USING (INDEX|COVERING INDEX) (appeals|reports)_waiting/.test(l)) && !/FROM roles r LEFT JOIN taggers t ON t.did = r.did ORDER|^SELECT did FROM taggers t WHERE/.test(sql));
  assert.deepEqual(whole.map(([s, d]) => [s.slice(0, 80), d]), []);
});

test("a removed theme isn't in Browse until that's undone, and the others of its owner are", async () => {
  const w = world(), { bob, cat } = w.people;
  const add = w.db.prepare("INSERT INTO themes VALUES (?, ?, ?, ?, '{}')");
  add.run(bob.did, "one", 1, "One"); add.run(bob.did, "two", 2, "Two"); add.run(cat.did, "three", 2, "Three");
  const names = async (cursor) => (await browse(w.env.DB, cursor, w.env.now)).themes.map((t) => t.name).sort().join();
  const uri = `at://${bob.did}/com.rechoraccoon.stellar.theme/one`;
  assert.equal(await names(), "One,Three,Two");
  assert.equal(await names(`2/${cat.did}/three`), "One,Two", "the same second, further on");
  await assert.rejects(w.as("owner", "act", { did: bob.did, limits: ["theme"], reason: "x" }), refused(400));
  await assert.rejects(w.as("owner", "act", { did: cat.did, limits: ["theme"], reason: "x", post: uri }), refused(400));
  await w.as("dan", "report", { did: bob.did, post: uri, text: "x" });
  const { id } = await w.as("owner", "act", { did: bob.did, limits: ["theme"], reason: "x", post: uri, report: 1 });
  assert.equal(await names(), "Three,Two");
  assert.equal((await themeAt(w.env.DB, uri))[0].name, "One");
  await w.as("owner", "undo", { action: id, why: "x" });
  assert.equal(await names(), "One,Three,Two");
  await w.as("owner", "act", { did: bob.did, limits: ["publishing"], reason: "x", until: NOW + 10 });
  assert.equal(await names(), "Three");
  w.env.now = NOW + 10;
  assert.equal(await names(), "One,Three,Two");
});

test("trusted taggers link tags; admins say who is one, and can take all of it back", async () => {
  const w = world(), { ann, bob, cat, dan } = w.people, sql = (q, ...a) => w.db.prepare(q).run(...a);
  await w.admin("ann");
  const make = (did, good, bad, since) => sql("INSERT INTO taggers (did, good, bad, posts, since) VALUES (?, ?, ?, 120, ?)", did, good, bad, since);
  make(bob.did, 600, 10, NOW - 40 * 86400); make(cat.did, 600, 10, NOW - 5 * 86400); make(dan.did, 600, 90, NOW - 90 * 86400);
  const waiting = async () => (await w.as("ann", "people")).waiting;
  assert.deepEqual(await waiting(), []);
  for (const by of [50, 51, 52]) sql("INSERT INTO agreed (tagger, by, n) VALUES (1, ?, 9)", by);
  assert.deepEqual(await waiting(), [bob.did]);
  for (const id of [2, 3]) for (const by of [50, 51, 52]) sql("INSERT INTO agreed (tagger, by, n) VALUES (?, ?, 9)", id, by);
  assert.deepEqual(await waiting(), [bob.did], "too new, or too often wrong");
  assert.equal((await w.as("ann", "tagger", { did: bob.did })).good, 600);
  // Not yet: not asked again for a month.
  await w.as("ann", "trust", { did: bob.did, yes: false });
  assert.deepEqual(await waiting(), []);
  sql("UPDATE taggers SET later = 0");
  await assert.rejects(w.as("ann", "trust", { did: cat.did, yes: true }), refused(403));
  await assert.rejects(w.as("bob", "link", { kind: "is", tag: "wolfy", other: "wolf" }), refused(403));
  await w.as("ann", "trust", { did: bob.did, yes: true });
  assert.equal((await w.as("bob", "me")).links, true);
  await w.as("bob", "link", { kind: "is", tag: "Wolfy", other: "wolf" });
  await assert.rejects(w.as("bob", "link", { kind: "is", tag: "wolfy", other: "wolf" }), refused(400));
  await assert.rejects(w.as("bob", "link", { kind: "all", tag: "a", other: "wolf" }), refused(400));
  // Tags that go bad stop it, until an admin looks.
  sql("UPDATE taggers SET bad = 200 WHERE did = ?", bob.did);
  assert.equal((await w.as("bob", "me")).links, undefined);
  await assert.rejects(w.as("bob", "link", { kind: "is", tag: "a", other: "wolf" }), refused(403));
  assert.equal((await w.as("ann", "people")).people.find((p) => p.did === bob.did).paused, true);
  await w.as("ann", "trust", { did: bob.did, yes: true });
  assert.equal((await w.as("bob", "me")).links, true);
  await w.as("ann", "trust", { did: bob.did, yes: false, undo: true });
  assert.equal((await w.as("bob", "me")).role, undefined);
  assert.equal(w.db.prepare("SELECT v FROM state WHERE k = 'links'").get().v, '{"is":{},"adds":{},"finds":{}}');
  assert.equal(w.db.prepare("SELECT undone_by FROM links").get().undone_by, ann.did);
  assert.equal(w.db.prepare("SELECT void FROM taggers WHERE did = ?").get(bob.did).void, NOW);
  await assert.rejects(w.as("ann", "trust", { did: w.people.owner.did, yes: false }), refused(403));
});
