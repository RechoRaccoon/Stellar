import assert from "node:assert/strict";
import test from "node:test";
import { ADDING_FOUND, ADDING_HOURLY, ADDING_UP, AI_SENT, ASKED, Budget, LIVE, OLDER, SENT, metered, share } from "../src/budget.js";

const NIGHT = Date.parse("2026-12-24T00:00:00Z");

test("older records stop first, then AI tags, then people's, then new ones, and midnight UTC starts over", () => {
  const b = new Budget(null, NIGHT - 1000);
  const spend = (rows_written, rows_read = 0) => b.spend({ rows_written, rows_read }, NIGHT - 1000);
  const open = (now = NIGHT - 1000) => [OLDER, ADDING_FOUND, ADDING_HOURLY, ADDING_UP, LIVE, ASKED].map((cap) => b.allows(cap, now));
  assert.deepEqual(open(), [true, true, true, true, true, true]);
  spend(OLDER.written);
  assert.deepEqual(open(), [false, true, true, true, true, true]);
  spend(ADDING_FOUND.written - OLDER.written);
  assert.deepEqual(open(), [false, false, true, true, true, true]);
  spend(ADDING_HOURLY.written - ADDING_FOUND.written);
  assert.deepEqual(open(), [false, false, false, true, true, true]);
  spend(ADDING_UP.written - ADDING_HOURLY.written);
  assert.deepEqual(open(), [false, false, false, false, true, true]);
  spend(LIVE.written - ADDING_UP.written);
  assert.deepEqual(open(), [false, false, false, false, false, true]);
  spend(0, ASKED.read);
  assert.deepEqual(open(), [false, false, false, false, false, false]);
  assert.deepEqual(open(NIGHT), [true, true, true, true, true, true]);
});

test("the day's ceilings stay under Cloudflare's free plan, with room for the app", () => {
  assert.ok(ASKED.read <= 4_500_000 && ASKED.read < 5_000_000);
  assert.ok(ASKED.written <= 90_000 && ASKED.written < 100_000);
  assert.ok(ASKED.requests <= 90_000 && ASKED.requests < 100_000);
  assert.ok(ASKED.calls <= 90_000 && ASKED.calls < 100_000);
  assert.ok(LIVE.written < ASKED.written && LIVE.read < ASKED.read);
  assert.ok(ADDING_UP.written < LIVE.written && ADDING_FOUND.written < ADDING_UP.written && OLDER.written < ADDING_FOUND.written);
  assert.ok(ADDING_HOURLY.written > ADDING_FOUND.written && ADDING_HOURLY.written < ADDING_UP.written);
  assert.ok(OLDER.read < ADDING_FOUND.read && ADDING_FOUND.read < ADDING_UP.read && ADDING_UP.read < LIVE.read);
  assert.ok(SENT.sent < ASKED.written && AI_SENT.sent < SENT.sent);
  // (Scaled with the old 20,000 / 6,000 / 4,000 so what people send isn't starved.)
  assert.equal(SENT.sent, 27_000);
  assert.equal(AI_SENT.sent, 18_000);
});

test("every question's cost is counted", async () => {
  const s = { bind: () => s, all: async () => ({ results: [{ a: 1 }], meta: { rows_read: 3, rows_written: 1 } }) };
  const b = new Budget(null), db = metered({ prepare: () => s, batch: (l) => Promise.all(l.map((x) => x.all())) }, (m) => b.spend(m));
  assert.deepEqual(await db.prepare("").bind(1).first(), { a: 1 });
  await db.batch([db.prepare(""), db.prepare("").bind(2)]);
  assert.equal(b.today().read, 9);
  assert.equal(b.today().written, 3);
});

test("messages, running time and requests stop it too", () => {
  for (const [what, cap] of [[{ messages: LIVE.messages }, LIVE], [{ seconds: LIVE.seconds }, LIVE], [{ requests: ASKED.requests }, ASKED], [{ calls: ASKED.calls }, ASKED]]) {
    // (Kept by a version that didn't count these yet.)
    const b = new Budget({ day: new Date().toISOString().slice(0, 10), read: 1, written: 1 });
    assert.ok(b.allows(cap));
    b.use(what);
    assert.ok(!b.allows(cap));
  }
});

test("one in ten tells for all ten, and a costly one always", () => {
  let told = 0, calls = 0;
  for (let i = 0; i < 1000; i++) {
    const part = share({ rows_read: 600 }, i / 1000);
    if (part) { calls++; told += part.rows_read; }
  }
  assert.deepEqual([calls, told], [100, 600_000]);
  assert.deepEqual(share({ rows_read: 9000 }, 0.99), { rows_read: 9000, rows_written: 0, requests: 1 });
});

test("what AIs found runs out before what people send", () => {
  const b = new Budget();
  b.use({ sent: AI_SENT.sent });
  assert.equal(b.allows(AI_SENT), false);
  assert.equal(b.allows(SENT), true);
});
