// Stellar's AppView: what the app asks for that Bluesky itself can't answer.
//
//   GET  /titles?q=words[&kind=movie]      titles that have reviews
//   GET  /reviews?title=id | ?kind=&ids={} everyone's reviews of one title
//   GET  /reviews/new[?cursor=]            everyone's newest reviews
//   POST /reviews/by {"dids": […]}         the newest reviews by these people
//   GET  /tags?q=start                     tags in use, most used first
//   GET  /posts?tag=a[&tag=b][&cursor=]    posts with all of these tags
//   GET  /icons                            whose profile icon is square or moves
//   GET  /stats
export { Reader } from "./reader.js";
import { UNTOLD, metered, share } from "./budget.js";
import { cleanTag, reviewRow } from "./records.js";
import { getState, putState } from "./store.js";

const HEADERS = { "Content-Type": "application/json", "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "*" };
const answer = (body, seconds = 60) => new Response(JSON.stringify(body), { headers: { ...HEADERS, "Cache-Control": `public, max-age=${seconds}` } });
class Bad extends Error {}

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
      const route = ROUTES[`${request.method} ${url.pathname}`];
      if (route) {
        if (usedUp === today()) return new Response('{"error":"Back tomorrow"}', { status: 503, headers: HEADERS });
        let rows = 0;
        const DB = metered(env.DB, (meta) => (rows += meta?.rows_read ?? 0));
        try {
          return await route(url.searchParams, { ...env, DB }, request);
        } finally {
          // (Told after the answer, so nobody waits for it.)
          tell(env, ctx, { rows_read: rows });
        }
      }
      return new Response('{"error":"Not found"}', { status: 404, headers: HEADERS });
    } catch (e) {
      if (!(e instanceof Bad)) console.error(e);
      return new Response(JSON.stringify({ error: e instanceof Bad ? e.message : "Something went wrong" }), { status: e instanceof Bad ? 400 : 500, headers: HEADERS });
    }
  },
};

/** The day whose budget for the app's questions is gone (see budget.js). */
let usedUp = null;
/** What this worker read while the reader couldn't be told. */
let untold = 0;

function tell(env, ctx, cost) {
  const part = share(cost);
  if (!part) return;
  const day = today();
  ctx.waitUntil(reader(env).asked(part).then((more) => {
    untold = 0;
    if (!more) usedUp = day;
  }, () => {
    untold += part.rows_read;
    if (untold > UNTOLD) usedUp = day;
  }));
}

const today = () => new Date().toISOString().slice(0, 10);

const reader = (env) => env.READER.get(env.READER.idFromName("one"));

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
    const start = cleanTag(q.get("q") ?? "") ?? "";
    const { results } = await DB.prepare("SELECT tag, count(*) AS posts FROM tags WHERE by_us >= 0 AND tag >= ?1 AND tag < ?1 || char(1114111) GROUP BY tag ORDER BY posts DESC LIMIT 20").bind(start).all();
    return answer({ tags: results });
  },

  "GET /posts": async (q, { DB }) => {
    const tags = [...new Set(q.getAll("tag").map(cleanTag))];
    if (!tags.length || tags.length > 5 || tags.includes(null)) throw new Bad("tag: one to five of them");
    const { results } = await DB.prepare(
      `SELECT a.did, a.rkey, a.at FROM tags a WHERE a.tag = ?1 AND a.at < ?2 AND a.by_us >= 0
       ${tags.slice(1).map((_, i) => `AND EXISTS (SELECT 1 FROM tags WHERE tag = ?${i + 3} AND at = a.at AND did = a.did AND rkey = a.rkey AND by_us >= 0)`).join(" ")}
       ORDER BY a.at DESC LIMIT 100`,
    ).bind(tags[0], Number(q.get("cursor")) || 1e12, ...tags.slice(1)).all();
    return answer({ posts: results.map((r) => `at://${r.did}/app.bsky.feed.post/${r.rkey}`), cursor: results.length === 100 ? results.at(-1).at : undefined });
  },

  "GET /icons": async (_, { DB }) => {
    const { results } = await DB.prepare("SELECT did, square, video FROM icons LIMIT 20000").all();
    return answer({ icons: results.map((r) => ({ did: r.did, square: !!r.square, video: r.video ?? undefined })) }, 300);
  },

  "GET /stats": async (_, { DB }) => {
    const n = JSON.parse((await getState(DB, "counts")) ?? "{}");
    const cursor = await getState(DB, "cursor");
    const report = JSON.parse((await getState(DB, "report")) ?? "null");
    return answer({ ...n, read_until: cursor && new Date(Number(cursor) / 1000).toISOString(), report }, 30);
  },
};
