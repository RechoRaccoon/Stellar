// Tags that belong together, the way e621 has them:
//
//   is     another name: "wolfy" is "wolf", and shows up as it everywhere
//   adds   "werewolf" also adds "wolf" to every post it's on
//   finds  typing "howling" suggests "wolf", and nothing else
//
// Nothing anybody said is ever changed for them: they're looked at when a
// question is answered. So a link works at once, and taking one back leaves
// everything the way it was. Who may link is up to mod.js.

/** What a link can be. */
export const KINDS = ["is", "adds", "finds"];

/** [rows]: { kind, tag, other }, for "tag is/adds/finds other", packed for
 *  the one row every question reads. */
export function compile(rows) {
  // (Any word can be a tag, also one every object has.)
  const g = { is: Object.create(null), adds: Object.create(null), finds: Object.create(null) };
  for (const { kind, tag, other } of rows) kind === "is" ? (g.is[tag] = other) : (g[kind][tag] ??= []).push(other);
  return g;
}

const of = (map, tag) => (Object.hasOwn(map, tag) ? map[tag] : undefined);

export class Links {
  constructor({ is = {}, adds = {}, finds = {} } = {}) {
    Object.assign(this, { is, adds, finds });
    this.closed = new Map();
  }

  get none() { return !Object.keys(this.is).length && !Object.keys(this.adds).length; }

  /** What [tag] is really called. */
  name(tag) {
    for (let i = 0; i < 50 && of(this.is, tag); i++) tag = this.is[tag];
    return tag;
  }

  /** Everything saying [tag] says, itself first. */
  says(tag) {
    let all = this.closed.get(tag);
    if (!all) {
      const seen = new Set([tag]);
      for (const t of seen) for (const o of [of(this.is, t), ...(of(this.adds, t) ?? [])]) if (o) seen.add(o);
      this.closed.set(tag, (all = [...seen]));
    }
    return all;
  }

  /** The other way around: every word that says [tag]. */
  saidBy(tag) {
    this.back ??= this.turned();
    const seen = new Set([this.name(tag)]);
    for (const t of seen) for (const o of this.back.get(t) ?? []) seen.add(o);
    return [...seen];
  }

  turned() {
    const back = new Map(), put = (t, o) => back.set(t, [...(back.get(t) ?? []), o]);
    for (const [t, o] of Object.entries(this.is)) put(o, t);
    for (const [t, all] of Object.entries(this.adds)) for (const o of all) put(o, t);
    return back;
  }

  /** The words that are only other names of [tag]. */
  names(tag) {
    return this.none ? [] : this.saidBy(tag).filter((t) => t !== tag && this.name(t) === tag);
  }

  /** What a post with [tags] shows: each by its real name, then what those add.
   *  [from]: what's there because of another → that one. [words]: what was
   *  really said, for a tag that's there by another name. */
  shown(tags) {
    const all = new Set(tags.map((t) => this.name(t))), from = Object.create(null), words = Object.create(null);
    for (const t of tags) (words[this.name(t)] ??= []).push(t);
    for (const n in words) if (words[n].length === 1 && words[n][0] === n) delete words[n];
    for (const t of tags) for (const o of this.says(t)) if (!of(this.is, o) && !all.has(o)) { all.add(o); from[o] = this.name(t); }
    return { tags: [...all], from, words };
  }
}

/** The links as they are now. */
export async function links(db) {
  const row = await db.prepare("SELECT v FROM state WHERE k = 'links'").bind().first();
  return new Links(row ? JSON.parse(row.v) : {});
}

/** After one was made or taken back. */
async function packAgain(db) {
  const { results } = await db.prepare("SELECT kind, tag, other FROM links WHERE undone_at IS NULL ORDER BY id").bind().all();
  await db.prepare("INSERT INTO state (k, v) VALUES ('links', ?1) ON CONFLICT (k) DO UPDATE SET v = excluded.v").bind(JSON.stringify(compile(results))).run();
}

/** [tag] is/adds/finds [other], says [by]. What's wrong with that, or nothing. */
export async function link(db, { kind, tag, other, by, now }) {
  const l = await links(db);
  other = l.name(other);
  if (tag === other) return "That's the same tag";
  if (kind === "is" && of(l.is, tag)) return "It's another name already";
  if (kind === "finds" ? of(l.finds, tag)?.includes(other) : l.says(tag).includes(other)) return "They're linked already";
  if (kind !== "finds" && l.says(other).includes(tag)) return "They're linked the other way around";
  await db.prepare("INSERT INTO links (kind, tag, other, by, at) VALUES (?1, ?2, ?3, ?4, ?5)").bind(kind, tag, other, by, now).run();
  await packAgain(db);
}

/** Taken back: one link ([id]), or all that [did] made. */
export async function unlink(db, { id, did, by, now }) {
  const what = did ? ["by = ?3", did] : ["id = ?3", id];
  const { meta } = await db.prepare(`UPDATE links SET undone_at = ?1, undone_by = ?2 WHERE undone_at IS NULL AND ${what[0]}`).bind(now, by, what[1]).run();
  if (meta.changes) await packAgain(db);
  return meta.changes;
}
