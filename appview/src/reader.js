// Reads what's new: Jetstream (Bluesky's own feed of every change) from where
// it was left ten minutes ago, and then some of what was there before us.
import { meet } from "./born.js";
import { DurableObject } from "cloudflare:workers";
import { ADDING_UP, AI_SENT, ASKED, Budget, LIVE, OLDER, SENT, metered } from "./budget.js";
import { BLOG, POST, PROFILE, REVIEW, STELLAR, TAGS, THEME, blogRow, eventOf, iconRow, postRow, reviewRow, themeRow } from "./records.js";
import { inTurn, slowDown, takeUp } from "./pace.js";
import { dropAccounts, dropBlogs, dropIcons, dropPosts, dropReviews, dropThemes, getState, nextAccounts, putState, saveBlogs, saveIcons, savePosts, saveReviews, saveThemes, saveUsers } from "./store.js";
import { readAgain, update, wait } from "./tags.js";

// (Its older address, /subscribe, also sends every account that changes on all
// of Bluesky, and each of those counts as a request to this object. The free
// plan stops the whole account's at 100,000 a day.)
const JETSTREAM = "https://jetstream.us-east.bsky.network/xrpc/network.bsky.jetstream.subscribeEvents";
const RELAY = "https://relay1.us-west.bsky.network";
/** How long one reading may take. */
const LISTEN_MS = 25_000;
/** …and how many messages it may take. (The rest is read the next time.) */
const MESSAGES = 2_000;
/** …and how long nothing may come before that's all there is. */
const QUIET_MS = 8_000;
/** Further back than this, being quiet says nothing: Jetstream looks through
 *  all of Bluesky's changes for ours, and sends nothing meanwhile. */
const BEHIND_MS = 20 * 60_000;
/** How long one reading may take then. */
const CATCH_UP_MS = 90_000;
/** …and how long nothing may come before there's no more. */
const STILL_MS = 60_000;
/** What it surely looks through in that time (it's nearly five hours). */
const SURE_MS = 3 * 3600_000;
/** When nothing new came, the next reading starts this long before now. */
const AGAIN_MS = 5 * 60_000;
/** Accounts whose older records are read in one go (each is a request or
 *  more; the free plan stops at 50, and what one go writes can go over the
 *  day's budget). */
const AT_ONCE = 4;
/** New records are written this many at a time, with a look at the budget
 *  between them. */
const CHUNK = 200;
/** Accounts that are looked up each time, to see if they're still there: all
 *  of them in about a day. */
const LOOKED_UP = 8;
/** Whose accounts are listed at the start, and what of theirs is read. */
const LISTED = [REVIEW, ...["profile", "home", "folder", "blog", "post", "tags", "theme"].map((c) => STELLAR + c)];

export class Reader extends DurableObject {
  /** Users that are already written down. */
  known = new Set();
  running = null;

  constructor(ctx, env) {
    super(ctx, env);
    this.db = metered(env.DB, (meta) => this.budget.spend(meta));
    ctx.blockConcurrencyWhile(async () => { this.budget = new Budget(await ctx.storage.get("today")); });
  }

  /** The app asked something that cost this much. What there's left today:
   *  to ask, and to send. */
  async asked({ requests = 1, ...cost }) {
    this.budget.spend(cost);
    this.budget.use({ requests, calls: 1, sent: cost.rows_written ?? 0 });
    await this.keepBudget();
    return { ask: this.budget.allows(ASKED), send: this.budget.allows(SENT), ai: this.budget.allows(AI_SENT) };
  }

  keepBudget() {
    return this.ctx.storage.put("today", this.budget.today());
  }

  tick() {
    return (this.running ??= this.read().finally(() => (this.running = null)));
  }

  async read() {
    const db = this.db;
    // (What waits is read tomorrow, from where this was left.)
    const began = Date.now();
    this.budget.use({ calls: 1 });
    if (!this.budget.allows(LIVE)) return this.keepBudget();
    try {
      const report = { live: await this.follow(db).catch((e) => ({ error: String(e) })) };
      report.gone = await this.lookUp(db).catch((e) => ({ error: String(e) }));
      report.tags = await this.addUpTags(db).catch((e) => ({ error: String(e) }));
      report.older = await this.catchUp(db).catch((e) => ({ error: String(e) }));
      await this.countAll(db).catch(() => {});
      // (Shown by /stats, to see how it's doing.)
      this.budget.use({ seconds: Math.ceil((Date.now() - began) / 1000) });
      await putState(db, "report", JSON.stringify({ at: new Date().toISOString(), ...report, used: this.budget.today() })).catch(() => {});
      return report;
    } finally {
      await this.keepBudget();
    }
  }

  // ── What's new ──

  async follow(db) {
    const from = await getState(db, "cursor");
    const url = new URL(JETSTREAM);
    url.searchParams.set("kinds", "commit");
    for (const c of [REVIEW, STELLAR + "*"]) url.searchParams.append("collections", c);
    // (A little again of what was read: nothing is written twice for it.)
    if (from) url.searchParams.set("cursor", String(Number(from) - 2_000_000));
    const began = Date.now(), back = from ? began - Number(from) / 1000 : 0;
    const { events, messages, missed, silent } = await listen(url, back > BEHIND_MS);
    this.budget.use({ messages });
    let writes = 0;
    let until = events.at(-1)?.time;
    const turn = await this.turns(db, events);
    const left = await slowDown(db, turn, from && until ? (until - Number(from)) / 1e6 : 0, this.env.OWNER_DID);
    while (left.length) {
      const some = left.splice(0, CHUNK);
      writes += await this.keep(db, some);
      if (left.length && !this.budget.allows(LIVE)) {
        until = some.at(-1).time;
        break;
      }
    }
    // (Nothing more came all that time, so nobody said anything until now. If
    // it stayed at the last record, a quiet hour would look like being behind.)
    if (from && silent && !left.length && began - Number(until ?? from) / 1000 < SURE_MS) until = Math.max(until ?? 0, (began - AGAIN_MS) * 1000);
    // (Last: whatever failed is read again.)
    if (until) await putState(db, "cursor", until);
    // (Away longer than Jetstream looks back, a day and a half: whoever has
    // reviews is read once more, bit by bit, for what was said meanwhile.)
    if (missed === "OutdatedCursor") await putState(db, "covers", "");
    return { changes: events.length, writes, waiting: left.length || undefined, missed };
  }

  /** [events] without what's too much of one account's for a day: that's read
   *  later, from their own records, with the older ones. */
  async turns(db, events) {
    const { day } = this.budget.today(), kept = await this.ctx.storage.get("busy");
    const had = new Map(kept?.day === day ? kept.had : []);
    const { now, later } = inTurn(events, had);
    // (Who said little isn't worth remembering.)
    await this.ctx.storage.put("busy", { day, had: [...had].filter(([, n]) => n >= 20).slice(0, 1000) });
    if (later.length)
      await db.prepare(`INSERT INTO todo (did, coll) SELECT j.value->>'did', j.value->>'coll' FROM json_each(?1) j WHERE true
        ON CONFLICT (did, coll) DO UPDATE SET cursor = '', tries = 0`).bind(JSON.stringify(later)).run();
    return now;
  }

  /** Whose account was deleted: everything of theirs goes too. */
  async lookUp(db) {
    const dids = await nextAccounts(db, (await getState(db, "looked_up")) ?? "", LOOKED_UP);
    const deleted = await Promise.all(dids.map((did) =>
      get(`${RELAY}/xrpc/com.atproto.sync.getRepoStatus?did=${encodeURIComponent(did)}`).then((r) => r.active === false && r.status === "deleted", () => false)));
    const gone = dids.filter((_, i) => deleted[i]);
    const writes = await dropAccounts(db, gone);
    for (const did of gone) this.known.delete(did);
    await putState(db, "looked_up", dids.length === LOOKED_UP ? dids.at(-1) : "");
    return { accounts: dids.length, deleted: gone.length, writes };
  }

  /** [events]: { did, coll, rkey, record (null: deleted) }, oldest first. */
  async keep(db, events) {
    const last = new Map(events.map((e) => [`${e.did}/${e.coll}/${e.rkey}`, e]));
    const reviews = [], posts = [], icons = [], noReview = [], noPost = [], noIcon = [], themes = [], noTheme = [], blogs = [], noBlog = [], said = [], users = new Set();
    for (const { did, coll, rkey, record } of last.values()) {
      if (coll === REVIEW) {
        const row = record && reviewRow(did, rkey, record);
        row ? reviews.push(row) : noReview.push({ did, rkey });
        continue;
      }
      if (record && !this.known.has(did)) users.add(did);
      if (coll === POST) {
        const row = record && postRow(did, rkey, record);
        row ? posts.push(row) : noPost.push({ did, rkey });
        said.push({ did, kind: "post", rkey, v: row?.tags?.length ? row.tags : null });
      } else if (coll === TAGS) {
        said.push({ did, kind: "said", rkey, v: record });
      } else if (coll === THEME) {
        const row = record && themeRow(did, rkey, record);
        row ? themes.push(row) : noTheme.push({ did, rkey });
      } else if (coll === BLOG) {
        const row = record && blogRow(did, rkey, record);
        row ? blogs.push(row) : noBlog.push({ did, rkey });
      } else if (coll === PROFILE && rkey === "self") {
        const row = record && iconRow(did, record);
        row ? icons.push(row) : noIcon.push(did);
      }
    }
    const writes = (await saveReviews(db, reviews)) + (await savePosts(db, posts)) + (await saveIcons(db, icons)) + (await dropIcons(db, noIcon)) + (await dropReviews(db, noReview)) + (await dropPosts(db, noPost)) + (await saveThemes(db, themes)) + (await dropThemes(db, noTheme)) + (await saveBlogs(db, blogs)) + (await dropBlogs(db, noBlog)) + (await wait(db, said)) + (await saveUsers(db, [...users], Date.now()));
    for (const did of users) this.known.add(did);
    return writes;
  }

  // ── Tags ──

  /** Once a day, a part of it at a time. */
  async addUpTags(db) {
    const { day } = this.budget.today();
    if ((await getState(db, "tags_day")) === day) return { done: day };
    if (!this.budget.allows(ADDING_UP)) return { waiting: "tomorrow" };
    const now = Math.floor(Date.now() / 1000);
    // The table authors' own tags were in before they were added up with the rest.
    if (!(await getState(db, "tags_moved"))) {
      if (await db.prepare("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'tags'").bind().first()) {
        await db.batch([
          db.prepare("INSERT OR IGNORE INTO inbox (did, kind, rkey, v) SELECT did, 'post', rkey, json_group_array(tag) FROM tags GROUP BY did, rkey"),
          db.prepare("DROP TABLE tags"),
        ]);
      }
      await putState(db, "tags_moved", day);
    }
    // Whose time was up since the last one.
    const last = Number((await getState(db, "limits_until")) ?? now);
    const { results } = await db.prepare("SELECT DISTINCT did FROM actions WHERE until > ?1 AND until <= ?2").bind(last, now).all();
    if (results.length) await readAgain(db, results.map((r) => r.did));
    if (last < now - 3600 || !(await getState(db, "limits_until"))) await putState(db, "limits_until", now);
    // (A few at a time: the others are next.)
    const met = await meet(db, now);
    if (met) return { met };
    const did = await update(db, now);
    if (did.done) await putState(db, "tags_day", day);
    return did;
  }

  // ── What was there before ──

  async catchUp(db) {
    if (!(await getState(db, "listed"))) return this.listAll(db);
    const today = new Date().toISOString().slice(0, 10);
    if (!this.budget.allows(OLDER)) return { waiting: "tomorrow" };
    // Read before covers were kept: once more. (What hasn't changed writes
    // nothing.)
    if (!(await getState(db, "covers"))) {
      await db.prepare("INSERT OR IGNORE INTO todo (did, coll) SELECT DISTINCT did, ? FROM reviews").bind(REVIEW).run();
      await putState(db, "covers", today);
    }
    // Listed before their icons were kept.
    if (!(await getState(db, "icons"))) {
      await db.prepare("INSERT OR IGNORE INTO todo (did, coll) SELECT did, ? FROM users").bind(PROFILE).run();
      await putState(db, "icons", today);
    }
    await takeUp(db);
    const todo = (await db.prepare("SELECT did, coll, cursor, tries FROM todo ORDER BY tries, coll = ?1 DESC, coll = ?2 DESC LIMIT ?3").bind(TAGS, PROFILE, AT_ONCE).all()).results;
    if (!todo.length) return { done: true };
    const pages = await Promise.all(todo.map((t) => page(t).catch((e) => ({ t, error: String(e) }))));
    let writes = await this.keep(db, pages.flatMap((p) => p.events ?? []));
    const more = pages.filter((p) => p.next).map((p) => ({ ...p.t, cursor: p.next, tries: 0 }));
    // (An account that can't be read is tried five times.)
    const again = pages.filter((p) => p.error && p.t.tries < 4).map((p) => ({ ...p.t, tries: p.t.tries + 1 }));
    const kept = new Set([...more, ...again].map((t) => t.did + t.coll));
    const done = pages.map((p) => p.t).filter((t) => !kept.has(t.did + t.coll));
    const one = "SELECT j.value->>'did', j.value->>'coll'";
    await db.batch([
      db.prepare(`DELETE FROM todo WHERE (did, coll) IN (${one} FROM json_each(?1) j)`).bind(JSON.stringify(done)),
      db.prepare(`INSERT OR REPLACE INTO todo (did, coll, cursor, tries) ${one}, j.value->>'cursor', j.value->>'tries' FROM json_each(?1) j`).bind(JSON.stringify([...more, ...again])),
    ]);
    writes += todo.length;
    return { accounts: todo.length, failed: pages.filter((p) => p.error).map((p) => `${p.t.did}: ${p.error}`), writes };
  }

  /** Everyone who has any of what we read, by the relay. */
  async listAll(db) {
    let accounts = 0;
    for (const coll of LISTED) {
      let cursor = "";
      do {
        const list = await get(`${RELAY}/xrpc/com.atproto.sync.listReposByCollection?collection=${coll}&limit=2000${cursor && `&cursor=${encodeURIComponent(cursor)}`}`);
        const dids = list.repos.map((r) => r.did);
        accounts += dids.length;
        cursor = dids.length ? (list.cursor ?? "") : "";
        if (coll !== REVIEW) await saveUsers(db, dids, Date.now());
        if ([REVIEW, POST, TAGS, THEME, BLOG].includes(coll)) await db.prepare("INSERT OR IGNORE INTO todo (did, coll) SELECT value, ?2 FROM json_each(?1)").bind(JSON.stringify(dids), coll).run();
      } while (cursor);
    }
    await putState(db, "listed", new Date().toISOString());
    return { listed: accounts };
  }

  /** How much there is of everything. Counting reads all of it, so once a day. */
  async countAll(db) {
    const { day } = this.budget.today();
    if (JSON.parse((await getState(db, "counts")) ?? "{}").counted === day) return;
    const n = await db.prepare("SELECT (SELECT count(*) FROM titles) titles, (SELECT count(*) FROM reviews) reviews, (SELECT count(*) FROM users) users, (SELECT count(*) FROM posts) posts, (SELECT count(*) FROM todo) left_to_read").first();
    await putState(db, "counts", JSON.stringify({ ...n, counted: day }));
  }
}

async function get(url) {
  const r = await fetch(url, { headers: { "User-Agent": "stellar-appview" }, signal: AbortSignal.timeout(10_000) });
  if (!r.ok) {
    await r.body?.cancel();
    throw new Error(`${r.status} from ${new URL(url).host}`);
  }
  return r.json();
}

/** Where [did]'s records are. */
async function home(did) {
  const doc = await get(did.startsWith("did:web:") ? `https://${did.slice(8)}/.well-known/did.json` : `https://plc.directory/${did}`);
  const at = doc.service?.find((s) => s.id?.endsWith("#atproto_pds"))?.serviceEndpoint;
  if (!at?.startsWith("https://")) throw new Error("no server");
  return at.replace(/\/$/, "");
}

/** One page of [t]'s records, oldest first. */
async function page(t) {
  const q = new URLSearchParams({ repo: t.did, collection: t.coll, limit: "100" });
  if (t.cursor) q.set("cursor", t.cursor);
  const got = await get(`${await home(t.did)}/xrpc/com.atproto.repo.listRecords?${q}`);
  const events = got.records.map((r) => ({ did: t.did, coll: t.coll, rkey: r.uri.split("/").pop(), record: r.value })).reverse();
  return { t, events, next: got.records.length ? got.cursor : null };
}

/** Everything Jetstream has from its cursor until now. [behind]: that's a lot.
 *  silent: there was no more. */
async function listen(url, behind) {
  const most = behind ? CATCH_UP_MS : LISTEN_MS, silence = behind ? STILL_MS : QUIET_MS;
  const answer = await fetch(url, { headers: { Upgrade: "websocket", "Sec-WebSocket-Protocol": "xrpc.v1.json" } });
  const socket = answer.webSocket;
  if (!socket) throw new Error(`Jetstream answered ${answer.status}`);
  const events = [];
  let missed, messages = 0, silent = false;
  await new Promise((done) => {
    // (Nothing says that there's no more: it goes quiet.)
    const nothing = () => { silent = true; stop(); };
    let quiet = setTimeout(nothing, silence);
    const end = setTimeout(() => stop(), most);
    const stop = () => { clearTimeout(end); clearTimeout(quiet); done(); };
    socket.addEventListener("close", stop);
    socket.addEventListener("error", stop);
    socket.addEventListener("message", ({ data }) => {
      messages++;
      clearTimeout(quiet);
      quiet = setTimeout(nothing, silence);
      const event = typeof data === "string" ? eventOf(data) : null;
      if (event?.missed) missed = event.missed;
      if (!event?.coll) return;
      events.push(event);
      if (messages >= MESSAGES || event.time > Date.now() * 1000 - 2_000_000) stop();
    });
    socket.accept();
  });
  try { socket.close(1000); } catch {}
  return { events, messages, missed, silent };
}
