// Jetstream really answers what the reader asks it, in the shape it reads.
// Not one of the tests: it needs the network. `node test/live.js`
import { eventOf } from "../src/records.js";

const url = new URL("wss://jetstream.us-east.bsky.network/xrpc/network.bsky.jetstream.subscribeEvents");
url.searchParams.set("kinds", "commit");
for (const c of ["social.popfeed.feed.review", "com.rechoraccoon.stellar.*"]) url.searchParams.append("collections", c);
const from = (Date.now() - 6 * 3600e3) * 1000;
url.searchParams.set("cursor", String(from));
const socket = new WebSocket(url, "xrpc.v1.json");
let messages = 0, events = [];
socket.onmessage = ({ data }) => { messages++; const e = eventOf(data); if (e?.coll) events.push(e); };
socket.onerror = (e) => console.log("error", e.message);
setTimeout(() => {
  const right = events.every((e) => e.time >= from && e.did && e.rkey && /^(social\.popfeed\.feed\.review|com\.rechoraccoon\.stellar\..+)$/.test(e.coll));
  console.log({ messages, changes: events.length, right, first: events[0] && new Date(events[0].time / 1000).toISOString() });
  process.exit(events.length && right && messages <= events.length + 1 ? 0 : 1);
}, 20_000);
