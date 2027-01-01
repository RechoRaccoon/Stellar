# Stellar Custom Lexicons

Stellar adds a few custom record collections on top of AT Protocol:
profile style, profile feeds, custom emoji, and the
posts made in it. This doc
lists them exactly: what each record holds, and how to read and write
it through the account's PDS.

- **App developers:** read these collections from any account's PDS
  and render them. No Stellar code, account, or permission is needed
  to read.
- **Agents acting for a user:** sign in as the user and read, write,
  or delete them through the standard `com.atproto.repo.*`
  endpoints. No Stellar client is needed.

## Principles

- **Public records.** Every collection here is plain, unencrypted, on
  the account's own PDS. Anyone can read them with
  `com.atproto.repo.getRecord` or `com.atproto.repo.listRecords`, no
  sign-in. Only the owner can write or delete.
- **Custom lexicons, no published schema.** Writes use
  `com.atproto.repo.putRecord` with `"validate": false`. The one
  exception is emoji creation, which uses
  `com.atproto.repo.createRecord` (no validate flag sent) and lets
  the PDS assign the key.
- **Every record carries `"$type"` set to its collection name.**
- **Absence means default.** No "off" flag. Delete a record to remove
  that customization. No style record means a default profile.
- **Stellar-only rendering.** Other Bluesky apps ignore these
  records. Nothing here changes the account's posts, profile, or
  appearance outside Stellar.
- **Timestamps are ISO 8601 UTC strings**, for example
  `2026-10-22T16:00:00.000Z`.

## Collections at a glance

| Collection | Purpose | One record per |
|---|---|---|
| `com.rechoraccoon.stellar.profile` | Profile style: icon shape, effect, color, video banner/icon, status | Account (single record, key `self`) |
| `com.rechoraccoon.stellar.home` | The feeds on a profile, and how everything on it is arranged | Feed (plus one `settings` record) |
| `com.rechoraccoon.stellar.folder` | Public bookmark folders, until 3.1.1 (folders are private now) | Folder |
| `blue.moji.collection.item` | Custom emoji (Bluemoji, from Stellar 2.14): alias, picture, plus Stellar's `hash`/`folder` | Emoji (key: its alias) |
| `com.rechoraccoon.stellar.emoji` | Custom emoji from before 2.14: still read and shown, converted to Bluemoji on request | Emoji |
| `com.rechoraccoon.stellar.emojiLayout` | Emoji library arrangement: All order, folder order, per-folder order | Account (single record, key `self`) |
| `com.rechoraccoon.stellar.post` | Marks a post as made in Stellar, with the tags its author put on it | Post (key: the post's own record key) |
| `com.rechoraccoon.stellar.blog` | Marks a blog as made in Stellar, with its title and tags | Blog (key: the document's own record key) |
| `com.rechoraccoon.stellar.theme` | A theme somebody published, with its pictures and font | Theme |
| `com.rechoraccoon.stellar.declaration` | Says the account uses Stellar | Account (single record, key `self`) |

---

## 1. Profile style — `com.rechoraccoon.stellar.profile`

One record per account, always at record key `self`. It sets the
profile page look in Stellar: icon shape, an effect when the profile
opens, a profile color, a video instead of the banner, a video
instead of the profile picture, and a temporary status bubble.

### Fields

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.profile"`. |
| `iconShape` | string | `"circle"` (default) or `"square"`. |
| `effect` | string | Effect on profile open. One of the ids below; `"none"` (default) means no effect. Unknown ids read as `"none"`. |
| `styleVersion` | number | Always written as `2`. (Version 1 records: `effect: "confetti"` meant nothing picked, and still reads as `"none"`.) |
| `colors` | array of 2 strings | The account's **one** profile color, `"#RRGGBB"`, written twice: `["#RRGGBB", "#RRGGBB"]`. **Only the first entry is used**; the second is legacy. Write both with the same value. Entries must be exactly 6 hex digits; 8-digit/alpha forms are ignored on read. Omitted means the color comes from the banner and profile picture. |
| `bannerVideo` | blob | Video shown in place of the banner picture. See "Video blobs" below. |
| `iconVideo` | blob | Video shown in place of the profile picture on the profile page. Same blob shape. |
| `bannerStill` | blob | Optional. A small still (PNG) of `bannerVideo`'s first frame, shown until the video draws. Only for Stellar; the account's Bluesky banner is never changed for it. |
| `iconStill` | blob | Optional. The same for `iconVideo`. |
| `status` | object | Temporary status, shown in a bubble by the profile picture. See "Status" below. |
| `updatedAt` | string | ISO 8601, set on every save. |

Stellar writes `iconShape`, `effect`, `styleVersion`, and `updatedAt`
on every save; `colors`, `bannerVideo`, `iconVideo`, and `status`
only when set. **When everything is back to default, the record is
deleted entirely.** No record is the default state.

### Profile effect options

| Id | Shown as |
|---|---|
| `none` | None (default) |
| `confetti` | Confetti |
| `balloons` | Balloons |
| `snow` | Snow |
| `fireworks` | Fireworks |
| `bats` | Bats |
| `hearts` | Hearts |
| `rain` | Rain |
| `bubbles` | Bubbles |
| `paws` | Paw Prints |
| `starshower` | Shooting Stars |

### Video blobs (banner and icon)

The video is uploaded to the account's own PDS first
(`com.atproto.repo.uploadBlob`), then referenced from the record as a
standard AT Protocol blob object:

```json
"bannerVideo": {
  "$type": "blob",
  "ref": { "$link": "bafkrei…" },
  "mimeType": "video/mp4",
  "size": 1234567
}
```

- `ref.$link` is the blob's CID from the upload response; `mimeType`
  and `size` are copied from it too.
- Maximum size: **50 MB** (the app refuses larger). The app resizes
  to at most 1080p and strips personal metadata before uploading;
  writers should do the same.
- Playback is muted and looping, straight from the blob.

### Status

```json
"status": {
  "text": "Streaming tonight!",
  "createdAt": "2026-10-22T16:00:00.000Z",
  "expiresAt": "2026-10-23T16:00:00.000Z",
  "emoji": [
    { "at": 10, "did": "did:plc:…", "cid": "bafkrei…", "name": "wave", "animated": true }
  ]
}
```

- `text`: required, **max 300 characters** (longer is cut off on read).
- `createdAt`: ISO 8601 (set to now if left blank when the app saves).
- `expiresAt`: optional ISO 8601. Past expiry hides the status in
  every Stellar client, even if the record still holds it. Omitted
  means it stays until changed.
- `emoji`: optional list of custom emoji in the text. Each entry:
  `at` (character index in `text` where the emoji sits; it stands on
  an invisible marker, see §4), `did` (library owner), `cid`
  (picture blob CID, from its `com.rechoraccoon.stellar.emoji`
  record), `name` (may be empty), `animated` (only when true,
  meaning the picture is a GIF).

### Example: a complete profile style record

```json
{
  "$type": "com.rechoraccoon.stellar.profile",
  "iconShape": "square",
  "effect": "paws",
  "styleVersion": 2,
  "colors": ["#AB351E", "#AB351E"],
  "bannerVideo": {
    "$type": "blob",
    "ref": { "$link": "bafkreiexamplebanner…" },
    "mimeType": "video/mp4",
    "size": 4211330
  },
  "status": {
    "text": "Live in five!",
    "createdAt": "2026-10-22T16:00:00.000Z",
    "expiresAt": "2026-10-22T20:00:00.000Z"
  },
  "updatedAt": "2026-10-22T16:00:00.000Z"
}
```

Written to: `at://<did>/com.rechoraccoon.stellar.profile/self`

---

## 2. Profile feeds — `com.rechoraccoon.stellar.home`

What an account puts on its profile: the feeds it made for it (v3 shows
them as stacks, v2 as the rows of a Home tab), and how all of it is
arranged.

- Each feed is **one record**. The record key **is the feed's id** (the
  app makes keys like `hm4k2x9ab`: `h` and the time in base 36; any
  unique key works).
- One more record, at key **`settings`**, is about the profile as a
  whole.
- **Only what everyone may see is here.** A feed its owner has hidden has
  no record: it's moved to their private space, and back when it's
  shown again. The feeds on someone's homescreen are never here either.

### Feed record

Only what's set is written.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.home"`. |
| `name` | string | Its name. |
| `sources` | array | What posts come from. See "Sources" below. |
| `shows` | string[] | The kinds of posts in it: `text`, `images`, `tallVideos`, `wideVideos`, `polls`, `quotes`, `reposts`, and `blogs`, `reviews`, `livestreams` of the same accounts. |
| `sort` | string? | `oldest`, `likes`, `reposts` or `replies` (most first). Absent: newest first. |
| `style` | string? | v2's row only: `square`, `tiktok` (tall cards), `youtube` (wide cards) or `avatars` (only the accounts' pictures). Absent: each post its own shape. In v3, `profiles`: a Profile Stack, the accounts in its sources themselves and not their posts, in that order. |
| `rows` | number? | v2's row only: how many deep, 2 or 3. |
| `hideWhenEmpty` | boolean? | `true`: left out while there's nothing in it. |
| `createdAt` | string | ISO 8601. |

### Sources

Each source is `{ "kind": …, "value": …, "label": … }` (`label` is what
it's called, left out when there's none):

| `kind` | `value` is | Shows |
|---|---|---|
| `list` | A Bluesky list's `at://` URI | Posts from that list |
| `account` | An account's DID (`did:plc:…`) | That account's posts |
| `hashtag` | A hashtag without the `#` | Posts with that hashtag |
| `tag` | A tag search | Posts with those tags (§6), as Search finds them |
| `search` | Tags and accounts together, a space between them: `wolf -cat ~dog user:did:plc:…`. `-` leaves out, one of the `~` is enough, two accounts without a mark mean either | The posts that fit. (What fits one of the kinds above is written as that.) |
| `publicFolder` | `"<owner did>/<folder id>"` | That public folder's posts (§3). Until 3.1.1: its record goes away once its owner updates. |
| `e621` | An e621 search (`red_panda rating:s`), or `id:<number>` for one post | What e621 finds for it. Shown without an account where e621 allows that; leave out what it doesn't. |

A private folder can't be a source here: nobody else could read it.

### Settings record (key `settings`)

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.home"`. |
| `order` | string[]? | Everything on the profile, first to last: the ids of its feeds, and its own kinds of things by name (`posts`, `reposts`, `likes`, `blogs`, `reviews`, `backlog`, `vods`, `music_history`, `lists_feeds`). What isn't named comes after the last of its feeds and kinds, above any dividers at the very end. A divider's `id` is its place too. |
| `dividers` | `{ "id", "name" }`[]? | Bands in the profile's color, from edge to edge, with their name in the middle (it can be empty). What comes after one in `order` starts on a new line under it. Since 3.1.1. |
| `hidden` | string[]? | Those of its own kinds that aren't shown. `posts`, `reposts` and `likes` always are. (What's in them belongs to other apps and stays where it is.) |
| `headerAlign` | number? | v2's row names: `1` center, `2` right. |
| `dividerHeaders` | boolean? | v2: small names between lines. |
| `headerLines` | boolean? | v2: lines beside a big name. |
| `createdAt` | string | ISO 8601. |

### Examples

```json
{
  "$type": "com.rechoraccoon.stellar.home",
  "name": "Shorts",
  "sources": [{ "kind": "publicFolder", "value": "did:plc:your…/folderid1", "label": "Shorts" }],
  "shows": ["tallVideos"],
  "sort": "likes",
  "createdAt": "2026-12-22T16:00:00.000Z"
}
```

```json
{
  "$type": "com.rechoraccoon.stellar.home",
  "order": ["posts", "hm4k2x9ab", "reviews", "reposts", "likes"],
  "hidden": ["backlog"],
  "createdAt": "2026-12-22T16:00:00.000Z"
}
```

### Until 2.14

Feeds were written as a `position` (their place, 0 first) and a `spec`:
the whole feed as JSON inside a string, with a boolean for each kind of
post. Read those too; the app writes one the new way when it's next
changed. Versions before 3.0 can't read the new ones.

---

## 3. Public folders — `com.rechoraccoon.stellar.folder`

**Not written anymore.** Since 3.1.1 every folder is private. The app
moves an account's own ones into its private folders the next time it's
opened there, and deletes each record once its posts are in the account's
private space. Accounts that haven't updated can still have them:

- One record per folder; the record key **is the folder's id**.

### Fields

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.folder"`. |
| `name` | string | The folder's name (read as "Folder" if blank). |
| `posts` | array of strings | Posts in the folder, as `at://` URIs, newest first. **Max 1000** (the app writes at most that many; non-`at://` entries are ignored on read). |
| `cover` | string | Optional. Cover picture as an `https://` URL (a post's public thumbnail). Only `https://` URLs are written or read, never a device file. Omitted when there is none. |
| `layout` | string | How the folder opens: `"grid"` (default), `"vertical"` (tall 9:16 tiles), `"horizontal"` (wide 16:9 videos with text). Only written when not `"grid"`. |
| `createdAt` | string | ISO 8601. |
| `updatedAt` | string | ISO 8601. Folders list newest-updated first. |

### Example

```json
{
  "$type": "com.rechoraccoon.stellar.folder",
  "name": "VR Pictures",
  "posts": [
    "at://did:plc:…/app.bsky.feed.post/3l…",
    "at://did:plc:…/app.bsky.feed.post/3l…"
  ],
  "cover": "https://cdn.bsky.app/img/feed_thumbnail/plain/did:plc:…/bafkrei…@jpeg",
  "layout": "vertical",
  "createdAt": "2026-10-01T12:00:00.000Z",
  "updatedAt": "2026-10-22T16:00:00.000Z"
}
```

Written to: `at://<did>/com.rechoraccoon.stellar.folder/<folder id>`

---

## 4. Custom emoji — `com.rechoraccoon.stellar.emoji`

> **From Stellar 2.14, new emoji are Bluemoji** (`blue.moji.collection.item`,
> the format Moji.blue uses), so other AT Protocol apps can show them.
> Record key: the alias (lowercase; punycode with `xn--` when it isn't
> ASCII). `name` is `":alias:"`, the picture is under
> `formats` (`png_128` / `gif_128` / `webp_128`, and `original`), and
> Stellar adds `hash` (the picture's FNV-1a hash, as below) and an
> optional `folder`. In posts and messages an emoji is its `:alias:`
> text with a `blue.moji.richtext.facet` over it. The records below are
> the older format: Stellar still reads and shows them (and the old
> facet), and the emoji menu offers once a session to convert them, which
> writes the Bluemoji record and then deletes the old one.

One record per emoji in the account's library, on the owner's PDS.
The library is public: anyone can read it, and the emoji work on
every device. Records are not encrypted.

- The record key is **assigned by the PDS at creation**
  (`createRecord`, below). Keys are timestamps, so key order is the
  order emoji were added.
- The same picture is the same emoji everywhere: the record carries
  a hash of the picture, and the app matches on it. Uploading the
  same picture twice makes no second emoji. Deleting the local copy
  deletes the record.

### Fields

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.emoji"`. |
| `name` | string | Display name (read as `"emoji"` if blank). |
| `image` | blob | Picture, as a standard blob object (see §1 "Video blobs" for the shape). `image/png`, or `image/gif` or animated `image/webp` for an animated emoji. |
| `hash` | string | FNV-1a 64-bit hash of the picture bytes, 16 lowercase hex characters, zero-padded left. This is the emoji's identity for syncing. |
| `folder` | string | Optional. Folder the emoji sits in, by the folder's **name** (not an id). Omitted when only in All. |
| `createdAt` | string | ISO 8601. |

There is **no `animated` field on the record**. Animation is read
from the picture: `image.mimeType == "image/gif"` or animated
`image/webp`. `animated: true` appears only where something
*points at* the emoji (a status's `emoji` list, a post or DM
facet), and only when the picture is animated.


### How the library is arranged — `com.rechoraccoon.stellar.emojiLayout`

One record per account, key `self`, on the owner's PDS. It says how
the library is arranged: the order of All, the order of the folders,
and the order inside each folder, plus which emoji sit in which
folders. The pictures themselves are still the per-emoji records
above (the "All" database); this record only says where each one
sits. It is keyed by picture hash, not emoji id, because ids differ
between devices and hashes don't.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.emojiLayout"`. |
| `data` | string | The arrangement as JSON text (not a nested object): `{"all": ["<hash>", …], "folders": [{"name": "<folder>", "emoji": ["<hash>", …]}, …]}`. An emoji can appear in any number of folders. |
| `updatedAt` | string | ISO 8601. |

Written to: `at://<did>/com.rechoraccoon.stellar.emojiLayout/self`

How sync treats it:

- No layout saved yet: this device's arrangement becomes the saved one.
- First time a device meets a saved layout: the two are merged, so
  nothing is lost (folders and folder membership from both sides).
- After that, whichever side changed since the last sync wins: a
  layout changed on another device is taken; a layout changed here
  is uploaded.
- When a layout exists, it decides the folders. A per-emoji record's
  `folder` field is only read for libraries that have no layout yet.
- Folders match by name. A local folder with no match is reused for
  a layout folder with no match (a rename); any folder still left
  over is deleted, and its emoji stay in All.
- Deleting an emoji from a folder only takes it out of that folder.
  Deleting a folder keeps its emoji in All. Only deleting from All
  deletes the emoji everywhere, including other devices (its record
  goes, and sync removes it from devices that still have it).

### Creating one

1. Upload the picture with `POST /xrpc/com.atproto.repo.uploadBlob`:
   `image/png`, or `image/gif` or animated `image/webp` for an
   animated emoji. Keep the returned blob object.
2. Compute the hash: FNV-1a 64-bit over the picture bytes (offset
   basis `0xcbf29ce484222325`, prime `0x100000001b3`), rendered as
   16 lowercase hex characters, zero-padded left.
3. Create the record with `POST /xrpc/com.atproto.repo.createRecord`,
   body: `{ "repo": "<did>", "collection":
   "com.rechoraccoon.stellar.emoji", "record": { … } }`. The PDS
   assigns the key. The response URI's last segment is the record
   key, and the blob CID from step 1 is the picture's CID.
4. Folder: pass the folder's name as `folder` to put the emoji in a
   folder, or leave it out for All only.

### Example

```json
{
  "$type": "com.rechoraccoon.stellar.emoji",
  "name": "wave",
  "image": {
    "$type": "blob",
    "ref": { "$link": "bafkrei…" },
    "mimeType": "image/png",
    "size": 12345
  },
  "hash": "0123456789abcdef",
  "folder": "Reactions",
  "createdAt": "2026-10-24T12:00:00.000Z"
}
```

Written to: `at://<did>/com.rechoraccoon.stellar.emoji/<key assigned by the PDS>`

### Using one

Emoji sit in text as an invisible marker (U+2060 WORD JOINER) where
the emoji goes, plus a pointer saying which emoji it is:

- **In a status**: the text carries the marker, and the status's
  `emoji` list points at it: `at` (character index of the marker),
  `did` (library owner), `cid` (picture blob CID), `name`,
  `animated` (only when the picture is animated: GIF or animated WebP).
- **In a post or comment**: the text carries the marker, and the
  post's facets carry one facet of type
  `com.rechoraccoon.stellar.richtext.facet#emoji` over it (UTF-8 byte
  offsets), with `did`, `rkey`, `cid`, `name` (and `animated` when the picture is animated). The `app.bsky.richtext.facet` features union is open, so a
  PDS accepts a post facet with this custom `$type`. Stellar draws
  the picture there; other apps show the post without the emoji
  pictures.
- **In a DM**: the same marker, same facet type and fields. If the
  chat service refuses the facets, the message goes as `":name:"`
  text instead.
- **Reading anyone's library**: `listRecords` on their PDS, no
  sign-in needed. Records come back newest first; sort by key for
  add order.
- **Deleting**: `deleteRecord` on the collection and key. (The app's
  sync also deletes the record when the emoji leaves the owner's
  device library.)

### Common mistakes

- **Re-uploading the same picture to "make" an emoji that already
  exists.** The hash matches, so the app treats it as the same
  emoji. Check the library first.
- **Using a folder id for `folder`.** It is the folder's name.
- **Expecting an `animated` field on the record.** There isn't one;
  animation is read from the picture's mimeType (`image/gif` or
  animated `image/webp`).
- **Writing the record with a hand-picked key via `putRecord`.** The
  app creates with `createRecord` and lets the PDS assign a
  timestamp key; keys double as the library order.

---

## 5. Posts — `com.rechoraccoon.stellar.post`

One for every post made in Stellar (not replies in its comments, nor posts
made before 3.0). It says where the post was made and what it is, in its
author's own words, for feeds and an appview to read. The tags are picked on
the Tags page, which comes before posting anything. With media it asks for
five, otherwise there may be none. (They aren't
Bluesky's hashtags. What everyone else says is in a post is in section 6.)

- **Key:** the post's own. The record for
  `at://did:…/app.bsky.feed.post/3mabc` is
  `at://did:…/com.rechoraccoon.stellar.post/3mabc`, so either is found
  from the other without a search, and a post never has two.
- **It follows the post.** Deleting the post deletes it, and editing the
  post keeps it. If another app deleted the post, the record can be left
  behind: ignore one whose post is gone.
- In a thread each post has one. The tags are on those with media, or
  on all of them if none has any.
- **Stellar's users** are the accounts with any `com.rechoraccoon.stellar.*`
  record; there's no separate record for that.

### Fields

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.post"`. |
| `post` | string (at-uri) | The post. Always one by the same account; ignore a record where it isn't. |
| `tags` | array of strings | Optional: left out when there are none. At most 32. **Every one is equal**: there are no kinds, no main one, and the order means nothing. |
| `createdAt` | string | ISO 8601. |

A tag is 1 to 64 characters: lowercase letters (of any script), digits,
`_` and `-`, with `_` for a space and no `#`. Everyone
makes up their own: Stellar offers none. The categories someone keeps them
in on its Tags page are only for them, and are never written.

The labels on that page (Suggestive, Nudity, Adult, Graphic Media) aren't
tags. They're Bluesky's own self-labels, in the post itself.

### Example

```json
{
  "$type": "com.rechoraccoon.stellar.post",
  "post": "at://did:plc:example/app.bsky.feed.post/3mabcdefghi2x",
  "tags": ["furry", "fursuit"],
  "createdAt": "2026-12-22T19:00:00.000Z"
}
```

### Blogs

A blog made in Stellar is a `site.standard.document`
([standard.site](https://standard.site)). Its tags are
in that document's own `tags`, an optional array of strings, written the same
way but at most 50 characters each. Its labels are its self-labels, in
`labels`. The ones made in Stellar are those whose `content.$type` is
`com.rechoraccoon.stellar.blog.content`. An older `pub.leaflet.document` that's
edited in Stellar keeps its tags in its own `tags` as well.

### For a feed

Follow the collection on the firehose or Jetstream
(`wantedCollections=com.rechoraccoon.stellar.post`), and keep `post` under
each of its `tags`. A create or an update carries the whole list; a delete
takes the post out of all of them.

---

## 6. Everyone's tags — `com.rechoraccoon.stellar.tags` and `.aiTags`

What people say is in a post, whoever's post it is. Each record says only
what its own account thinks. Added up, they make a post's tags.

A tag here is 1 to 64 characters, lowercase, with `_` for a space. Any other
sign is fine (`male/male`, `name_(artist)`) but `|`, `"` and `\`, and it
doesn't start with `-`, `~`, `@`, `ai:` or `user:`, which a search reads as
something else.

### By hand: `com.rechoraccoon.stellar.tags`

One record for each post you said something of.

- **Key:** the post's author and its own key, `did:plc:example_3mabcdefghi2x`,
  so there's one a post, and a deleted one still says which it was. Ignore a
  record whose `post` isn't its key's.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.tags"`. |
| `post` | string (at-uri) | The post, anyone's. |
| `add` | array of strings | Optional. Tags you put on it. |
| `up` | array of strings | Optional. Tags of others you agree with. |
| `down` | array of strings | Optional. Tags of others that are wrong. |
| `many` | array of strings | Optional. Those of the tags above that were said of many posts at once. |
| `createdAt` | string | ISO 8601. |

A tag is in one of the first three lists at most. With nothing left to say, the
record is deleted.

```json
{
  "$type": "com.rechoraccoon.stellar.tags",
  "post": "at://did:plc:example/app.bsky.feed.post/3mabcdefghi2x",
  "add": ["red_panda"],
  "down": ["fox"],
  "createdAt": "2026-12-23T22:00:00.000Z"
}
```

### By an AI: `com.rechoraccoon.stellar.aiTags`

What an AI on someone's device found, in up to 100 posts at once, liked or
only viewed. **Never a public record:** it would tell everyone what its owner
looked at. Stellar writes it into a permissioned Space only that account can
read, `at:space/<did>/com.rechoraccoon.stellar.private/tags`, and hands the
same posts and tags to its AppView (`POST /mod/aiTags`, signed), which counts
them without writing down who sent them. An account without Spaces has no AI
tags. The key is a timestamp.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.aiTags"`. |
| `tagger` | string | Which AI, with its version. |
| `posts` | array | `{ "uri": at-uri, "tags": [strings, surest first] }` each. |
| `createdAt` | string | ISO 8601. |

### Adding them up

Stellar's AppView does it once a day (`appview/src/tags.js`):

- A tag is there as soon as someone adds it. Every vote is one point, whoever's:
  adding a tag is one for it (the author's own, §5, too), agreeing is one, and
  disagreeing is one against. An AI's is none. A tag with more against it than for
  it leaves the search, and is still under the post, to be voted back.
- Trusted taggers, admins and the owner approve or remove a tag instead
  (`POST /mod/judge`, in the AppView only). An approved one isn't voted on any
  more, and a removed one stays off, whoever adds it. An admin's or the owner's
  decision can only be changed by one of them.
- A tag one of them adds is approved as soon as it's counted, unless that tag
  was already removed. The same holds for tags they already added: the AppView
  walks those posts a few at a time on each rollup (`approveStaffTags`).
- What an account says is counted once it's a week old, by when it was really
  made (the first entry in PLC's log; for a did:web, when Stellar first saw it).
  Until then it waits (`born.js`).
- `/tagged` says how each tag stands: `votes` (for and against), `low` (voted
  out of the search), `approved` and `removed`.
- `GET /posts?tag=a&tag=b|c&not=d&by=did` finds posts, newest first;
  `GET /tagged?uri=` gives a post's tags; `GET /tags?q=` the ones in use.
- What only an AI found is kept apart (`~tag` in the packed rows) until a person
  adds or agrees with it. `/posts`, `/tag` and the numbers in `/tagged` leave it
  out unless `ai=1` is asked for. `/tagged` always has it, last, and names it in
  `ai`; `/tags` says how many more posts it would be, also in `ai`.

### Linked tags

Trusted taggers, admins and the owner link tags, in the AppView only (`links.js`):
another name (`is`), what a tag also adds (`adds`), and words that only suggest
it (`finds`). Records are never rewritten for them: links are looked at when a
question is answered, so undoing one leaves everything as it was. `GET /tag?tag=`
gives a tag's links. In `/tagged`, `from` says which tag added one, and `words`
what was really said: vote on those.

### Pace

There's no limit on how many posts anyone tags, only on how fast by hand: about
10 a minute, with room for bursts (`pace.js`). What's faster isn't lost, it's read
bit by bit later. Trusted taggers, admins and the owner have no pace.

---

## 7. Themes — `com.rechoraccoon.stellar.theme`

A theme for Stellar that its maker published, with all its files. The key is a
timestamp: publishing it again changes the same record. Whoever installs one
has a copy of their own.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.theme"`. |
| `name` | string | Up to 30 characters. |
| `fill`, `page`, `bar` | `{ "vivid", "light" }` | Optional. The shade a profile's color gets on buttons, pages and bars: in OKLCH its hue stays, and these are its chroma (1000: the most Stellar uses) and lightness, 0 to 1000. Left out: as Stellar has it. |
| `background` | blob | Optional. A picture or GIF behind every page. |
| `tiled` | boolean | Optional. The background is a pattern that repeats. |
| `strength` | integer | How much of the background shows over the page's color, 0 to 1000. |
| `icons` | array of strings | Optional. Which icons it has (the ids in `ThemeStore.SLOTS`), in the order they're in `iconSheet`. |
| `iconSheet` | blob | Optional. Those as one picture, 8 across, 144 by 144 pixels each. |
| `font` | blob | Optional. A .ttf or .otf file. |
| `fontName` | string | Optional. |
| `preview` | `{ "background", "icons" }` | Optional. Small PNGs for its card in Browse Themes, made once as it's published. `background`: standing still, at most 320 pixels (of a pattern, how it repeats on a phone). `icons`: every one it has, 48 pixels each, with the dock's first (`home`, `chat`, `add`, `mail`, `person`), in that order. They're 12 across if there are more than 48, 8 if more than 12, or else 6 (or as many as there are); a last row that isn't full is in the middle. No profile color is in it: that's the viewer's. |
| `updatedAt` | string | ISO 8601. |

Stellar's AppView lists them (`GET /themes`, newest first), without the ones
its moderators took down. It has no files, only the ids of the previews.

---

## 8. Blogs — `com.rechoraccoon.stellar.blog`

One for every blog written in Stellar. The blog itself is a standard.site
document (`site.standard.document`), which any of its readers can show; this
says which of those are Stellar's, and what's in them.

- **Key:** the document's own, so either is found from the other.
- **It follows the blog:** editing the blog writes it again, deleting it
  deletes it. Blogs from before 3.0 have none until they're edited.

| Field | Type | Meaning |
|---|---|---|
| `$type` | string | Always `"com.rechoraccoon.stellar.blog"`. |
| `document` | string (at-uri) | The blog. Always one by the same account; ignore a record where it isn't. |
| `title` | string | The blog's title. |
| `tags` | array of strings | Optional. At most 32, written like a post's (§5). The document has them too, in its own `tags`. |
| `createdAt` | string | ISO 8601. |

Stellar's AppView keeps the address, title, time and tags of each, for a
search later. They aren't in the search for posts.

---

## 9. Integrating into your app

To render Stellar customization for an account:

1. **Profile style.** Fetch `com.rechoraccoon.stellar.profile/self`.
   No record means defaults (round icon, no effect, color from the
   banner and picture). Otherwise apply `iconShape`, `effect`, and
   `colors[0]`; substitute `bannerVideo` for the banner and
   `iconVideo` for the profile picture where present; show `status`
   while `expiresAt` is in the future (or unset). Unknown effect ids
   mean no effect.
2. **Profile feeds.** List `com.rechoraccoon.stellar.home` and put
   them in the order `settings` has (what it doesn't name comes
   after, by `position`, then by key). Leave out the kinds of things
   in its `hidden`. Read old records' `spec` too (§2).
3. **Public folders.** There's no need to: they're going away (§3).
4. **Custom emoji.** List `com.rechoraccoon.stellar.emoji` to build
   the library (key order is add order; `hash` dedupes identical
   pictures). To render emoji in text, replace each U+2060 marker
   with the picture from the facet or status entry pointing at it,
   resolved by `did` + `cid` (or `did` + `rkey`). Where a pointer
   can't resolve, drop the marker and show nothing, or fall back to
   `":name:"` text.
5. **Fallbacks.** Treat every unknown field, effect id, style, or
   layout value as default. Never fail a whole profile, row, or
   folder over one field you don't recognize.

## 10. Writing these records (for agents)

1. Authenticate as the account (an OAuth session with `transition:generic`, or any full session) and
   use its PDS's XRPC endpoints.
2. **Blobs first.** Upload any video or picture with
   `POST /xrpc/com.atproto.repo.uploadBlob`, then put the returned
   blob object (`{"$type":"blob","ref":{"$link":…},"mimeType":…,"size":…}`)
   into `bannerVideo`, `iconVideo`, or `image`.
3. **Emoji via `createRecord`.** Follow §4's four steps. The PDS
   assigns the key.
4. **Everything else via `putRecord` with `"validate": false`**,
   body: `{ "repo": "<did>", "collection": "<collection>", "rkey": "<key>", "record": { … } }`.
5. **Remove a customization by deleting its record**
   (`com.atproto.repo.deleteRecord`). Deleting the profile `self`
   record resets everything to default at once.
6. **To change one thing in the profile style, read the current
   record first** (`com.atproto.repo.getRecord`), modify it, and
   write the whole record back. `putRecord` replaces the record
   completely.

### Common mistakes

- **Forgetting `validate: false`.** The write fails; these are
  custom lexicons with no published schema on the PDS.
- **Writing a profile feed's old `spec`.** Write `sources` and
  `shows` (§2); a record with a `spec` is read as an old one.
- **Using `kind: "folder"` in a profile feed.** Private folders
  are dropped. Public ones are `publicFolder` with
  `"<folder owner's did>/<folder id>"`.
- **8-digit colors.** `colors` entries must be exactly `#RRGGBB`
  (6 hex digits) or they are ignored.
- **A `cover` that is not `https://`.** Ignored on read; the app
  never writes one (covers come from posts' public thumbnails).
- **Expecting other apps to show any of this.** Only Stellar reads
  these collections.

---

## 11. Declaration — `com.rechoraccoon.stellar.declaration`

Says this account uses Stellar. One per account, key `self`, written the first time the account signs in to Stellar and never changed after. The AppView counts these for Total Stellar Users. It holds nothing else: no device, app version or settings.

- `createdAt` (datetime): when the account first signed in to Stellar.
- `version` (string): the record's own version, `"1"`.

```json
{
  "$type": "com.rechoraccoon.stellar.declaration",
  "createdAt": "2026-12-31T07:40:00.000Z",
  "version": "1"
}
```

Stellar writes it at sign-in, and at the next start for accounts from before it existed (`util/StellarDeclaration.kt`); each device looks for it once per account. How many have Stellar open is not a record: see `appview/src/online.js`.

---

*Source of truth: Stellar's code — `util/ProfileStyles.kt`,
`util/ProfileHome.kt`, `util/PublicFolders.kt`, `util/LocalData.kt`
(`LocalFeed`), `util/EmojiCloud.kt`, and
`repository/BlueskyRepository.kt` (`saveProfileStyle` /
`parseProfileStyle`, `createEmojiRecord` / `listEmojiRecords`).*

