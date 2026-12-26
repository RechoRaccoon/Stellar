import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";
import { ADDING_FOUND, ADDING_HOURLY, ADDING_UP, Budget } from "../src/budget.js";
import { putState } from "../src/store.js";
import { rollUpTags, search, takeIn, wait } from "../src/tags.js";

const did = (c) => "did:plc:" + c.repeat(24);
const ANN = did("a"), BOB = did("b");
const KEYS = ["3maaaaaaaaa2a", "3mbbbbbbbbb2b"], NOW = 1_800_000_000;
const uri = (n, by = ANN) => `at://${by}/app.bsky.feed.post/${KEYS[n]}`;
const SLOT = Math.floor(NOW / (6 * 3600));

function world() {
  const sql = new DatabaseSync(":memory:");
  sql.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  let written = 0;
  const prepare = (q) => {
    const s = sql.prepare(q);
    return {
      bind: (...a) => ({
        reads: /^SELECT/.test(q),
        run: () => { const n = Number(s.run(...a).changes); written += n; return { meta: { rows_written: n, changes: n } }; },
        all: () => ({ results: s.all(...a).map((r) => ({ ...r })) }),
        first: () => s.get(...a) ?? null,
      }),
    };
  };
  const db = {
    prepare,
    batch: async (list) => { sql.exec("BEGIN"); try { const r = list.map((s) => (s.reads ? s.all() : s.run())); sql.exec("COMMIT"); return r; } catch (e) { sql.exec("ROLLBACK"); throw e; } },
  };
  const ready = async () => {
    sql.exec("INSERT OR IGNORE INTO born (did, at) SELECT DISTINCT did, 0 FROM inbox WHERE did <> ''");
    await putState(db, "tags_moved", "2026-12-26");
    await putState(db, "limits_until", NOW - 10);
    await putState(db, "staff_tags", JSON.stringify({ set: "", done: true, cursor: 0 }));
    written = 0;
  };
  return {
    sql, db, ready,
    written: () => written,
    reset: () => { written = 0; },
    said: (who, n, v, by = ANN) => wait(db, [{ did: who, kind: "said", rkey: `${by}_${KEYS[n]}`, v: v && { post: uri(n, by), ...v } }]),
    author: (n, tags) => wait(db, [{ did: ANN, kind: "post", rkey: KEYS[n], v: tags }]),
    ai: (posts) => takeIn(db, BOB, "1", { posts }),
    find: async (...tags) => (await search(db, { groups: tags.map((t) => [t]) })).posts,
    aiFind: async (...tags) => (await search(db, { groups: tags.map((t) => [t]), ai: true })).posts,
    inbox: () => sql.prepare("SELECT kind FROM inbox ORDER BY kind, rkey").all().map((r) => r.kind),
  };
}

test("people's tags, votes and decisions show up on the next ten-minute rollup", async () => {
  const w = world();
  await w.author(0, ["furry"]);
  await w.said(BOB, 0, { add: ["sunset"] });
  await w.ready();
  const first = await rollUpTags(w.db, NOW);
  assert.deepEqual(await w.find("sunset"), [uri(0)]);
  assert.deepEqual(await w.find("furry"), [uri(0)]);
  assert.equal(w.inbox().includes("said") || w.inbox().includes("post"), false);
  // A vote, then a decision: each is in search after the next rollup, not tomorrow.
  await w.said(BOB, 0, { down: ["sunset"] });
  await w.ready();
  await rollUpTags(w.db, NOW + 600, first);
  assert.deepEqual(await w.find("sunset"), []);
  await wait(w.db, [{ did: "", kind: "decided", rkey: `${ANN}/${KEYS[0]} sunset`, v: { ok: 1 } }]);
  await w.ready();
  await rollUpTags(w.db, NOW + 1200, first);
  assert.deepEqual(await w.find("sunset"), [uri(0)]);
});

test("what an AI found waits for the six-hour rollup, and people's tags don't", async () => {
  const w = world();
  await w.ai([{ uri: uri(0), tags: ["fox"] }]);
  await w.ready();
  const first = await rollUpTags(w.db, NOW);
  assert.deepEqual(await w.aiFind("fox"), [uri(0)]);
  assert.equal(first.foundSlot, SLOT);
  // More found, and a person's tag, ten minutes later: only the person's is added up.
  await w.said(BOB, 1, { add: ["tree"] });
  await w.ai([{ uri: uri(1), tags: ["sky"] }]);
  await w.ready();
  const next = await rollUpTags(w.db, NOW + 600, first);
  assert.deepEqual(await w.find("tree"), [uri(1)]);
  assert.deepEqual(await w.aiFind("sky"), []);
  assert.deepEqual(w.inbox(), ["found"]);
  assert.equal(next.foundSlot, SLOT);
  // The next six-hour slot adds the AI's up.
  await w.ready();
  const later = await rollUpTags(w.db, NOW + 6 * 3600, next);
  assert.deepEqual(await w.aiFind("sky"), [uri(1)]);
  assert.equal(w.inbox().includes("found"), false);
  assert.equal(later.foundSlot, SLOT + 1);
});

test("nothing waiting is no writes, and an ended limit still puts those tags back", async () => {
  const w = world();
  await w.ready();
  const empty = await rollUpTags(w.db, NOW);
  assert.deepEqual(empty.human, { done: true, posts: 0 });
  assert.equal(w.written(), 0);
  w.reset();
  await rollUpTags(w.db, NOW + 600, empty);
  assert.equal(w.written(), 0);
  // An action whose time is up: those accounts' tags are read again, once.
  w.sql.prepare("INSERT INTO taggers (did) VALUES (?)").run(BOB);
  w.sql.prepare("INSERT INTO actions (did, by, at, limits, reason, until) VALUES (?, ?, ?, '[\"tagging\"]', 'x', ?)").run(BOB, ANN, NOW - 100, NOW + 50);
  await putState(w.db, "limits_until", NOW);
  w.reset();
  const ended = await rollUpTags(w.db, NOW + 100);
  assert.equal(ended.human.ended, 1);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM todo WHERE did = ?").get(BOB).n, 2);
  w.reset();
  await rollUpTags(w.db, NOW + 700, ended);
  assert.equal(w.written(), 0);
  assert.equal(w.sql.prepare("SELECT count(*) n FROM todo WHERE did = ?").get(BOB).n, 2);
});

test("a new account's tags still wait, and looking them up writes only when the age wasn't known", async () => {
  const w = world();
  await w.said(BOB, 0, { add: ["fox"] });
  await putState(w.db, "tags_moved", "2026-12-26");
  await putState(w.db, "limits_until", NOW);
  w.reset();
  // (No born row: meet asks, and a lookup that can't be told writes nothing.)
  const ask = globalThis.fetch;
  globalThis.fetch = async () => ({ ok: false, status: 503, body: { cancel: async () => {} } });
  try {
    await rollUpTags(w.db, NOW);
  } finally {
    globalThis.fetch = ask;
  }
  assert.deepEqual(w.inbox(), ["said"]);
  w.sql.exec(`INSERT INTO born VALUES ('${BOB}', ${NOW - 8 * 86400})`);
  w.reset();
  await rollUpTags(w.db, NOW + 600);
  assert.deepEqual(await w.find("fox"), [uri(0)]);
});

test("as the day fills, older work pauses first, then AI tags, then people's go hourly", async () => {
  const w = world();
  await w.said(BOB, 0, { add: ["tree"] });
  await w.ai([{ uri: uri(1), tags: ["fox"] }]);
  await w.ready();
  const budget = new Budget({ written: ADDING_FOUND.written });
  const pausedAi = await rollUpTags(w.db, NOW, { budget });
  assert.deepEqual(await w.find("tree"), [uri(0)]);
  assert.deepEqual(pausedAi.found, { waiting: "tomorrow" });
  assert.deepEqual(w.inbox(), ["found"]);
  await w.said(BOB, 1, { add: ["sky"] });
  await w.ready();
  budget.spend({ rows_written: ADDING_HOURLY.written - ADDING_FOUND.written });
  const hourly = await rollUpTags(w.db, NOW + 600, { budget, lastHuman: NOW, foundSlot: pausedAi.foundSlot });
  assert.deepEqual(hourly.human, { waiting: "hourly" });
  assert.deepEqual(w.inbox().sort(), ["found", "said"]);
  const afterHour = await rollUpTags(w.db, NOW + 3600, { budget, lastHuman: NOW, foundSlot: pausedAi.foundSlot });
  assert.deepEqual(await w.find("sky"), [uri(1)]);
  budget.spend({ rows_written: ADDING_UP.written - ADDING_HOURLY.written });
  await w.said(ANN, 0, { add: ["night"] });
  await w.ready();
  const stopped = await rollUpTags(w.db, NOW + 7200, { budget, lastHuman: afterHour.lastHuman, foundSlot: afterHour.foundSlot });
  assert.deepEqual(stopped.human, { waiting: "tomorrow" });
  assert.ok(w.inbox().includes("said"));
});
