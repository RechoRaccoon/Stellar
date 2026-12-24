// How old an account is. Only one that's at least a week old tags, votes on
// tags, or has an AI tag for it: everyone's word is one point, and this keeps
// a new account for each point from being worth making.
//
// It's when the account itself was made, not when it first used Stellar: the
// PLC directory's own log says so, which nobody can change. A did:web has no
// such log, so it's as old as we've known it. Asked once for each, ever.
//
// What a newer one says isn't lost, also when it's what it gave its own post: it
// waits in "inbox" until the week is over (tags.js, update).

export const OLD_ENOUGH = 7 * 86400;

/** When [did] was made, in seconds; null: that can't be told right now. */
async function lookUp(did, now) {
  if (!did.startsWith("did:plc:")) return now;
  const r = await fetch(`https://plc.directory/${did}/log/audit`, { headers: { "User-Agent": "stellar-appview" }, redirect: "manual", signal: AbortSignal.timeout(5_000) });
  // (There's no such account, or not any more.)
  if (r.status === 404 || r.status === 410) { await r.body?.cancel(); return now; }
  if (!r.ok) { await r.body?.cancel(); return null; }
  const at = Date.parse((await r.json())?.[0]?.createdAt);
  return Number.isFinite(at) ? Math.floor(at / 1000) : null;
}

const asked = (did, now, ask) => ask(did, now).catch(() => null);

/** From when on [did] may tag: 0 once it may, null when it couldn't be asked. */
export async function tagsFrom(db, did, now, ask = lookUp) {
  let at = (await db.prepare("SELECT at FROM born WHERE did = ?").bind(did).first())?.at;
  if (at === undefined) {
    at = await asked(did, now, ask);
    if (at === null) return null;
    await db.prepare("INSERT OR IGNORE INTO born (did, at) VALUES (?1, ?2)").bind(did, at).run();
  }
  return at + OLD_ENOUGH > now ? at + OLD_ENOUGH : 0;
}

/** Looks up some of those whose tags wait and whose age isn't known yet. How
 *  many that worked for. (Any of them: one that can't be asked is in nobody's way.) */
export async function meet(db, now, most = 20, ask = lookUp) {
  const { results } = await db.prepare("SELECT did FROM (SELECT DISTINCT did FROM inbox WHERE did <> '') i WHERE NOT EXISTS (SELECT 1 FROM born b WHERE b.did = i.did) ORDER BY random() LIMIT ?").bind(most).all();
  const found = (await Promise.all(results.map(async ({ did }) => ({ did, at: await asked(did, now, ask) })))).filter((r) => r.at !== null);
  if (found.length) await db.prepare("INSERT OR IGNORE INTO born (did, at) SELECT j.value->>'did', j.value->>'at' FROM json_each(?1) j").bind(JSON.stringify(found)).run();
  return found.length;
}
