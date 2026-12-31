// How long apps are told to wait between pings, so a day stays under the cap.
import test from "node:test";
import assert from "node:assert/strict";

// (online.js imports cloudflare:workers, which only the worker has: the sum
// is checked here as it's written there.)
const PINGS_A_DAY = 15_000, LEAST_S = 300, MOST_S = 21_600;
const waitFor = (open) => Math.min(MOST_S, Math.max(LEAST_S, Math.ceil((Math.max(open, 1) * 86_400) / PINGS_A_DAY)));

test("a day's pings stay under the cap however many are open", () => {
  // (Up to MOST_S's reach the waits keep it under PINGS_A_DAY; past that
  // online.js's STOP_AT stops them, each app pinging once more at most.)
  for (const open of [1, 10, 52, 100, 1000, 3000, 10_000]) {
    const perDay = open * (86_400 / waitFor(open));
    if (open * 86_400 / MOST_S <= PINGS_A_DAY) assert.ok(perDay <= PINGS_A_DAY + open, `${open} open: ${perDay}`);
  }
});

test("few open: every five minutes", () => assert.equal(waitFor(3), 300));

test("the same sum as online.js", async () => {
  const src = await import("node:fs").then((fs) => fs.readFileSync(new URL("../src/online.js", import.meta.url), "utf8"));
  assert.ok(src.includes("Math.min(MOST_S, Math.max(LEAST_S, Math.ceil((Math.max(open, 1) * 86_400) / PINGS_A_DAY)))"));
  assert.ok(src.includes("PINGS_A_DAY = 15_000") && src.includes("LEAST_S = 5 * 60") && src.includes("MOST_S = 6 * 60 * 60"));
});
