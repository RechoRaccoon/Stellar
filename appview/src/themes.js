// The themes people published: Browse Themes, and one by its address.
import { isDid } from "./auth.js";
import { THEME } from "./records.js";

const PAGE = 60;
const theme = ({ did, rkey, at, name, look }) => ({ uri: `at://${did}/${THEME}/${rkey}`, did, name, at, ...JSON.parse(look) });

/** Newest first, without those that were removed, or whose owner can't publish
 *  any now. */
export async function browse(db, cursor, now) {
  const [at, did, rkey] = (cursor ?? "").split("/");
  const { results } = await db.prepare(
    `SELECT did, rkey, at, name, look FROM themes t WHERE (at, did, rkey) < (?1, ?2, ?3) AND NOT EXISTS (
       SELECT 1 FROM actions a, json_each(a.limits) j WHERE a.did = t.did AND a.undone_at IS NULL AND (a.until IS NULL OR a.until > ?4)
       AND (j.value IN ('app', 'publishing') OR (j.value = 'theme' AND a.post = 'at://' || t.did || '/${THEME}/' || t.rkey)))
     ORDER BY at DESC, did DESC, rkey DESC LIMIT ${PAGE}`,
  ).bind(Number(at) || 1e12, did ?? "", rkey ?? "", now).all();
  const last = results.at(-1);
  return { themes: results.map(theme), cursor: results.length === PAGE ? `${last.at}/${last.did}/${last.rkey}` : undefined };
}

/** The one at [uri] (none: []), removed or not: a page that says why it was
 *  shows it. null: that's not where a theme is. */
export async function themeAt(db, uri) {
  const [, , did, coll, rkey] = uri.split("/");
  if (!isDid(did) || coll !== THEME || !rkey) return null;
  const found = await db.prepare("SELECT did, rkey, at, name, look FROM themes WHERE did = ? AND rkey = ?").bind(did, rkey).first();
  return found ? [theme(found)] : [];
}
