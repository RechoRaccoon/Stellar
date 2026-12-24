// Moderation. Everyone may read what was done, to whom, and why (the
// Transparency page). Who did it, who reported what and who voted how is only
// ever sent to who may see it, and who that is gets decided here, on every
// request, by the account that signed it (auth.js) and the list of admins in
// our own database. The app only shows or hides buttons: nothing it says about
// who somebody is counts, so a changed app gets nowhere.
//
//   GET  /mod/actions[?cursor=]   what was done, newest first
//   GET  /limits?did=             what an account may not do right now
//
// Signed (each only with a token made for that one method, METHOD + its name):
//   POST /mod/me                  what am I, from when on I may tag, and my own cases
//   POST /mod/vote                { action, agree: true|false|null }
//   POST /mod/voted               { actions: […] }: how I voted on these
//   POST /mod/report              { did, post?, text }, or { post, tags, text }: a tag, whoever added it
//   POST /mod/appeal              { action, text }
//   POST /mod/join                { accept }
//   POST /mod/aiTags              { key, posts: [{ uri, tags }] }: what an AI found
// Trusted taggers, admins and the owner:
//   POST /mod/link                { kind: "is"|"adds"|"finds", tag, other } (links.js)
//   POST /mod/unlink              { id }
//   POST /mod/judge               { post, tags, ok: true|false|null }: a post's tag approved, removed, or neither any more
//   POST /mod/judged              { post }: all of that about one post, and by whom
// Admins and the owner:
//   POST /mod/history             the actions, with who did them
//   POST /mod/reports, /mod/appeals  what's waiting
//   POST /mod/act                 { did, limits, reason, posts?, until?, report? }
//   POST /mod/undo                { action, why }
//   POST /mod/decide              { appeal, accept, answer }
//   POST /mod/close               { report }
//   POST /mod/people              who the admins and trusted taggers are, and who could be one
//   POST /mod/addedBy             { post, tags }: who gave it one of them
//   POST /mod/tagger              { did }: how someone's tags did
//   POST /mod/trust               { did, yes, undo? }: a trusted tagger or not (any more)
// The owner alone:
//   POST /mod/invite              { did, role: "admin"|"trusted"|null }
import { holdAccount } from "./guard.js";
import { tagsFrom } from "./born.js";
import { Refused, isDid, whoAsks } from "./auth.js";
import { KINDS, link, unlink } from "./links.js";
import { aiInPace } from "./pace.js";
import { THEME, anyTag } from "./records.js";
import { TRUST, addedBy, postKey, readAgain, slipped, takeIn, judge, judged } from "./tags.js";

export const METHOD = "com.rechoraccoon.stellar.mod.";
/** What an account can be kept from. app: Stellar as a whole; publishing: all of
 *  their themes. theme is only the one theme that the action is about. */
export const LIMITS = ["app", "tagging", "voting", "posting", "commenting", "reporting", "publishing", "theme"];
const PAGE = 50;

const wrong = (message) => new Refused(message, 400);
const notYou = () => new Refused("Not allowed", 403);

const text = (x, max, name) => {
  const t = typeof x === "string" ? x.trim() : "";
  if (!t) throw wrong(`${name} is missing`);
  if (t.length > max) throw wrong(`${name} is too long`);
  return t;
};
const number = (x, name) => {
  if (!Number.isSafeInteger(x) || x < 1) throw wrong(`${name} is missing`);
  return x;
};
const postUri = (x) => {
  if (x === undefined || x === null || x === "") return null;
  // (Or a theme.)
  const m = /^at:\/\/([^/]+)\/(?:app\.bsky\.feed\.post|com\.rechoraccoon\.stellar\.theme)\/[A-Za-z0-9._:~-]{1,100}$/.exec(x);
  if (!m || !isDid(m[1])) throw wrong("That isn't a post");
  return x;
};

/** One tag of a post, by each name it was given ([b].tags). */
const tagOf = (b) => {
  const key = postKey(b.post), tags = Array.isArray(b.tags) ? [...new Set(b.tags.slice(0, 50).map(anyTag).filter(Boolean))] : [];
  if (!key || !tags.length) throw wrong("post or tags is missing");
  return { key, tags };
};

/** How many posts one action can be about: enough for a spammer's. */
const MAX_POSTS = 100;
/** The posts an action is about ([b].post is how apps before build 48 say it). */
const postsOf = (b) => {
  const all = b.posts ?? [b.post];
  if (!Array.isArray(all)) throw wrong("posts isn't a list");
  const posts = [...new Set(all.map(postUri).filter(Boolean))];
  if (posts.length > MAX_POSTS) throw wrong(`Up to ${MAX_POSTS} posts at once`);
  return posts;
};

// ── Who may do what ──

/** Which of [LIMITS] hold for [did] now. */
export async function limitsOf(db, did, now) {
  const { results } = await db.prepare("SELECT limits FROM actions WHERE did = ?1 AND undone_at IS NULL AND (until IS NULL OR until > ?2)").bind(did, now).all();
  return new Set(results.flatMap((r) => JSON.parse(r.limits)));
}

/** "owner", "admin", "trusted" or null. An invitation nobody accepted yet is
 *  nothing, and neither is an admin who's banned. */
export async function roleOf({ DB, OWNER_DID }, did, now) {
  // (A secret on Cloudflare. While there's none, nobody is it.)
  if (isDid(OWNER_DID) && did === OWNER_DID) return "owner";
  const row = await DB.prepare("SELECT role FROM roles WHERE did = ? AND joined_at IS NOT NULL").bind(did).first();
  if (!row) return null;
  return (await limitsOf(DB, did, now)).has("app") ? null : row.role;
}

/** How a trusted tagger's own tags did, then and now. */
const record = (DB, did) => DB.prepare("SELECT r.role, r.good AS good0, r.bad AS bad0, t.good, t.bad FROM roles r LEFT JOIN taggers t ON t.did = r.did WHERE r.did = ?").bind(did).first();

/** Whether [role] is anything now: a trusted tagger whose own tags did badly
 *  isn't one until somebody looked at it. */
const holds = async (DB, me, role) => !!role && !(role === "trusted" && slipped(await record(DB, me)));

/** Whether [me], a [role], may link tags. */
async function mayLink({ DB, now }, me, role) {
  if (!(await holds(DB, me, role))) return false;
  const not = await limitsOf(DB, me, now);
  return !not.has("app") && !not.has("tagging");
}

const staff = (role) => { if (role !== "owner" && role !== "admin") throw notYou(); };
const owner = (role) => { if (role !== "owner") throw notYou(); };

// ── What's sent ──

// (Every column is named: what's hidden isn't even read for the public.)
const PUBLIC = "a.id, a.did, a.limits, a.reason, a.post, a.at, a.until, a.undone_at, a.undone_why, a.agree, a.disagree, p.at AS appeal_at, p.decided_at AS appeal_decided, p.accepted AS appeal_accepted, p.answer AS appeal_answer";
// An action's last appeal.
const FROM = "FROM actions a LEFT JOIN appeals p ON p.id = (SELECT max(id) FROM appeals WHERE action = a.id)";

const shown = (r) => ({
  // (post: the first of them, for apps before build 48.)
  id: r.id, did: r.did, limits: JSON.parse(r.limits), reason: r.reason, post: r.post?.split("\n")[0], posts: r.post?.split("\n"), at: r.at, until: r.until ?? undefined,
  agree: r.agree, disagree: r.disagree,
  undone: r.undone_at ? { at: r.undone_at, why: r.undone_why ?? undefined } : undefined,
  appeal: r.appeal_at ? { at: r.appeal_at, decided: r.appeal_decided ?? undefined, accepted: r.appeal_decided ? !!r.appeal_accepted : undefined, answer: r.appeal_answer ?? undefined } : undefined,
});
/** The same for admins: who did it too, and what the appeal says. */
const shownWhole = (r) => ({ ...shown(r), by: r.by, undone_by: r.undone_by ?? undefined, appeal_by: r.appeal_by ?? undefined, appeal_text: r.appeal_text ?? undefined });
const WHOLE = `${PUBLIC}, a.by, a.undone_by, p.decided_by AS appeal_by, p.text AS appeal_text`;

const page = (rows, how) => ({ actions: rows.map(how), cursor: rows.length === PAGE ? rows.at(-1).id : undefined });

export const OPEN = {
  "GET /mod/actions": async (q, { DB }) => {
    const { results } = await DB.prepare(`SELECT ${PUBLIC} ${FROM} WHERE a.id < ?1 ORDER BY a.id DESC LIMIT ${PAGE}`).bind(Number(q.get("cursor")) || 1e15).all();
    return page(results, shown);
  },

  "GET /limits": async (q, { DB, now }) => {
    const did = q.get("did");
    if (!isDid(did)) throw wrong("did is missing");
    const { results } = await DB.prepare(`SELECT ${PUBLIC} ${FROM} WHERE a.did = ?1 AND a.undone_at IS NULL AND (a.until IS NULL OR a.until > ?2) ORDER BY a.id DESC`).bind(did, now).all();
    return { actions: results.map(shown) };
  },
};

// ── What's done ──

/** Throws when [me], a [role], may not act against [did]. */
async function mayActOn(env, me, role, did) {
  if (did === me) throw new Refused("That's you", 403);
  if (did === env.OWNER_DID) throw notYou();
  // (Asked for by its row, so an admin who's banned is still the owner's to judge.)
  const row = await env.DB.prepare("SELECT role FROM roles WHERE did = ? AND joined_at IS NOT NULL").bind(did).first();
  if (row?.role === "admin" && role !== "owner") throw new Refused("Only the owner can act on an admin", 403);
}

/** Whether [me] may take back [action]: the owner always, an admin when it's
 *  neither theirs nor about them, nor about another admin. */
async function mayUndo(env, me, role, action) {
  if (role === "owner") return;
  if (action.by === me) throw new Refused("Somebody else has to decide on this one", 403);
  await mayActOn(env, me, role, action.did);
}

const actionOf = async (DB, id) => (await DB.prepare("SELECT id, did, by, undone_at FROM actions WHERE id = ?").bind(number(id, "action")).first()) ?? (() => { throw new Refused("There's no such action", 404); })();

/** Name → what it does, given what was sent ([b]) and who sent it ([me], a
 *  DID that signed it, and [role]). */
export const SIGNED = {
  me: async (env, me, role) => {
    const { DB } = env;
    const invite = role === "owner" ? null : await DB.prepare("SELECT role FROM roles WHERE did = ? AND joined_at IS NULL").bind(me).first();
    // (What your appeal said is yours to read; who judged it isn't.)
    const { results } = await DB.prepare(`SELECT ${PUBLIC}, p.text AS appeal_text ${FROM} WHERE a.did = ?1 ORDER BY a.id DESC LIMIT ${PAGE}`).bind(me).all();
    return { role: role ?? undefined, links: (await mayLink(env, me, role)) || undefined, invite: invite?.role, tagsFrom: (await tagsFrom(DB, me, env.now, env.born)) || undefined, actions: results.map((r) => ({ ...shown(r), appeal_text: r.appeal_text ?? undefined })) };
  },

  vote: async ({ DB, now }, me, _, b) => {
    const { id } = await actionOf(DB, b.action);
    const not = await limitsOf(DB, me, now);
    if (not.has("app") || not.has("voting")) throw notYou();
    // (The numbers on the action follow by themselves.)
    if (b.agree === null) await DB.prepare("DELETE FROM verdicts WHERE action = ? AND did = ?").bind(id, me).run();
    else if (typeof b.agree === "boolean")
      await DB.prepare("INSERT INTO verdicts (action, did, agree) VALUES (?1, ?2, ?3) ON CONFLICT (action, did) DO UPDATE SET agree = excluded.agree WHERE agree IS NOT excluded.agree").bind(id, me, b.agree ? 1 : 0).run();
    else throw wrong("agree is missing");
    return { ...(await DB.prepare("SELECT agree, disagree FROM actions WHERE id = ?").bind(id).first()), mine: b.agree };
  },

  voted: async ({ DB }, me, _, b) => {
    // Which of these you voted on, and how.
    const ids = Array.isArray(b.actions) ? b.actions.filter(Number.isSafeInteger).slice(0, PAGE) : [];
    const { results } = await DB.prepare("SELECT v.action, v.agree FROM json_each(?1) j JOIN verdicts v ON v.action = j.value AND v.did = ?2").bind(JSON.stringify(ids), me).all();
    return { votes: results.map((r) => ({ action: r.action, agree: !!r.agree })) };
  },

  report: async ({ DB, now }, me, _, b) => {
    const post = postUri(b.post);
    if (b.tags === undefined && !isDid(b.did)) throw wrong("did is missing");
    const not = await limitsOf(DB, me, now);
    if (not.has("app") || not.has("reporting")) throw notYou();
    if (b.tags !== undefined) {
      // (Who that is isn't said to whoever reports it. Several tags of one
      // person's on one post are one report.)
      const { key, tags } = tagOf(b), others = (await addedBy(DB, key, tags)).filter((p) => p !== me).slice(0, 5);
      if (!others.length) throw wrong("Nobody added this tag");
      const words = `${tags[0]}: ${text(b.text, 1000, "What happened")}`;
      await DB.prepare(`INSERT INTO reports (did, post, by, text, at) SELECT j.value, ?2, ?3, ?4, ?5 FROM json_each(?1) j WHERE true
        ON CONFLICT (did, by, post) DO UPDATE SET text = CASE WHEN done_at IS NOT NULL OR length(text) > 2000 THEN excluded.text WHEN instr(text, excluded.text) THEN text ELSE text || char(10) || excluded.text END,
        at = excluded.at, done_at = NULL, done_by = NULL, action = NULL`).bind(JSON.stringify(others), post, me, words, now).run();
      return {};
    }
    // (Told twice about the same thing, the newest words count, and it's one report.)
    await DB.prepare("INSERT INTO reports (did, post, by, text, at) VALUES (?1, ?2, ?3, ?4, ?5) ON CONFLICT (did, by, post) DO UPDATE SET text = excluded.text, at = excluded.at, done_at = NULL, done_by = NULL, action = NULL")
      .bind(b.did, post ?? "", me, text(b.text, 1000, "What happened"), now).run();
    return {};
  },

  // (Someone who's banned can do this one thing.)
  appeal: async ({ DB, now }, me, _, b) => {
    const action = await actionOf(DB, b.action);
    if (action.did !== me) throw notYou();
    if (action.undone_at) throw wrong("It was undone already");
    const words = text(b.text, 3000, "Your appeal");
    const { meta } = await DB.prepare("INSERT INTO appeals (action, text, at) SELECT ?1, ?2, ?3 WHERE NOT EXISTS (SELECT 1 FROM appeals WHERE action = ?1 AND decided_at IS NULL)").bind(action.id, words, now).run();
    if (!meta.changes) throw wrong("Your appeal is waiting already");
    return {};
  },

  join: async ({ DB, now }, me, _, b) => {
    if (b.accept === true) await DB.prepare("UPDATE roles SET joined_at = ? WHERE did = ? AND joined_at IS NULL").bind(now, me).run();
    else if (b.accept === false) await DB.prepare("DELETE FROM roles WHERE did = ?").bind(me).run();
    else throw wrong("accept is missing");
    return {};
  },

  // (Not moderation, but only for who may tag, and signed the same way.)
  aiTags: async ({ DB, now, born }, me, role, b) => {
    const not = await limitsOf(DB, me, now);
    if (not.has("app") || not.has("tagging")) throw notYou();
    const key = text(b.key, 100, "key"), from = await tagsFrom(DB, me, now, born);
    if (from === null) throw new Refused("Later", 429);
    if (from) throw new Refused("Your account is too new to tag", 403);
    if (!(await aiInPace(DB, me, Math.min(100, b.posts?.length ?? 0), now, await holds(DB, me, role)))) throw new Refused("Later", 429);
    await takeIn(DB, me, key, b);
    return {};
  },

  link: async (env, me, role, b) => {
    if (!(await mayLink(env, me, role))) throw notYou();
    const tag = anyTag(b.tag), other = anyTag(b.other);
    if (!KINDS.includes(b.kind)) throw wrong("kind is missing");
    if (!tag || !other) throw wrong("That isn't a tag");
    const not = await link(env.DB, { kind: b.kind, tag, other, by: me, now: env.now });
    if (not) throw wrong(not);
    return {};
  },

  unlink: async (env, me, role, b) => {
    if (!(await mayLink(env, me, role))) throw notYou();
    await unlink(env.DB, { id: number(b.id, "id"), by: me, now: env.now });
    return {};
  },

  judge: async (env, me, role, b) => {
    if (!(await mayLink(env, me, role))) throw notYou();
    const { key, tags } = tagOf(b);
    if (b.ok !== null && typeof b.ok !== "boolean") throw wrong("ok is missing");
    const not = await judge(env.DB, { did: me, admin: role === "owner" || role === "admin" }, key, tags, b.ok, env.now);
    if (not) throw new Refused(not, 403);
    return {};
  },

  judged: async (env, me, role, b) => {
    if (!(await mayLink(env, me, role))) throw notYou();
    const key = postKey(b.post);
    if (!key) throw wrong("post is missing");
    return { decisions: await judged(env.DB, key) };
  },

  history: async ({ DB }, _, role, b) => {
    staff(role);
    const { results } = await DB.prepare(`SELECT ${WHOLE} ${FROM} WHERE a.id < ?1 ORDER BY a.id DESC LIMIT ${PAGE}`).bind(Number(b.cursor) || 1e15).all();
    return page(results, shownWhole);
  },

  reports: async ({ DB }, _, role) => {
    staff(role);
    const { results } = await DB.prepare("SELECT id, did, post, by, text, at FROM reports WHERE done_at IS NULL ORDER BY at LIMIT 200").bind().all();
    return { reports: results.map((r) => ({ ...r, post: r.post || undefined })) };
  },

  appeals: async (env, me, role) => {
    staff(role);
    const { results } = await env.DB.prepare(`SELECT p.id AS appeal, ${WHOLE} FROM appeals p JOIN actions a ON a.id = p.action WHERE p.decided_at IS NULL ORDER BY p.id LIMIT 200`).bind().all();
    // (yours: somebody else has to decide on it.)
    return { appeals: results.map((r) => ({ id: r.appeal, action: shownWhole(r), yours: (role !== "owner" && (r.by === me || r.did === me)) || undefined })) };
  },

  act: async (env, me, role, b) => {
    staff(role);
    const { DB, now } = env;
    if (!isDid(b.did)) throw wrong("did is missing");
    const limits = Array.isArray(b.limits) ? LIMITS.filter((l) => b.limits.includes(l)) : [];
    if (!limits.length || limits.length !== new Set(b.limits).size) throw wrong("limits is missing");
    const reason = text(b.reason, 1000, "The reason"), posts = postsOf(b);
    const until = b.until === undefined || b.until === null ? null : number(b.until, "until");
    if (limits.includes("theme") && !(posts.length === 1 && posts[0].startsWith(`at://${b.did}/${THEME}/`))) throw wrong("Which theme is missing");
    if (until !== null && until <= now) throw wrong("until has passed already");
    await mayActOn(env, me, role, b.did);
    const { id } = await DB.prepare("INSERT INTO actions (did, limits, reason, post, by, at, until) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7) RETURNING id").bind(b.did, JSON.stringify(limits), reason, posts.join("\n") || null, me, now, until).first();
    if (b.report !== undefined && b.report !== null)
      await DB.prepare("UPDATE reports SET done_at = ?1, done_by = ?2, action = ?3 WHERE id = ?4 AND did = ?5 AND done_at IS NULL").bind(now, me, id, number(b.report, "report"), b.did).run();
    await readAgain(DB, [b.did]);
    return { id };
  },

  undo: async (env, me, role, b) => {
    staff(role);
    const action = await actionOf(env.DB, b.action);
    await mayUndo(env, me, role, action);
    if (action.undone_at) throw wrong("It was undone already");
    await env.DB.batch(undoing(env, me, action.id, text(b.why, 1000, "The reason"), true));
    await readAgain(env.DB, [action.did]);
    return {};
  },

  decide: async (env, me, role, b) => {
    staff(role);
    const { DB, now } = env;
    const appeal = await DB.prepare("SELECT id, action FROM appeals WHERE id = ? AND decided_at IS NULL").bind(number(b.appeal, "appeal")).first();
    if (!appeal) throw new Refused("It isn't waiting any more", 404);
    if (typeof b.accept !== "boolean") throw wrong("accept is missing");
    const action = await actionOf(DB, appeal.action);
    await mayUndo(env, me, role, action);
    const answer = text(b.answer, 1000, "The reason");
    await DB.batch([
      DB.prepare("UPDATE appeals SET decided_at = ?1, decided_by = ?2, accepted = ?3, answer = ?4 WHERE id = ?5 AND decided_at IS NULL").bind(now, me, b.accept ? 1 : 0, answer, appeal.id),
      ...(b.accept ? undoing(env, me, action.id, answer, false) : []),
    ]);
    if (b.accept) await readAgain(DB, [action.did]);
    return {};
  },

  close: async ({ DB, now }, me, role, b) => {
    staff(role);
    await DB.prepare("UPDATE reports SET done_at = ?1, done_by = ?2 WHERE id = ?3 AND done_at IS NULL").bind(now, me, number(b.report, "report")).run();
    return {};
  },

  people: async ({ DB, OWNER_DID, now }, _, role) => {
    staff(role);
    const { results } = await DB.prepare("SELECT r.did, r.role, r.joined_at, r.good AS good0, r.bad AS bad0, t.good, t.bad FROM roles r LEFT JOIN taggers t ON t.did = r.did ORDER BY r.role, r.invited_at LIMIT 1000").bind().all();
    const waiting = await DB.prepare(`SELECT did FROM taggers t WHERE ${READY} AND did <> ?2 AND later <= ?1 ORDER BY good DESC LIMIT 50`).bind(now, OWNER_DID ?? "").all();
    return {
      people: [{ did: OWNER_DID, role: "owner", joined: true }, ...results.map((r) => ({ did: r.did, role: r.role, joined: !!r.joined_at, paused: slipped(r) || undefined }))],
      waiting: waiting.results.map((r) => r.did),
    };
  },

  addedBy: async ({ DB }, _, role, b) => {
    staff(role);
    const { key, tags } = tagOf(b);
    return { added: await addedBy(DB, key, tags) };
  },

  tagger: async ({ DB }, _, role, b) => {
    staff(role);
    if (!isDid(b.did)) throw wrong("did is missing");
    const t = await DB.prepare("SELECT id, good, bad, posts, since FROM taggers WHERE did = ?").bind(b.did).first();
    // (Whose word it is that they're right: a few friends', or everyone's.)
    const { results } = await DB.prepare("SELECT t.did, a.n FROM agreed a JOIN taggers t ON t.id = a.by WHERE a.tagger = ? AND a.n > 0 ORDER BY a.n DESC LIMIT 100").bind(t?.id ?? 0).all();
    const made = await DB.prepare("SELECT kind, tag, other, at FROM links WHERE by = ? AND undone_at IS NULL ORDER BY id DESC LIMIT 200").bind(b.did).all();
    return { good: t?.good ?? 0, bad: t?.bad ?? 0, posts: t?.posts ?? 0, since: t?.since ?? undefined, agreed: results.map((r) => ({ did: r.did, tags: r.n })), links: made.results };
  },

  trust: async (env, me, role, b) => {
    staff(role);
    const { DB, now } = env;
    if (!isDid(b.did)) throw wrong("did is missing");
    if (typeof b.yes !== "boolean") throw wrong("yes is missing");
    await mayActOn(env, me, role, b.did);
    const is = await DB.prepare("SELECT role FROM roles WHERE did = ?").bind(b.did).first();
    if (is?.role === "admin") throw wrong("That's an admin");
    if (b.yes) {
      // (The owner can take in anyone, with "invite".)
      if (!is && !(await DB.prepare(`SELECT 1 FROM taggers t WHERE did = ?2 AND ${READY}`).bind(now, b.did).first())) throw notYou();
      // From here on it's what they do next that counts (slipped).
      await DB.prepare(`INSERT INTO roles (did, role, invited_at, joined_at, good, bad) SELECT ?1, 'trusted', ?2, ?2, ifnull(max(good), 0), ifnull(max(bad), 0) FROM taggers WHERE did = ?1
        ON CONFLICT (did) DO UPDATE SET good = excluded.good, bad = excluded.bad`).bind(b.did, now).run();
      return {};
    }
    await DB.prepare("DELETE FROM roles WHERE did = ? AND role = 'trusted'").bind(b.did).run();
    await DB.prepare(`UPDATE taggers SET later = ?1${b.undo === true ? ", void = ?3" : ""} WHERE did = ?2`).bind(...[now + 30 * DAY, b.did, ...(b.undo === true ? [now] : [])]).run();
    if (b.undo === true) {
      await unlink(DB, { did: b.did, by: me, now });
      await readAgain(DB, [b.did]);
    }
    return {};
  },

  invite: async ({ DB, now, OWNER_DID }, _, role, b) => {
    owner(role);
    if (!isDid(b.did) || b.did === OWNER_DID) throw wrong("did is missing");
    if (b.role === null) await DB.prepare("DELETE FROM roles WHERE did = ?").bind(b.did).run();
    // (Someone who's in already isn't asked again, but for becoming an admin.)
    else if (b.role === "admin" || b.role === "trusted")
      await DB.prepare("INSERT INTO roles (did, role, invited_at, good, bad) SELECT ?1, ?2, ?3, ifnull(max(good), 0), ifnull(max(bad), 0) FROM taggers WHERE did = ?1 ON CONFLICT (did) DO UPDATE SET joined_at = CASE WHEN excluded.role = 'admin' AND role <> 'admin' THEN NULL ELSE joined_at END, role = excluded.role").bind(b.did, b.role, now).run();
    else throw wrong("role is missing");
    return {};
  },
};

const DAY = 86400;
/** Which taggers (t) can be asked to be a trusted one, at ?1. */
const READY = `t.good >= ${TRUST.tags} AND t.posts >= ${TRUST.posts} AND t.since <= ?1 - ${TRUST.days * DAY} AND t.good >= ${TRUST.right} * (t.good + t.bad)
  AND (SELECT count(*) FROM agreed a WHERE a.tagger = t.id AND a.n > 0) >= ${TRUST.people} AND NOT EXISTS (SELECT 1 FROM roles r WHERE r.did = t.did)
  AND NOT EXISTS (SELECT 1 FROM actions x, json_each(x.limits) l WHERE x.did = t.did AND l.value IN ('app', 'tagging') AND x.undone_at IS NULL AND (x.at > ?1 - ${90 * DAY} OR x.until IS NULL OR x.until > ?1))`;

/** An action is taken back, and stays on the list as that. [closing]: an
 *  appeal that was still waiting is answered by it too. */
function undoing({ DB, now }, me, id, why, closing) {
  const undo = DB.prepare("UPDATE actions SET undone_at = ?1, undone_by = ?2, undone_why = ?3 WHERE id = ?4 AND undone_at IS NULL").bind(now, me, why, id);
  if (!closing) return [undo];
  return [undo, DB.prepare("UPDATE appeals SET decided_at = ?1, decided_by = ?2, accepted = 1, answer = ?3 WHERE action = ?4 AND decided_at IS NULL").bind(now, me, why, id)];
}

/** What the owner and the admins can always do, whatever the day has cost. */
export const ALWAYS = new Set(["act", "undo", "decide", "close", "invite", "people", "history", "reports", "appeals", "addedBy", "tagger", "trust", "unlink"]);

/** Answers [name] for whoever signed [request]. */
export async function signed(name, request, env, look) {
  const does = Object.hasOwn(SIGNED, name) ? SIGNED[name] : null;
  if (!does) throw new Refused("Not found", 404);
  if (Number(request.headers.get("Content-Length") ?? 0) > (name === "aiTags" ? 200_000 : 20_000)) throw wrong("Too long");
  const me = await whoAsks(request, { me: env.SERVICE_DID, method: METHOD + name, look, now: env.now * 1000 });
  const body = await request.json().catch(() => null);
  if (!body || typeof body !== "object" || Array.isArray(body)) throw wrong("The body isn't JSON");
  const role = await roleOf(env, me, env.now);
  await holdAccount(me, role, env);
  env.who?.(me);
  return does(env, me, role, body);
}
