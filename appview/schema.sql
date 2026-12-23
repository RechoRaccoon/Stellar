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

-- Posts made in Stellar.
CREATE TABLE IF NOT EXISTS posts (
  did TEXT NOT NULL, rkey TEXT NOT NULL, at INTEGER NOT NULL,
  PRIMARY KEY (did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS posts_new ON posts (at);

-- The tags people put on their posts. by_us: 1 added, -1 taken away with the
-- tag tool, 0 the author's own. An author's edit never undoes ours.
CREATE TABLE IF NOT EXISTS tags (
  tag TEXT NOT NULL, at INTEGER NOT NULL, did TEXT NOT NULL, rkey TEXT NOT NULL, by_us INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tag, at, did, rkey)
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS tags_of ON tags (did, rkey);

-- Where the firehose was left, and other single values.
CREATE TABLE IF NOT EXISTS state (k TEXT PRIMARY KEY, v TEXT NOT NULL) WITHOUT ROWID;

-- Accounts whose older records still have to be read, a few at a time.
CREATE TABLE IF NOT EXISTS todo (
  did TEXT NOT NULL, coll TEXT NOT NULL, cursor TEXT NOT NULL DEFAULT '', tries INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (did, coll)
) WITHOUT ROWID;
