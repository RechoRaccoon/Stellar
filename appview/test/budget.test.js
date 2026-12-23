import assert from "node:assert/strict";
import test from "node:test";
import { ASKED, Budget, LIVE, OLDER, metered } from "../src/budget.js";

const NIGHT = Date.parse("2026-12-24T00:00:00Z");

test("older records stop first, then new ones, and midnight UTC starts over", () => {
  const b = new Budget(null, NIGHT - 1000);
  const spend = (rows_written, rows_read = 0) => b.spend({ rows_written, rows_read }, NIGHT - 1000);
  const open = (now = NIGHT - 1000) => [OLDER, LIVE, ASKED].map((cap) => b.allows(cap, now));
  assert.deepEqual(open(), [true, true, true]);
  spend(OLDER.written);
  assert.deepEqual(open(), [false, true, true]);
  spend(LIVE.written - OLDER.written);
  assert.deepEqual(open(), [false, false, true]);
  spend(0, ASKED.read);
  assert.deepEqual(open(), [false, false, false]);
  assert.deepEqual(open(NIGHT), [true, true, true]);
});

test("every question's cost is counted", async () => {
  const s = { bind: () => s, all: async () => ({ results: [{ a: 1 }], meta: { rows_read: 3, rows_written: 1 } }) };
  const b = new Budget(null), db = metered({ prepare: () => s, batch: (l) => Promise.all(l.map((x) => x.all())) }, (m) => b.spend(m));
  assert.deepEqual(await db.prepare("").bind(1).first(), { a: 1 });
  await db.batch([db.prepare(""), db.prepare("").bind(2)]);
  assert.equal(b.today().read, 9);
  assert.equal(b.today().written, 3);
});
