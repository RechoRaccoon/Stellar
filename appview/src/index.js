// Stellar's AppView: what the app asks for that Bluesky itself can't answer.
//
//   GET  /titles?q=words[&kind=movie]      titles that have reviews
//   GET  /reviews?title=id | ?kind=&ids={} everyone's reviews of one title
//   GET  /reviews/new[?cursor=]            everyone's newest reviews
//   POST /reviews/by {"dids": […]}         the newest reviews by these people
//   GET  /tags?q=start                     tags in use, most used first, by any of their names
//   GET  /tag?tag=                         one tag, and what it's linked to
//   GET  /posts?tag=a[&tag=b|c][&not=d][&by=did][&cursor=]
//                                          posts with a, and b or c, without d
//   GET  /tagged?uri=at://…                what a post is tagged with
//   POST /tagged {"uris": […]}             the same for up to 100
//   (With ai=1, posts that only an AI found a tag in count too, for /tag, /posts
//   and how many posts /tagged says a tag has.)
//   GET  /icons                            whose profile icon is square or moves
//   POST /colors {"dids": […]}             the profile colors up to 100 people picked
//   GET  /themes[?cursor=]                 themes people published, newest first
//   GET  /themes?uri=at://…                one of them, removed or not
//   GET  /stats
//   The Stellar feed (a Bluesky feed generator): every post made in Stellar,
//   newest first.
//   GET  /.well-known/did.json             who this service is, for Bluesky
//   GET  /xrpc/app.bsky.feed.describeFeedGenerator
//   GET  /xrpc/app.bsky.feed.getFeedSkeleton?feed=&limit=&cursor=
//   POST /online {"id": "…"}               this app is open: how many people have
//                                          used Stellar, and how many have it open
//   …and moderation: see mod.js
export { Reader } from "./reader.js";
export { Online } from "./online.js";
import { UNTOLD, metered, share } from "./budget.js";
import { Refused, isDid } from "./auth.js";
import { ALWAYS, OPEN, signed } from "./mod.js";
import { anyTag, reviewRow } from "./records.js";
import { named, search, tagPage, tagsFor, tagsForAll } from "./tags.js";
import { holdAddress, read, wrote } from "./guard.js";
import { getState, putState } from "./store.js";
import { browse, themeAt } from "./themes.js";

const HEADERS = { "Content-Type": "application/json", "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "Authorization, Content-Type, *" };
const answer = (body, seconds = 60) => new Response(JSON.stringify(body), { headers: { ...HEADERS, "Cache-Control": `public, max-age=${seconds}` } });
/** What's only for whoever asked: kept nowhere on the way. */
const answerOne = (body) => new Response(JSON.stringify(body), { headers: { ...HEADERS, "Cache-Control": "no-store" } });
const failed = (error, status) => new Response(JSON.stringify({ error }), { status, headers: { ...HEADERS, "Cache-Control": "no-store" } });
class Bad extends Error {}
/** The Stellar feed's record, on the owner's account (see the Dev Tools' Publish
 *  Stellar Feed). */
const feedUri = (owner) => `at://${owner}/app.bsky.feed.generator/stellar`;

const TITLE = "t.id, t.kind, t.title, t.year, t.ids, t.reviews, CASE WHEN t.rated THEN round(1.0 * t.stars / t.rated, 1) END AS rating, (SELECT c.did || '/' || c.cid FROM covers c WHERE c.title = t.id) AS cover";
const OF = "t.id, t.kind, t.title, t.year, t.ids, t.reviews, (SELECT c.did || '/' || c.cid FROM covers c WHERE c.title = t.id) AS cover";
const title = (r) => ({ ...r, ids: JSON.parse(r.ids) });
const review = ({ did, rkey, ...r }) => ({ uri: `at://${did}/social.popfeed.feed.review/${rkey}`, did, ...r, spoiler: !!r.spoiler });
const withTitle = ({ did, rkey, rating, spoiler, text, at, ...of }) => ({ ...review({ did, rkey, rating, spoiler, text, at }), title: title(of) });

export default {
  async scheduled(_, env, ctx) {
    // (Said where /stats looks, when it can't even be asked to.)
    ctx.waitUntil(reader(env).tick().catch((e) => putState(env.DB, "report", JSON.stringify({ at: new Date().toISOString(), error: String(e) }))));
  },

  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { headers: HEADERS });
    try {
      const path = `${request.method} ${url.pathname}`;
      const mine = request.method === "POST" && url.pathname.startsWith("/mod/") ? url.pathname.slice(5) : null;
      const route = ROUTES[path], open = OPEN[path];
      if (!route && !open && !mine) return failed("Not found", 404);
      await holdAddress(request, env);
      // (Whoever has to act on something can, even then.)
      if ((usedUp === today() || (mine && sentUp === today()) || (mine === "aiTags" && aiUp === today())) && !ALWAYS.has(mine)) return failed("Back tomorrow", 503);
      let who = null;
      const cost = { rows_read: 0, rows_written: 0 };
      const DB = metered(env.DB, (meta) => {
        cost.rows_read += meta?.rows_read ?? 0;
        cost.rows_written += meta?.rows_written ?? 0;
      });
      const now = Math.floor(Date.now() / 1000);
      try {
        if (mine) return answerOne(await signed(mine, request, { ...env, DB, now, who: (did) => (who = did) }));
        if (open) return answer(await open(url.searchParams, { ...env, DB, now }), 60);
        return await route(url.searchParams, { ...env, DB }, request);
      } finally {
        // (Told after the answer, so nobody waits for it.)
        if (who) wrote(who, cost.rows_written);
        read(request, cost.rows_read);
        tell(env, ctx, cost);
      }
    } catch (e) {
      if (e instanceof Refused) return failed(e.message, e.status);
      if (e instanceof Bad) return failed(e.message, 400);
      console.error(e);
      return failed("Something went wrong", 500);
    }
  },
};

/** The day whose budget for the app's questions is gone (see budget.js). */
let usedUp = null;
/** …and the one for what people send. */
let sentUp = null;
/** …and of that, the part for what AIs found. */
let aiUp = null;
/** What this worker read while the reader couldn't be told (a row written counts
 *  as 50: a day has that many fewer of them). */
let untold = 0;

function tell(env, ctx, cost) {
  const part = share(cost);
  if (!part) return;
  const day = today();
  ctx.waitUntil(reader(env).asked(part).then((left) => {
    untold = 0;
    if (!left.ask) usedUp = day;
    if (!left.send) sentUp = day;
    if (!left.ai) aiUp = day;
  }, () => {
    untold += part.rows_read + 50 * part.rows_written;
    if (untold > UNTOLD) usedUp = day;
  }));
}

const today = () => new Date().toISOString().slice(0, 10);

const reader = (env) => env.READER.get(env.READER.idFromName("one"));
const online = (env) => env.ONLINE.get(env.ONLINE.idFromName("one"));

/** How many people have used Stellar (accounts with any of its records, the
 *  declaration everyone's app writes among them; counted once a day with the
 *  rest, see Reader.countAll), and when this worker last read it. */
let users = null, usersAt = 0;
const USERS_MS = 10 * 60_000;

const ROUTES = {
  "GET /titles": async (q, { DB }) => {
    // Every word, the last one as far as it's typed.
    const words = (q.get("q") ?? "").slice(0, 100).match(/[\p{L}\p{M}\p{N}]+/gu) ?? [];
    if (!words.length) return answer({ titles: [] });
    const { results } = await DB.prepare(
      // (A word half of all titles have doesn't read half of all titles, and a
      // cover is only looked up for those that are shown.)
      `SELECT ${TITLE} FROM (SELECT t.id FROM (SELECT rowid AS id FROM titles_fts WHERE titles_fts MATCH ?1 LIMIT 1000) f JOIN titles t ON t.id = f.id
       WHERE t.reviews > 0 AND (?2 IS NULL OR t.kind = ?2) ORDER BY t.reviews DESC, t.id LIMIT 50) f JOIN titles t ON t.id = f.id ORDER BY t.reviews DESC, t.id`,
    ).bind(words.map((w) => `"${w}"`).join(" ") + "*", q.get("kind")).all();
    return answer({ titles: results.map(title) }, 300);
  },

  "GET /reviews": async (q, { DB }) => {
    let found;
    if (q.get("title")) found = await DB.prepare(`SELECT ${TITLE} FROM titles t WHERE id = ?`).bind(Number(q.get("title")) || 0).first();
    else {
      // By what a review of it says it is, the same way ours are filed.
      let identifiers;
      try { identifiers = JSON.parse(q.get("ids") ?? "{}"); } catch { throw new Bad("ids isn't JSON"); }
      const row = reviewRow("", "", { title: q.get("name") || "?", creativeWorkType: q.get("kind"), identifiers, releaseDate: q.get("year") ?? "" });
      found = await DB.prepare(`SELECT ${TITLE} FROM titles t WHERE key = ?`).bind(row.key).first();
    }
    if (!found) return answer({ title: null, reviews: [] });
    const { results } = await DB.prepare("SELECT did, rkey, rating, spoiler, text, at FROM reviews WHERE title = ?1 AND at < ?2 ORDER BY at DESC LIMIT 100")
      .bind(found.id, Number(q.get("cursor")) || 1e12).all();
    return answer({ title: title(found), reviews: results.map(review), cursor: results.length === 100 ? results.at(-1).at : undefined });
  },

  // One of each title, and three of each person: someone bringing all of
  // theirs over from elsewhere would fill it.
  "GET /reviews/new": async (q, { DB }) => {
    const { results } = await DB.prepare(
      `SELECT r.did, r.rkey, r.rating, r.spoiler, r.text, r.at, ${OF} FROM reviews r
       JOIN titles t ON t.id = r.title WHERE r.at < ?1 ORDER BY r.at DESC LIMIT 200`,
    ).bind(Number(q.get("cursor")) || 1e12).all();
    const titles = new Set(), people = new Map();
    const reviews = results.filter(({ id, did }) => {
      const n = people.get(did) ?? 0;
      if (titles.has(id) || n >= 3) return false;
      titles.add(id);
      people.set(did, n + 1);
      return true;
    });
    return answer({ reviews: reviews.map(withTitle), cursor: results.length === 200 ? results.at(-1).at : undefined });
  },

  "POST /reviews/by": async (_, { DB }, request) => {
    const { dids } = await request.json().catch(() => ({}));
    if (!Array.isArray(dids) || dids.length > 5000 || !dids.every((d) => typeof d === "string")) throw new Bad("dids: up to 5000 of them");
    // (Who among them has any is few: each one's own newest, then sorted.)
    const { results } = await DB.prepare(
      `SELECT r.did, r.rkey, r.rating, r.spoiler, r.text, r.at, ${OF} FROM json_each(?1) j
       JOIN reviews r ON r.did = j.value AND r.rkey IN (SELECT rkey FROM reviews WHERE did = j.value ORDER BY rkey DESC LIMIT 5)
       JOIN titles t ON t.id = r.title ORDER BY r.at DESC LIMIT 60`,
    ).bind(JSON.stringify(dids)).all();
    return answer({ reviews: results.map(withTitle) });
  },

  "GET /tags": async (q, { DB }) => {
    const start = anyTag(q.get("q") ?? "") ?? "";
    return answer(await named(DB, start), 300);
  },

  "GET /tag": async (q, { DB }) => {
    const tag = anyTag(q.get("tag") ?? "");
    if (!tag) throw new Bad("tag: which one");
    // (Whoever links something sees it at once.)
    return answer(await tagPage(DB, tag, q.get("ai") === "1"), 5);
  },

  "GET /posts": async (q, { DB }) => {
    // (a|b: either of them.)
    const groups = q.getAll("tag").map((g) => [...new Set(g.split("|").map(anyTag))]), not = q.getAll("not").map(anyTag), by = q.get("by");
    if ((!groups.length && !by) || (by && !isDid(by)) || [...groups.flat(), ...not].includes(null) || groups.length > 10 || groups.flat().length + not.length > 40) throw new Bad("tag, or by: what to look for");
    return answer(await search(DB, { groups, not, by, cursor: q.get("cursor"), ai: q.get("ai") === "1" }), 300);
  },

  "GET /tagged": async (q, { DB, OWNER_DID }) => {
    const tags = await tagsFor(DB, q.get("uri"), q.get("ai") === "1", OWNER_DID ?? "");
    if (!tags) throw new Bad("uri: a post's");
    return answer(tags, 60);
  },

  "POST /tagged": async (_, { DB, OWNER_DID }, request) => {
    const { uris } = await request.json().catch(() => ({}));
    if (!Array.isArray(uris) || uris.length > 100) throw new Bad("uris: up to 100 of them");
    return answer({ posts: await tagsForAll(DB, uris, OWNER_DID ?? "") }, 60);
  },

  "GET /icons": async (_, { DB }) => {
    const { results } = await DB.prepare("SELECT did, square, video FROM icons LIMIT 20000").all();
    return answer({ icons: results.map((r) => ({ did: r.did, square: !!r.square, video: r.video ?? undefined })) }, 300);
  },

  // (A page's posters at once, each by its key: it never reads the table, however
  // many people have picked one.)
  "POST /colors": async (_, { DB }, request) => {
    const { dids } = await request.json().catch(() => ({}));
    if (!Array.isArray(dids) || dids.length > 100 || !dids.every((d) => typeof d === "string" && isDid(d))) throw new Bad("dids: up to 100 of them");
    if (!dids.length) return answer({ colors: {} }, 300);
    const { results } = await DB.prepare("SELECT did, color FROM colors WHERE did IN (SELECT value FROM json_each(?1))").bind(JSON.stringify(dids)).all();
    return answer({ colors: Object.fromEntries(results.map((r) => ["" + r.did, "#" + r.color.toString(16).padStart(6, "0")])) }, 300);
  },

  // ── The Stellar feed ──
  "GET /.well-known/did.json": async (_, { SERVICE_DID }, request) => answer({
    "@context": ["https://www.w3.org/ns/did/v1"],
    id: SERVICE_DID,
    service: [{ id: "#bsky_fg", type: "BskyFeedGenerator", serviceEndpoint: new URL(request.url).origin }],
  }, 3600),

  "GET /xrpc/app.bsky.feed.describeFeedGenerator": async (_, { SERVICE_DID, OWNER_DID }) =>
    answer({ did: SERVICE_DID, feeds: OWNER_DID ? [{ uri: feedUri(OWNER_DID) }] : [] }, 3600),

  // (A page of it: read newest first by the posts' time, one index, never the
  // table. Whoever can't use the app or post now is left out.)
  "GET /xrpc/app.bsky.feed.getFeedSkeleton": async (q, { DB, OWNER_DID }) => {
    if (!OWNER_DID || q.get("feed") !== feedUri(OWNER_DID)) throw new Bad("feed: the Stellar feed's");
    const limit = Math.min(100, Math.max(1, Number.parseInt(q.get("limit") ?? "30", 10) || 30));
    const [at, did, rkey] = (q.get("cursor") ?? "").split("|");
    const after = /^\d+$/.test(at ?? "") && isDid(did) && /^[a-z2-7]{13}$/.test(rkey ?? "");
    const { results } = await (after
      ? DB.prepare("SELECT did, rkey, at FROM posts WHERE (at, did, rkey) < (?1, ?2, ?3) ORDER BY at DESC, did DESC, rkey DESC LIMIT ?4").bind(Number(at), did, rkey, limit)
      : DB.prepare("SELECT did, rkey, at FROM posts ORDER BY at DESC, did DESC, rkey DESC LIMIT ?1").bind(limit)).all();
    const now = Math.floor(Date.now() / 1000);
    const who = [...new Set(results.map((r) => r.did))];
    const stopped = new Set(who.length ? (await DB.prepare("SELECT did, limits FROM actions WHERE did IN (SELECT value FROM json_each(?1)) AND undone_at IS NULL AND (until IS NULL OR until > ?2)").bind(JSON.stringify(who), now).all())
      .results.filter((r) => JSON.parse(r.limits).some((l) => l === "app" || l === "posting")).map((r) => r.did) : []);
    const last = results.at(-1);
    return answer({
      feed: results.filter((r) => !stopped.has(r.did)).map((r) => ({ post: `at://${r.did}/app.bsky.feed.post/${r.rkey}` })),
      cursor: results.length === limit && last ? `${last.at}|${last.did}|${last.rkey}` : undefined,
    }, 30);
  },

  "GET /themes": async (q, { DB }) => {
    if (!q.get("uri")) return answer(await browse(DB, q.get("cursor"), Math.floor(Date.now() / 1000)));
    const themes = await themeAt(DB, q.get("uri"));
    if (!themes) throw new Bad("uri: a theme's");
    return answer({ themes });
  },

  "POST /online": async (_, env, request) => {
    const body = await request.json().catch(() => null);
    const id = typeof body?.id === "string" ? body.id.slice(0, 64) : "";
    if (id.length < 16) throw new Bad("No id");
    // (Only the app's own random id goes on: not where it asked from.)
    const { online: now, every } = await online(env).ping(id);
    if (users === null || Date.now() - usersAt > USERS_MS) {
      users = JSON.parse((await getState(env.DB, "counts")) ?? "{}").users ?? null;
      usersAt = Date.now();
    }
    return answerOne({ users, online: now, every });
  },

  "GET /stats": async (_, { DB }) => {
    const n = JSON.parse((await getState(DB, "counts")) ?? "{}");
    const cursor = await getState(DB, "cursor");
    const report = JSON.parse((await getState(DB, "report")) ?? "null");
    return answer({ ...n, read_until: cursor && new Date(Number(cursor) / 1000).toISOString(), report }, 30);
  },
};
