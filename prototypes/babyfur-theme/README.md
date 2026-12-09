# Babyfur theme prototype (experimental)

A look-only mockup of a possible "babyfur" theme for Stellar: solid pastel
colors, big scribbly doodle stars, chunky stitched-plush and glossy-plastic
toy buttons, and toy objects in place of icons. Nothing in the app uses this;
it lives only on this branch.

The previews are HTML/SVG mockups rendered with Playwright, not the running
app. `previews/` holds the images: Hub, a Profile, a post with the shortcut
wheel open, and all three side by side.

Shortcut wheel toys (same slots as the app's wheel, clockwise from the top):
Like = plush heart, Send = toy plane, Repost = teether ring with arrow nubs,
Quote = ABC blocks with quote marks, Download = sand pail, Block = stop-sign
rattle, Bookmark = toy chest with a ribbon, GIF = toy TV.

Re-render: `node render.js` (needs Playwright with Chromium).
Fonts: Fredoka (SIL Open Font License).
