// Records, as they're written on Bluesky's network, into rows of ours.
// Nothing here touches the network or the database.

export const REVIEW = "social.popfeed.feed.review";
export const STELLAR = "com.rechoraccoon.stellar.";
export const POST = STELLAR + "post";
export const PROFILE = STELLAR + "profile";
export const TAGS = STELLAR + "tags";
export const THEME = STELLAR + "theme";
export const BLOG = STELLAR + "blog";

const TID = /^[234567abcdefghij][234567abcdefghijklmnopqrstuvwxyz]{12}$/;
const ABC = "234567abcdefghijklmnopqrstuvwxyz";

/** What Jetstream says in one message: a change to a record (record null:
 *  deleted; time in millionths of a second), or null. */
export function eventOf(message) {
  const p = JSON.parse(message)?.payload;
  if (p?.$type?.endsWith("#info")) return { missed: p.name };
  if (!p?.$type?.endsWith("#commit")) return null;
  const at = p.witnessedAt ?? p.time;
  const time = Date.parse(at.slice(0, 19) + "Z") * 1000 + Number((/\.(\d+)/.exec(at)?.[1] ?? "").padEnd(6, "0").slice(0, 6));
  return { time, did: p.did, coll: p.collection, rkey: p.rkey, record: p.operation === "delete" ? null : p.record };
}

/** When a record was made, by its key (seconds); null if the key isn't one
 *  that says, or says a time that hasn't been. */
export function timeOf(rkey, now = Date.now()) {
  if (!TID.test(rkey)) return null;
  let n = 0n;
  for (const c of rkey) n = n * 32n + BigInt(ABC.indexOf(c));
  const at = Number((n >> 10n) / 1000000n);
  return at > now / 1000 + 3600 ? null : at;
}

/** A tag the way LEXICON.md section 5 says they're written, or null. */
export function cleanTag(tag) {
  if (typeof tag !== "string") return null;
  const t = tag.trim().replace(/^#/, "").toLowerCase().replace(/\s+/g, "_");
  return /^[\p{L}\p{M}\p{N}_-]{1,64}$/u.test(t) ? t : null;
}

/** The same for a tag anyone can put on a post: those are often e621's, with
 *  more signs in them (male/male, name_(artist)). What a search reads as
 *  something else isn't one: -not, ~either, @who, and what's kept with a : by
 *  the app itself. */
export function anyTag(tag) {
  if (typeof tag !== "string") return null;
  const t = tag.trim().replace(/^#/, "").toLowerCase().replace(/\s+/g, "_");
  return /^(?![-~@]|(?:ai|user):)[^\s\p{C}|"\\]{1,64}$/u.test(t) ? t : null;
}

// Which id says best what a work is. Not everyone's review has all of them.
const BEST = ["tmdbId", "igdbId", "mbReleaseGroupId", "mbId", "isbn13", "isbn10", "imdbId"];

/** A Popfeed review: the title it's about, and what it says of it. Of its
 *  pictures only the id of a cover kept on Bluesky, never a link. null: not one we can use. */
export function reviewRow(did, rkey, v, now = Date.now()) {
  const text = (x, max) => (typeof x === "string" ? x.trim().slice(0, max) : "");
  const title = text(v?.title, 300);
  if (!title) return null;
  const kind = text(v.creativeWorkType, 40) || "other";
  const ids = {};
  for (const [k, x] of Object.entries(v.identifiers ?? {})) {
    if (/^[A-Za-z0-9]{1,40}$/.test(k) && (typeof x === "string" || typeof x === "number") && String(x).length <= 200) ids[k] = String(x);
  }
  const year = /^\d{4}/.exec(text(v.releaseDate, 30))?.[0];
  const best = BEST.find((k) => ids[k]) ?? Object.keys(ids).filter((k) => !/Number$/.test(k)).sort()[0];
  // (A season or an episode can carry its series' id.)
  const part = (ids.seasonNumber ? `/s${ids.seasonNumber}` : "") + (ids.episodeNumber ? `/e${ids.episodeNumber}` : "");
  const key = best ? `${kind}:${best}:${ids[best]}${part}` : `${kind}:${title.toLowerCase()}:${year ?? ""}`;
  const rating = Number.isFinite(v.rating) ? Math.min(10, Math.max(0, Math.round(v.rating))) : null;
  const cid = v.poster?.ref?.$link;
  const cover = /^image\/(jpeg|png|webp)$/.test(v.poster?.mimeType) && /^bafkrei[a-z2-7]{52}$/.test(cid) ? cid : null;
  const made = Date.parse(v.createdAt);
  return {
    key, kind, title, year: year ? Number(year) : null, ids: JSON.stringify(ids),
    did, rkey, cover, rating, spoiler: v.containsSpoilers === true ? 1 : 0,
    text: text(v.text, 3000) || null,
    at: Math.floor(Math.min(Number.isFinite(made) ? made : now, now) / 1000),
  };
}

/** What a profile's icon looks like. null: like everyone's. */
export function iconRow(did, v) {
  const square = v?.iconShape === "square" ? 1 : 0;
  const cid = v?.iconVideo?.ref?.$link;
  const video = /^video\//.test(v?.iconVideo?.mimeType) && /^bafkrei[a-z2-7]{52}$/.test(cid) ? cid : null;
  return square || video ? { did, square, video } : null;
}

/** The profile color [did] picked (LEXICON.md section 1: colors[0], "#RRGGBB"),
 *  as 0xRRGGBB. null: none. */
export function colorRow(did, v) {
  const c = Array.isArray(v?.colors) ? v.colors[0] : null;
  return typeof c === "string" && /^#[0-9a-fA-F]{6}$/.test(c) ? { did, color: parseInt(c.slice(1), 16) } : null;
}

const CID = /^baf[a-z2-7]{50,70}$/;
const picture = (b) => (/^image\/(png|jpeg|gif|webp)$/.test(b?.mimeType) && CID.test(b?.ref?.$link) ? b.ref.$link : undefined);
const thousandth = (x) => (Number.isSafeInteger(x) ? Math.min(1000, Math.max(0, x)) : null);
const shade = (s) => (thousandth(s?.vivid) === null || thousandth(s?.light) === null ? undefined : [thousandth(s.vivid), thousandth(s.light)]);

// The dock's icons, which come first in preview.icons, in this order.
const DOCK = ["home", "chat", "add", "mail", "person"];

/** A theme somebody published (LEXICON.md section 7): only what its card in
 *  Browse Themes shows. Whoever installs it reads the record itself. null: not one. */
export function themeRow(did, rkey, v, now = Date.now()) {
  const at = timeOf(rkey, now);
  const name = typeof v?.name === "string" ? [...v.name.trim()].slice(0, 30).join("") : "";
  if (at === null || !name) return null;
  const look = { fill: shade(v.fill), page: shade(v.page), bar: shade(v.bar), background: picture(v.preview?.background), strength: thousandth(v.strength) ?? undefined, icons: picture(v.preview?.icons), has: Array.isArray(v.icons) ? DOCK.filter((i) => v.icons.includes(i)) : undefined, count: Array.isArray(v.icons) ? v.icons.length : undefined };
  return { did, rkey, at, name, look: JSON.stringify(look) };
}

/** A post made in Stellar and its tags. null: not a true one. */
export function postRow(did, rkey, v, now = Date.now()) {
  const at = timeOf(rkey, now);
  if (at === null || v?.post !== `at://${did}/app.bsky.feed.post/${rkey}`) return null;
  const tags = Array.isArray(v.tags) ? [...new Set(v.tags.slice(0, 32).map(cleanTag).filter(Boolean))] : [];
  return { did, rkey, at, tags };
}

/** A blog made in Stellar (LEXICON.md section 8): its title and tags. The blog
 *  itself is a standard.site document under the same key. null: not a true one. */
export function blogRow(did, rkey, v, now = Date.now()) {
  const at = timeOf(rkey, now);
  const title = typeof v?.title === "string" ? [...v.title.trim()].slice(0, 300).join("") : "";
  if (at === null || !title || v.document !== `at://${did}/site.standard.document/${rkey}`) return null;
  const tags = Array.isArray(v.tags) ? [...new Set(v.tags.slice(0, 32).map(cleanTag).filter(Boolean))] : [];
  return { did, rkey, at, title, tags: JSON.stringify(tags) };
}
