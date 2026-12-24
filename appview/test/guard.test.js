import assert from "node:assert/strict";
import test from "node:test";
import { ACCOUNT_A_DAY, FAST_A_DAY, READ_A_DAY, Tally, addressOf, holdAccount, holdAddress, read, wrote } from "../src/guard.js";
import { IN_A_DAY, IN_ONE_GO, inTurn } from "../src/pace.js";
import { REVIEW, TAGS } from "../src/records.js";

const from = (ip) => new Request("https://x/", { headers: { "CF-Connecting-IP": ip } });

test("one address goes slower after a lot, but never has to stop", async () => {
  let room = true;
  const env = { SLOW_LIMIT: { limit: async () => ({ success: room }) } };
  for (let i = 0; i < FAST_A_DAY; i++) await holdAddress(from("1.1.1.1"), env);
  room = false;
  await assert.rejects(holdAddress(from("1.1.1.1"), env), { status: 429 });
  await holdAddress(from("1.1.1.2"), env);
  room = true;
  for (let i = 0; i < FAST_A_DAY; i++) await holdAddress(from("1.1.1.1"), env);
});

test("one address can't have everything read for it", async () => {
  read(from("1.1.1.4"), READ_A_DAY + 1);
  await assert.rejects(holdAddress(from("1.1.1.4"), {}), { status: 429 });
  await holdAddress(from("1.1.1.5"), {});
});

test("an address that's too fast is held, a limit that's broken holds nobody", async () => {
  const full = { ADDRESS_LIMIT: { limit: async () => ({ success: false }) } }, broken = { ADDRESS_LIMIT: { limit: async () => { throw new Error(); } } };
  await assert.rejects(holdAddress(from("1.1.1.3"), full), { status: 429 });
  await holdAddress(from("1.1.1.3"), broken);
});

test("a home's long addresses are one", () => {
  assert.equal(addressOf(from("2001:db8:1:2:3:4:5:6")), "2001:db8:1:2");
  assert.equal(addressOf(from("2001:db8:1:2::9")), "2001:db8:1:2");
  assert.equal(addressOf(from("2001:db8::9")), "2001:db8:0:0");
  assert.equal(addressOf(from("1.2.3.4")), "1.2.3.4");
});

test("one account can't send all there is, whoever moderates can go on", async () => {
  await holdAccount("did:a", null, {});
  wrote("did:a", ACCOUNT_A_DAY + 1);
  await assert.rejects(holdAccount("did:a", null, {}), { status: 429 });
  await holdAccount("did:a", "admin", {});
  await holdAccount("did:b", null, {});
});

test("a tally starts over each day", () => {
  const t = new Tally(), night = Date.parse("2026-12-24T00:00:00Z");
  assert.equal(t.add("a", 2, night - 1), 2);
  assert.equal(t.add("a", 2, night - 1), 4);
  assert.equal(t.add("a", 1, night), 1);
});

test("someone with a thousand reviews at once waits, nobody else does", () => {
  const e = (did, i, coll = REVIEW, record = {}) => ({ did, coll, rkey: "r" + i, record });
  const flood = Array.from({ length: 1000 }, (_, i) => e("did:flood", i));
  const had = new Map();
  const once = () => inTurn([...flood, e("did:one", 1), e("did:flood", 1, TAGS), e("did:flood", 2, REVIEW, null)], had);
  const { now, later } = once();
  assert.equal(now.length, IN_ONE_GO + 3);
  assert.deepEqual(later, [{ did: "did:flood", coll: REVIEW }]);
  for (let i = 0; i < 9; i++) once();
  assert.equal(had.get("did:flood"), IN_A_DAY);
  assert.equal(had.get("did:one"), 10);
});
