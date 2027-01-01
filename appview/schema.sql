-- Stellar's AppView: one small database (D1, SQLite). Written to fit the free
-- plan, where every row and every index entry written counts (100,000 a day),
-- so there are few indexes and nothing is kept that a record already says.
--
-- Never kept, on purpose: pictures, or links to pictures elsewhere. Popfeed
-- reviews can carry links to TMDB's, and those aren't ours to pass on. Of a
-- cover that a review keeps on Bluesky itself, only its id there is written.

-- What people review: one row for each work, however many reviews it has.
CREATE TABLE IF NOT EXISTS titles (
  id      INTEGER PRIMARY KEY,
  key     TEXT NOT NULL UNIQUE,      -- kind + its best id, or kind + name
  kind    TEXT NOT NULL,             -- movie, tv_show, video_game, album, book…
  title   TEXT NOT NULL,
  year    INTEGER,
  ids     TEXT NOT NULL DEFAULT '{}',-- {"imdbId":"tt…",…}, as reviewers wrote them
  reviews INTEGER NOT NULL DEFAULT 0,
  rated   INTEGER NOT NULL DEFAULT 0,-- how many of those gave a rating
  stars   INTEGER NOT NULL DEFAULT 0 -- all ratings (0-10) added up
);

-- Finding a title by any part of its words.
CREATE VIRTUAL TABLE IF NOT EXISTS titles_fts USING fts5(title, content='titles', content_rowid='id', tokenize="unicode61 remove_diacritics 2");
CREATE TRIGGER IF NOT EXISTS titles_named AFTER INSERT ON titles BEGIN
  INSERT INTO titles_fts(rowid, title) VALUES (new.id, new.title);
END;

CREATE TABLE IF NOT EXISTS reviews (
  title   INTEGER NOT NULL,
  did     TEXT NOT NULL,
  rkey    TEXT NOT NULL,
  rating  INTEGER,
  spoiler INTEGER NOT NULL DEFAULT 0,
  text    TEXT,
  at      INTEGER NOT NULL,          -- seconds
  PRIMARY KEY (did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS reviews_of ON reviews (title, at);
CREATE INDEX IF NOT EXISTS reviews_new ON reviews (at);

-- Which review has a title's cover (a picture in its author's own repo).
CREATE TABLE IF NOT EXISTS covers (title INTEGER PRIMARY KEY, did TEXT NOT NULL, rkey TEXT NOT NULL, cid TEXT NOT NULL);
-- (Without it, taking a deleted account's covers out reads all of them.)
CREATE INDEX IF NOT EXISTS covers_of ON covers (did, rkey);

-- A title's numbers follow its reviews by themselves.
CREATE TRIGGER IF NOT EXISTS review_in AFTER INSERT ON reviews BEGIN
  UPDATE titles SET reviews = reviews + 1, rated = rated + (new.rating IS NOT NULL), stars = stars + ifnull(new.rating, 0) WHERE id = new.title;
END;
CREATE TRIGGER IF NOT EXISTS review_out AFTER DELETE ON reviews BEGIN
  UPDATE titles SET reviews = reviews - 1, rated = rated - (old.rating IS NOT NULL), stars = stars - ifnull(old.rating, 0) WHERE id = old.title;
END;
CREATE TRIGGER IF NOT EXISTS review_changed AFTER UPDATE OF title, rating ON reviews WHEN old.title IS NOT new.title OR old.rating IS NOT new.rating BEGIN
  UPDATE titles SET reviews = reviews - 1, rated = rated - (old.rating IS NOT NULL), stars = stars - ifnull(old.rating, 0) WHERE id = old.title;
  UPDATE titles SET reviews = reviews + 1, rated = rated + (new.rating IS NOT NULL), stars = stars + ifnull(new.rating, 0) WHERE id = new.title;
END;

-- Accounts with any com.rechoraccoon.stellar.* record.
CREATE TABLE IF NOT EXISTS users (did TEXT PRIMARY KEY, since INTEGER NOT NULL) WITHOUT ROWID;

-- Whose profile icon isn't just round and still: only those who changed it.
-- video: the id of the moving one, which stays in its owner's own repo.
CREATE TABLE IF NOT EXISTS icons (did TEXT PRIMARY KEY, square INTEGER NOT NULL, video TEXT) WITHOUT ROWID;

-- Profile colors people picked (their profile record's colors[0], as 0xRRGGBB).
-- Asked for a page's posters at once (POST /colors), by key: never the table.
CREATE TABLE IF NOT EXISTS colors (did TEXT PRIMARY KEY, color INTEGER NOT NULL) WITHOUT ROWID;

-- Themes people published. look: what its card shows (records.js, themeRow);
-- the pictures stay in their owner's own repo.
CREATE TABLE IF NOT EXISTS themes (
  did TEXT NOT NULL, rkey TEXT NOT NULL, at INTEGER NOT NULL, name TEXT NOT NULL, look TEXT NOT NULL,
  PRIMARY KEY (did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS themes_new ON themes (at);

-- Blogs made in Stellar, with their tags (a list): for a search or a feed of
-- them later. They're in no search for posts.
CREATE TABLE IF NOT EXISTS blogs (
  did TEXT NOT NULL, rkey TEXT NOT NULL, at INTEGER NOT NULL, title TEXT NOT NULL, tags TEXT NOT NULL,
  PRIMARY KEY (did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS blogs_new ON blogs (at);

-- Posts made in Stellar.
CREATE TABLE IF NOT EXISTS posts (
  did TEXT NOT NULL, rkey TEXT NOT NULL, at INTEGER NOT NULL,
  PRIMARY KEY (did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS posts_new ON posts (at);

-- ── Tags (tags.js), added up through the day. ──

-- What people said that isn't added up yet: a record, or that it's gone (no v).
CREATE TABLE IF NOT EXISTS inbox (did TEXT NOT NULL, kind TEXT NOT NULL, rkey TEXT NOT NULL, v TEXT, PRIMARY KEY (did, kind, rkey)) WITHOUT ROWID;

-- Everyone who said something, and how their own tags did. good: still there; bad:
-- voted off; posts: how many they tagged; since: when the first of that came in
-- (by our clock); void: what they did to many posts at once before then isn't
-- counted; later: an admin said "not yet", ask again then.
-- (A number is never given to somebody else: what was said is kept by it.)
CREATE TABLE IF NOT EXISTS taggers (
  id INTEGER PRIMARY KEY AUTOINCREMENT, did TEXT NOT NULL UNIQUE, good INTEGER NOT NULL DEFAULT 0, bad INTEGER NOT NULL DEFAULT 0,
  posts INTEGER NOT NULL DEFAULT 0, since INTEGER, void INTEGER NOT NULL DEFAULT 0, later INTEGER NOT NULL DEFAULT 0
);
-- How many of someone's tags somebody else said too, or voted for.
CREATE TABLE IF NOT EXISTS agreed (tagger INTEGER NOT NULL, by INTEGER NOT NULL, n INTEGER NOT NULL, PRIMARY KEY (tagger, by)) WITHOUT ROWID;

-- Who tagged faster than anyone can by hand: their records are read bit by bit
-- instead (reader.js).
CREATE TABLE IF NOT EXISTS behind (did TEXT PRIMARY KEY) WITHOUT ROWID;
-- Until when what an AI found for someone would have taken it, at its own speed.
CREATE TABLE IF NOT EXISTS ai_pace (did TEXT PRIMARY KEY, until INTEGER NOT NULL) WITHOUT ROWID;

-- Tags that belong together (links.js), also those that were taken back. All that
-- count are in "state" too, in one row.
CREATE TABLE IF NOT EXISTS links (
  id INTEGER PRIMARY KEY, kind TEXT NOT NULL, tag TEXT NOT NULL, other TEXT NOT NULL,
  by TEXT NOT NULL, at INTEGER NOT NULL, undone_at INTEGER, undone_by TEXT
);
CREATE INDEX IF NOT EXISTS links_tag ON links (tag);
CREATE INDEX IF NOT EXISTS links_other ON links (other);

-- Each post that was tagged, by anyone. id: when it was made (tags.js); said: who
-- said what; tags: what that makes, or nothing when it's just what an AI found
-- (~tag: only an AI did).
CREATE TABLE IF NOT EXISTS tagged (id INTEGER PRIMARY KEY, did TEXT NOT NULL, rkey TEXT NOT NULL, said TEXT NOT NULL, tags TEXT NOT NULL, UNIQUE (did, rkey));

-- When an account was made (born.js).
CREATE TABLE IF NOT EXISTS born (did TEXT PRIMARY KEY, at INTEGER NOT NULL) WITHOUT ROWID;

-- What trusted taggers and admins decided about posts' tags. ok: 1 approved, 0
-- removed, nothing: taken back. Who it was is only for them to see.
CREATE TABLE IF NOT EXISTS decisions (
  id INTEGER PRIMARY KEY, did TEXT NOT NULL, rkey TEXT NOT NULL, tag TEXT NOT NULL,
  ok INTEGER, by TEXT NOT NULL, admin INTEGER NOT NULL, at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS decisions_on ON decisions (did, rkey);

-- What was said of a post that was kept without its address (tags.js). The next
-- update that sees that post again puts it back in "tagged" and drops this row.
-- h can only be worked out from the post's address.
CREATE TABLE IF NOT EXISTS apart (h TEXT PRIMARY KEY, said TEXT NOT NULL, tags TEXT NOT NULL) WITHOUT ROWID;

-- A 64th of all tags, and their posts of three months: {tag: ids}. (How: tags.js.)
CREATE TABLE IF NOT EXISTS packed (k INTEGER PRIMARY KEY, posts TEXT NOT NULL);

-- Tags by their first two letters, most used first: [[tag, posts, and how
-- many more only an AI found it in],…].
CREATE TABLE IF NOT EXISTS names (start TEXT PRIMARY KEY, tags TEXT NOT NULL) WITHOUT ROWID;

-- Where the firehose was left, and other single values.
CREATE TABLE IF NOT EXISTS state (k TEXT PRIMARY KEY, v TEXT NOT NULL) WITHOUT ROWID;

-- Accounts whose older records still have to be read, a few at a time.
CREATE TABLE IF NOT EXISTS todo (
  did TEXT NOT NULL, coll TEXT NOT NULL, cursor TEXT NOT NULL DEFAULT '', tries INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (did, coll)
) WITHOUT ROWID;

-- ── Moderation (mod.js). Times are in seconds. ──

-- Who helps, besides the owner (OWNER_DID, a secret on Cloudflare). joined_at: when
-- they said yes; until then they're only invited, and can do nothing.
CREATE TABLE IF NOT EXISTS roles (
  did TEXT PRIMARY KEY, role TEXT NOT NULL, invited_at INTEGER NOT NULL, joined_at INTEGER,
  -- How their tags did when they were last looked at.
  good INTEGER NOT NULL DEFAULT 0, bad INTEGER NOT NULL DEFAULT 0
) WITHOUT ROWID;

-- What was done to an account. Never deleted: one that was undone says so.
-- "by" and "undone_by" are for admins' eyes only.
CREATE TABLE IF NOT EXISTS actions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  did TEXT NOT NULL,
  limits TEXT NOT NULL,              -- ["app","posting",…]
  reason TEXT NOT NULL,
  post TEXT,                         -- the posts it was for, one to a line, when there are any
  by TEXT NOT NULL,
  at INTEGER NOT NULL,
  until INTEGER,                     -- nothing: until it's undone
  undone_at INTEGER, undone_by TEXT, undone_why TEXT,
  agree INTEGER NOT NULL DEFAULT 0, disagree INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS actions_on ON actions (did);
CREATE INDEX IF NOT EXISTS actions_until ON actions (until) WHERE until IS NOT NULL;

-- "Do you agree with this moderation action?" Who voted how is never sent to
-- anyone but themselves.
CREATE TABLE IF NOT EXISTS verdicts (action INTEGER NOT NULL, did TEXT NOT NULL, agree INTEGER NOT NULL, PRIMARY KEY (action, did)) WITHOUT ROWID;
CREATE TRIGGER IF NOT EXISTS verdict_in AFTER INSERT ON verdicts BEGIN
  UPDATE actions SET agree = agree + new.agree, disagree = disagree + 1 - new.agree WHERE id = new.action;
END;
CREATE TRIGGER IF NOT EXISTS verdict_out AFTER DELETE ON verdicts BEGIN
  UPDATE actions SET agree = agree - old.agree, disagree = disagree - 1 + old.agree WHERE id = old.action;
END;
CREATE TRIGGER IF NOT EXISTS verdict_changed AFTER UPDATE OF agree ON verdicts WHEN old.agree IS NOT new.agree BEGIN
  UPDATE actions SET agree = agree + new.agree - old.agree, disagree = disagree + old.agree - new.agree WHERE id = new.action;
END;

CREATE TABLE IF NOT EXISTS appeals (
  id INTEGER PRIMARY KEY AUTOINCREMENT, action INTEGER NOT NULL, text TEXT NOT NULL, at INTEGER NOT NULL,
  decided_at INTEGER, decided_by TEXT, accepted INTEGER, answer TEXT
);
CREATE INDEX IF NOT EXISTS appeals_of ON appeals (action);
CREATE INDEX IF NOT EXISTS appeals_waiting ON appeals (id) WHERE decided_at IS NULL;

-- post: '' when it's about the account.
CREATE TABLE IF NOT EXISTS reports (
  id INTEGER PRIMARY KEY AUTOINCREMENT, did TEXT NOT NULL, post TEXT NOT NULL DEFAULT '', by TEXT NOT NULL, text TEXT NOT NULL, at INTEGER NOT NULL,
  done_at INTEGER, done_by TEXT, action INTEGER,
  UNIQUE (did, by, post)
);
CREATE INDEX IF NOT EXISTS reports_waiting ON reports (at) WHERE done_at IS NULL;
