// Babyfur theme prototype: hand-built SVG "toys" that stand in for icons and
// circle buttons, plus the scribbly doodle-star backgrounds. Every toy is a
// small 3D-looking object (glossy plastic or stitched plush) on a 120×120 box.

let __uid = 0;
const uid = p => `${p}${++__uid}`;

function hexToRgb(h) { h = h.replace('#', ''); return [0, 2, 4].map(i => parseInt(h.substr(i, 2), 16)); }
function rgbToHex(r) { return '#' + r.map(v => Math.max(0, Math.min(255, Math.round(v))).toString(16).padStart(2, '0')).join(''); }
function mix(a, b, t) { const A = hexToRgb(a), B = hexToRgb(b); return rgbToHex(A.map((v, i) => v + (B[i] - v) * t)); }
const light = (c, t) => mix(c, '#ffffff', t);
const dark = (c, t) => mix(c, '#4a2f5c', t);

const PLUM = '#5A4870';

// A glossy radial fill: bright top-left, base middle, deeper rim.
function gloss(id, c, cx = '35%', cy = '28%') {
  return `<radialGradient id="${id}" cx="${cx}" cy="${cy}" r="80%">
    <stop offset="0" stop-color="${light(c, .62)}"/><stop offset=".5" stop-color="${c}"/><stop offset="1" stop-color="${dark(c, .22)}"/></radialGradient>`;
}
function linear(id, c) {
  return `<linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${light(c, .45)}"/><stop offset="1" stop-color="${dark(c, .12)}"/></linearGradient>`;
}
function softShadowDefs(id) { return `<filter id="${id}" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="3.2"/></filter>`; }
function ground(fid, cx = 60, cy = 110, rx = 34, ry = 6) { return `<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" fill="${PLUM}" opacity=".22" filter="url(#${fid})"/>`; }
// The little face that makes a toy cute: shiny eyes, blush, smile.
function face(x, y, gap = 22, s = 1) {
  const e = (ex) => `<ellipse cx="${ex}" cy="${y}" rx="${4.2 * s}" ry="${5.2 * s}" fill="${PLUM}"/><circle cx="${ex + 1.4 * s}" cy="${y - 2 * s}" r="${1.6 * s}" fill="#fff"/>`;
  return `${e(x - gap / 2)}${e(x + gap / 2)}
    <ellipse cx="${x - gap / 2 - 6 * s}" cy="${y + 8 * s}" rx="${5 * s}" ry="${3 * s}" fill="#FF8FB8" opacity=".55"/>
    <ellipse cx="${x + gap / 2 + 6 * s}" cy="${y + 8 * s}" rx="${5 * s}" ry="${3 * s}" fill="#FF8FB8" opacity=".55"/>
    <path d="M${x - 4 * s} ${y + 6 * s} q${4 * s} ${4.5 * s} ${8 * s} 0" fill="none" stroke="${PLUM}" stroke-width="${2.2 * s}" stroke-linecap="round"/>`;
}
const stitch = (extra = '') => `fill="none" stroke="#fff" stroke-opacity=".85" stroke-width="2.2" stroke-dasharray="4 4" stroke-linecap="round" ${extra}`;
const shine = (cx, cy, rx, ry, rot = -30, o = .75) => `<ellipse cx="${cx}" cy="${cy}" rx="${rx}" ry="${ry}" transform="rotate(${rot} ${cx} ${cy})" fill="#fff" opacity="${o}"/>`;
const svg = (inner, vb = '0 0 120 120') => `<svg viewBox="${vb}" xmlns="http://www.w3.org/2000/svg" overflow="visible">${inner}</svg>`;

const TOYS = {
  // Like: a stitched plush heart with a face.
  heart(c = '#FF9EC4') {
    const g = uid('g'), f = uid('f');
    const d = 'M60 102 C 22 78, 8 52, 20 34 C 32 16, 54 20, 60 38 C 66 20, 88 16, 100 34 C 112 52, 98 78, 60 102 Z';
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 30, 5)}
      <path d="${d}" fill="url(#${g})"/>
      <path d="${d}" transform="translate(60 60) scale(.84) translate(-60 -58)" ${stitch()}/>
      ${shine(36, 38, 10, 6)}${face(60, 60, 24)}`);
  },
  // Send: a chunky toy airplane climbing up and to the right.
  plane(body = '#9FD3FF', wing = '#FFD36E') {
    const g = uid('g'), w = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, body)}${gloss(w, wing)}${softShadowDefs(f)}</defs>${ground(f, 58, 112, 34, 5)}
      <g transform="rotate(-18 60 60)">
        <path d="M22 46 L14 22 Q12 16 19 18 L36 42 Z" fill="url(#${w})"/>
        <ellipse cx="62" cy="40" rx="30" ry="9" fill="url(#${w})"/>
        <rect x="14" y="44" width="88" height="34" rx="17" fill="url(#${g})"/>
        <circle cx="102" cy="61" r="9" fill="#FF9EC4"/>
        <ellipse cx="108" cy="61" rx="3.5" ry="17" fill="${light('#FF9EC4', .3)}" opacity=".9"/>
        <ellipse cx="58" cy="76" rx="34" ry="11" fill="url(#${w})"/>
        <circle cx="48" cy="58" r="6" fill="#fff"/><circle cx="48" cy="58" r="4" fill="${light(body, .5)}"/>
        <circle cx="66" cy="58" r="6" fill="#fff"/><circle cx="66" cy="58" r="4" fill="${light(body, .5)}"/>
        ${shine(36, 50, 14, 3.5, 0, .7)}
        <path d="M18 64 H100" ${stitch('stroke-opacity=".6"')}/>
      </g>`);
  },
  // Repost: a teether ring whose two nubs are arrows chasing each other.
  ring(c = '#8EE3C0', nub = '#FFD36E') {
    const g = uid('g'), n = uid('g'), f = uid('f');
    const arrow = (a) => `<g transform="rotate(${a} 60 58)"><path d="M60 8 L77 20 L60 32 Z" fill="url(#${n})" stroke="url(#${n})" stroke-width="7" stroke-linejoin="round"/></g>`;
    return svg(`<defs>${gloss(g, c)}${gloss(n, nub)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 34, 5)}
      <path fill-rule="evenodd" fill="url(#${g})" d="M60 14 a44 44 0 1 0 0.01 0 Z M60 38 a20 20 0 1 1 -0.01 0 Z"/>
      <circle cx="60" cy="58" r="32" ${stitch()}/>
      ${arrow(0)}${arrow(180)}
      <path d="M28 40 a36 36 0 0 1 22 -20" fill="none" stroke="#fff" stroke-width="5" stroke-linecap="round" opacity=".75"/>`);
  },
  // Quote: stacked wooden ABC blocks with quote marks on them.
  blocks(a = '#FFB8D2', b = '#B9D9FF', c = '#FFE38A') {
    const f = uid('f');
    const cube = (x, y, s, col, glyph, glyph2) => {
      const h = s * .5;
      return `<g stroke-linejoin="round">
        <path d="M${x} ${y} l${s} ${-h} l${s} ${h} l${-s} ${h} Z" fill="${light(col, .35)}" stroke="${light(col, .35)}" stroke-width="5"/>
        <path d="M${x} ${y} l${s} ${h} v${s * 1.05} l${-s} ${-h} Z" fill="${col}" stroke="${col}" stroke-width="5"/>
        <path d="M${x + s} ${y + h} l${s} ${-h} v${s * 1.05} l${-s} ${h} Z" fill="${dark(col, .12)}" stroke="${dark(col, .12)}" stroke-width="5"/>
        <path d="M${x + 4} ${y + 6} l${s - 8} ${h - 4} v${s * 1.05 - 10} l${-(s - 8)} ${-(h - 4)} Z" ${stitch('stroke-width="1.8"')}/>
        <g transform="matrix(1 .5 0 1 ${x} ${y})"><text x="${s / 2}" y="${s * .82}" font-family="Fredoka" font-weight="700" font-size="${s * .8}" fill="#fff" text-anchor="middle">${glyph}</text></g>
        ${glyph2 ? `<g transform="matrix(1 -.5 0 1 ${x + s} ${y + h})"><text x="${s / 2}" y="${s * .8}" font-family="Fredoka" font-weight="700" font-size="${s * .7}" fill="#fff" fill-opacity=".9" text-anchor="middle">${glyph2}</text></g>` : ''}
      </g>`;
    };
    return svg(`<defs>${softShadowDefs(f)}</defs>${ground(f, 60, 112, 40, 5)}
      ${cube(6, 64, 30, b, '“', 'B')}${cube(58, 74, 27, c, 'C', '”')}${cube(30, 26, 27, a, 'A', '')}`);
  },
  // Download: a sand-pail with a big arrow pointing in.
  bucket(c = '#FFC29E', arrowC = '#fff') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 34, 5)}
      <path d="M26 34 Q60 -4 94 34" fill="none" stroke="${dark('#B9D9FF', .1)}" stroke-width="6" stroke-linecap="round"/>
      <path d="M22 36 L32 102 Q60 112 88 102 L98 36 Z" fill="url(#${g})"/>
      <ellipse cx="60" cy="36" rx="38" ry="10" fill="${dark(c, .25)}"/>
      <ellipse cx="60" cy="36" rx="38" ry="10" fill="none" stroke="${light(c, .5)}" stroke-width="5"/>
      <path d="M28 50 Q60 60 92 50" ${stitch()}/>
      <path d="M60 52 V82 M47 70 L60 84 L73 70" fill="none" stroke="${arrowC}" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/>
      ${shine(34, 62, 4, 14, 8, .55)}`);
  },
  // Block: a stop-sign rattle with a "no" bar.
  stop(c = '#FF9AA2') {
    const g = uid('g'), h = uid('g'), f = uid('f');
    const oct = (r) => { let p = ''; for (let i = 0; i < 8; i++) { const a = Math.PI / 8 + i * Math.PI / 4; p += `${i ? 'L' : 'M'}${60 + r * Math.cos(a)} ${48 + r * Math.sin(a)} `; } return p + 'Z'; };
    return svg(`<defs>${gloss(g, c)}${gloss(h, '#C9B6FF')}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 28, 5)}
      <rect x="52" y="76" width="16" height="26" rx="8" fill="url(#${h})"/>
      <circle cx="60" cy="104" r="11" fill="url(#${h})"/>${shine(56, 100, 3, 2, 0, .8)}
      <path d="${oct(38)}" fill="url(#${g})" stroke="url(#${g})" stroke-width="8" stroke-linejoin="round"/>
      <path d="${oct(30)}" ${stitch()} stroke-linejoin="round"/>
      <rect x="38" y="42" width="44" height="12" rx="6" fill="#fff"/>
      ${shine(42, 26, 9, 4, -25, .7)}`);
  },
  // Bookmark: a toy chest with a ribbon bookmark hanging over its lid.
  chest(c = '#C9B6FF', trim = '#FFD36E', ribbon = '#FF9EC4') {
    const g = uid('g'), l = uid('g'), t = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${gloss(l, c)}${linear(t, trim)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 40, 5)}
      <rect x="16" y="50" width="88" height="56" rx="12" fill="url(#${g})"/>
      <path d="M14 52 Q14 22 60 22 Q106 22 106 52 Z" fill="url(#${l})" stroke="url(#${l})" stroke-width="4" stroke-linejoin="round"/>
      <rect x="12" y="46" width="96" height="10" rx="5" fill="url(#${t})"/>
      <rect x="22" y="62" width="76" height="38" rx="8" ${stitch()}/>
      <path d="M68 40 V86 L77 78 L86 86 V40 Z" fill="${ribbon}" stroke="${ribbon}" stroke-width="4" stroke-linejoin="round"/>
      <path d="M72 44 V74" stroke="#fff" stroke-width="2.5" stroke-linecap="round" opacity=".6"/>
      <path d="M36 74 l3 6 7 1 -5 5 1 7 -6 -3 -6 3 1 -7 -5 -5 7 -1 Z" fill="${trim}" stroke="${trim}" stroke-width="2" stroke-linejoin="round"/>
      ${shine(34, 32, 10, 4, -12, .7)}`);
  },
  // GIF: a little toy TV with antennae.
  tv(c = '#FFE38A', screen = '#9FD3FF') {
    const g = uid('g'), s = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${linear(s, screen)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 36, 5)}
      <path d="M50 30 L36 8 M70 30 L86 10" stroke="${dark('#C9B6FF', .1)}" stroke-width="4" stroke-linecap="round"/>
      <circle cx="36" cy="8" r="6" fill="#FF9EC4"/><circle cx="86" cy="10" r="6" fill="#8EE3C0"/>
      <rect x="32" y="96" width="12" height="12" rx="5" fill="${dark(c, .2)}"/><rect x="76" y="96" width="12" height="12" rx="5" fill="${dark(c, .2)}"/>
      <rect x="12" y="28" width="96" height="74" rx="22" fill="url(#${g})"/>
      <rect x="22" y="38" width="62" height="54" rx="14" fill="url(#${s})"/>
      <text x="53" y="73" font-family="Fredoka" font-weight="700" font-size="22" fill="#fff" text-anchor="middle" stroke="${dark(screen, .2)}" stroke-width="1">GIF</text>
      ${shine(32, 46, 8, 3, -20, .8)}
      <circle cx="96" cy="50" r="6" fill="#FF9EC4"/><circle cx="96" cy="70" r="6" fill="#8EE3C0"/>
      <rect x="17" y="33" width="86" height="64" rx="18" ${stitch('stroke-opacity=".7"')}/>`);
  },
  // Search: a rattle whose head is a magnifying lens.
  rattle(c = '#FF9EC4', lens = '#CFE8FF') {
    const g = uid('g'), h = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${gloss(h, '#FFD36E')}${softShadowDefs(f)}</defs>
      <g transform="rotate(-40 60 60)">
        <rect x="52" y="68" width="16" height="36" rx="8" fill="url(#${h})"/>
        <circle cx="60" cy="106" r="11" fill="url(#${h})"/>
        <circle cx="60" cy="44" r="34" fill="url(#${g})"/>
        <circle cx="60" cy="44" r="22" fill="${lens}"/>
        <circle cx="60" cy="44" r="28" ${stitch()}/>
        ${shine(52, 36, 8, 5, -30, .9)}
      </g>`);
  },
  // Return to Feed: a rubber duck.
  duck(c = '#FFE38A') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 36, 5)}
      <path d="M18 66 Q16 104 62 104 Q104 104 104 74 Q104 56 86 58 Q74 60 64 66 Z" fill="url(#${g})"/>
      <circle cx="50" cy="44" r="26" fill="url(#${g})"/>
      <path d="M22 44 Q8 42 10 52 Q22 56 28 50 Z" fill="#FFB27A"/>
      <ellipse cx="46" cy="40" rx="3.8" ry="4.8" fill="${PLUM}"/><circle cx="47" cy="38" r="1.5" fill="#fff"/>
      <ellipse cx="38" cy="52" rx="5" ry="3" fill="#FF8FB8" opacity=".5"/>
      <path d="M58 78 Q76 70 88 80 Q74 92 58 78 Z" fill="${dark(c, .12)}"/>
      ${shine(56, 30, 8, 5, -20, .8)}`);
  },
  // A teddy bear face (Following feed, avatars).
  teddy(c = '#E8C3A0') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 34, 5)}
      <circle cx="26" cy="30" r="16" fill="url(#${g})"/><circle cx="26" cy="30" r="8" fill="#FFC6D9"/>
      <circle cx="94" cy="30" r="16" fill="url(#${g})"/><circle cx="94" cy="30" r="8" fill="#FFC6D9"/>
      <ellipse cx="60" cy="62" rx="44" ry="40" fill="url(#${g})"/>
      <ellipse cx="60" cy="62" rx="38" ry="34" ${stitch()}/>
      <ellipse cx="60" cy="76" rx="16" ry="12" fill="${light(c, .55)}"/>
      <ellipse cx="60" cy="70" rx="6" ry="4.5" fill="${PLUM}"/>
      ${face(60, 56, 30)}`);
  },
  balloon(c = '#B9D9FF') {
    const g = uid('g');
    return svg(`<defs>${gloss(g, c)}</defs>
      <path d="M60 86 Q52 98 62 106 Q70 112 62 118" fill="none" stroke="${PLUM}" stroke-opacity=".5" stroke-width="2"/>
      <path d="M60 86 l-6 8 h12 Z" fill="${dark(c, .15)}"/>
      <ellipse cx="60" cy="48" rx="34" ry="40" fill="url(#${g})"/>
      ${shine(46, 30, 7, 12, 25, .8)}${face(60, 52, 20, .9)}`);
  },
  crayon(c = '#C9B6FF') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 34, 5)}
      <g transform="rotate(-38 60 60)">
        <path d="M46 18 L60 -4 L74 18 Z" fill="${dark(c, .15)}" stroke="${dark(c, .15)}" stroke-width="5" stroke-linejoin="round"/>
        <rect x="44" y="16" width="32" height="96" rx="9" fill="url(#${g})"/>
        <rect x="44" y="40" width="32" height="48" fill="#fff" opacity=".9"/>
        <path d="M50 52 q10 6 20 0 M50 64 q10 6 20 0 M50 76 q10 6 20 0" fill="none" stroke="${c}" stroke-width="3" stroke-linecap="round"/>
        ${shine(50, 30, 2.5, 8, 0, .8)}
      </g>`);
  },
  cloud(c = '#FFFFFF') {
    const g = uid('g');
    return svg(`<defs>${gloss(g, '#F4F1FF')}</defs>
      <path d="M26 86 Q6 86 8 68 Q10 52 28 54 Q28 32 50 32 Q66 32 72 46 Q80 38 92 42 Q108 48 104 64 Q116 70 110 82 Q106 88 96 86 Z" fill="url(#${g})"/>
      ${face(60, 66, 22, .9)}`);
  },
  moon(c = '#FFE38A') {
    const g = uid('g');
    return svg(`<defs>${gloss(g, c)}</defs>
      <path d="M78 14 A46 46 0 1 0 104 84 A38 38 0 1 1 78 14 Z" fill="url(#${g})"/>
      <ellipse cx="42" cy="70" rx="3.6" ry="4.4" fill="${PLUM}"/><path d="M36 82 q5 4 10 0" fill="none" stroke="${PLUM}" stroke-width="2" stroke-linecap="round"/>
      <ellipse cx="34" cy="76" rx="4" ry="2.4" fill="#FF8FB8" opacity=".55"/>`);
  },
  starPlush(c = '#FFD36E') {
    const g = uid('g'), f = uid('f');
    let p = ''; for (let i = 0; i < 10; i++) { const r = i % 2 ? 22 : 50, a = -Math.PI / 2 + i * Math.PI / 5; p += `${i ? 'L' : 'M'}${60 + r * Math.cos(a)} ${62 + r * Math.sin(a)} `; }
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 30, 5)}
      <path d="${p}Z" fill="url(#${g})" stroke="url(#${g})" stroke-width="12" stroke-linejoin="round"/>
      <path d="${p}Z" transform="translate(60 62) scale(.72) translate(-60 -62)" ${stitch()} stroke-linejoin="round"/>
      ${face(60, 64, 18, .85)}`);
  },
  // Inbox / mail: an envelope with a heart seal.
  envelope(c = '#B9D9FF') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 106, 40, 5)}
      <rect x="12" y="30" width="96" height="66" rx="14" fill="url(#${g})"/>
      <path d="M16 36 L60 68 L104 36" fill="none" stroke="${light(c, .55)}" stroke-width="7" stroke-linecap="round" stroke-linejoin="round"/>
      <rect x="18" y="36" width="84" height="54" rx="10" ${stitch()}/>
      <path d="M60 78 C 50 70, 48 62, 54 59 C 58 57, 60 60, 60 62 C 60 60, 62 57, 66 59 C 72 62, 70 70, 60 78 Z" fill="#FF8FB8"/>
      ${shine(32, 42, 10, 3, -10, .7)}`);
  },
  // Timer / history: a toy alarm clock.
  clock(c = '#FF9EC4') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 112, 34, 5)}
      <circle cx="30" cy="24" r="12" fill="#FFD36E"/><circle cx="90" cy="24" r="12" fill="#FFD36E"/>
      <path d="M36 96 L28 108 M84 96 L92 108" stroke="${dark(c, .2)}" stroke-width="7" stroke-linecap="round"/>
      <circle cx="60" cy="62" r="42" fill="url(#${g})"/>
      <circle cx="60" cy="62" r="31" fill="#FFFDF8"/>
      <circle cx="60" cy="62" r="36" ${stitch()}/>
      <path d="M60 62 V42 M60 62 L74 70" stroke="${PLUM}" stroke-width="6" stroke-linecap="round"/>
      <circle cx="60" cy="62" r="4" fill="${PLUM}"/>
      ${shine(40, 36, 8, 4, -35, .8)}`);
  },
  // Calendar: a soft block calendar with rings.
  calendar(c = '#A8EBCB') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 38, 5)}
      <rect x="14" y="22" width="92" height="82" rx="18" fill="#FFFDF8"/>
      <path d="M14 40 Q14 22 32 22 H88 Q106 22 106 40 V48 H14 Z" fill="url(#${g})"/>
      <rect x="34" y="12" width="10" height="22" rx="5" fill="#FF9EC4"/><rect x="76" y="12" width="10" height="22" rx="5" fill="#FF9EC4"/>
      <text x="60" y="94" font-family="Fredoka" font-weight="700" font-size="40" fill="${PLUM}" text-anchor="middle">12</text>
      <rect x="20" y="28" width="80" height="70" rx="14" ${stitch('stroke="#FFC9DC"')}/>`);
  },
  // Calculator: an abacus with bead rows.
  abacus() {
    const f = uid('f');
    const cols = ['#FF9EC4', '#FFD36E', '#8EE3C0', '#9FD3FF'];
    let beads = '';
    cols.forEach((c, r) => { const y = 34 + r * 18; beads += `<line x1="22" y1="${y}" x2="98" y2="${y}" stroke="#C99E7C" stroke-width="3"/>`;
      for (let i = 0; i < 4; i++) { const x = 32 + i * 13 + (r % 2 ? 22 : 0); beads += `<ellipse cx="${x}" cy="${y}" rx="6.5" ry="7.5" fill="${c}"/><ellipse cx="${x - 2}" cy="${y - 3}" rx="2" ry="1.6" fill="#fff" opacity=".8"/>`; } });
    return svg(`<defs>${softShadowDefs(f)}</defs>${ground(f, 60, 110, 40, 5)}
      <rect x="12" y="18" width="96" height="86" rx="16" fill="none" stroke="#E8C3A0" stroke-width="10"/>
      ${beads}`);
  },
  // Home: a little toy house.
  house(c = '#FFC9A8') {
    const g = uid('g'), r = uid('g'), f = uid('f');
    return svg(`<defs>${linear(g, c)}${gloss(r, '#FF9EC4')}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 38, 5)}
      <rect x="24" y="52" width="72" height="54" rx="10" fill="url(#${g})"/>
      <path d="M14 56 L60 16 L106 56 Z" fill="url(#${r})" stroke="url(#${r})" stroke-width="10" stroke-linejoin="round"/>
      <rect x="50" y="74" width="20" height="32" rx="10" fill="#B9D9FF"/>
      <circle cx="60" cy="44" r="8" fill="#FFE38A"/>
      <rect x="29" y="58" width="62" height="44" rx="8" ${stitch()}/>`);
  },
  // Settings: a pinwheel.
  pinwheel() {
    const f = uid('f');
    const cols = ['#FF9EC4', '#9FD3FF', '#FFD36E', '#8EE3C0'];
    const blades = cols.map((c, i) => `<path d="M60 52 L60 14 Q86 18 60 52 Z" fill="${c}" stroke="${c}" stroke-width="5" stroke-linejoin="round" transform="rotate(${i * 90} 60 52)"/>`).join('');
    return svg(`<defs>${softShadowDefs(f)}</defs>${ground(f, 60, 112, 22, 4)}
      <rect x="56" y="52" width="8" height="58" rx="4" fill="#C9B6FF"/>
      ${blades}<circle cx="60" cy="52" r="7" fill="#fff"/><circle cx="60" cy="52" r="3.5" fill="${PLUM}"/>`);
  },
  // Notifications: a toy bell.
  bell(c = '#FFD36E') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 34, 5)}
      <circle cx="60" cy="16" r="8" fill="#FF9EC4"/>
      <path d="M60 20 C 34 20, 30 44, 30 62 C 30 78, 22 84, 16 90 H104 C 98 84, 90 78, 90 62 C 90 44, 86 20, 60 20 Z" fill="url(#${g})"/>
      <circle cx="60" cy="96" r="10" fill="#FF9EC4"/>
      <path d="M36 82 H84" ${stitch()}/>
      ${shine(44, 40, 5, 12, 15, .7)}${face(60, 58, 20, .85)}`);
  },
  // Chat: a speech-bubble cloud.
  bubble(c = '#D3C2FF') {
    const g = uid('g'), f = uid('f');
    return svg(`<defs>${gloss(g, c)}${softShadowDefs(f)}</defs>${ground(f, 60, 110, 34, 5)}
      <path d="M30 92 L22 108 L46 94 Z" fill="url(#${g})"/>
      <rect x="10" y="22" width="100" height="74" rx="37" fill="url(#${g})"/>
      <rect x="17" y="29" width="86" height="60" rx="30" ${stitch()}/>
      <circle cx="40" cy="59" r="6" fill="#fff"/><circle cx="60" cy="59" r="6" fill="#fff"/><circle cx="80" cy="59" r="6" fill="#fff"/>
      ${shine(36, 34, 10, 3.5, -8, .75)}`);
  },
  // A soft round back arrow (Back bubble).
  back(c = '#fff') {
    return svg(`<path d="M70 34 L44 60 L70 86" fill="none" stroke="${PLUM}" stroke-width="12" stroke-linecap="round" stroke-linejoin="round"/>`);
  },
  rainbow() {
    const cols = ['#FF9AA2', '#FFC29E', '#FFE38A', '#8EE3C0', '#9FD3FF', '#C9B6FF'];
    let arcs = cols.map((c, i) => { const r = 50 - i * 7; return `<path d="M${60 - r} 90 A${r} ${r} 0 0 1 ${60 + r} 90" fill="none" stroke="${c}" stroke-width="7.5" stroke-linecap="round"/>`; }).join('');
    return svg(`${arcs}<g transform="translate(-14 52) scale(.42)">${TOYS.cloud().replace(/<\/?svg[^>]*>/g, '')}</g><g transform="translate(84 52) scale(.42)">${TOYS.cloud().replace(/<\/?svg[^>]*>/g, '')}</g>`);
  },
};

// Animal avatar faces for profiles and mutuals.
function animal(kind, bg) {
  const g = uid('g');
  const P = {
    raccoon: { c: '#C8C3D6', ear: '#A9A3BD', inner: '#FFC6D9' },
    fox: { c: '#FFB98A', ear: '#FFA472', inner: '#FFF0E2' },
    bunny: { c: '#FFF4FA', ear: '#FFE6F1', inner: '#FFB8D2' },
    pup: { c: '#E8C3A0', ear: '#C99E7C', inner: '#E8C3A0' },
    kitty: { c: '#FFD9A8', ear: '#FFC98A', inner: '#FFB8D2' },
    lamb: { c: '#FFFFFF', ear: '#F0E6FF', inner: '#FFD6E6' },
  }[kind];
  let ears = '';
  if (kind === 'bunny') ears = `<ellipse cx="44" cy="22" rx="10" ry="26" fill="${P.ear}"/><ellipse cx="44" cy="24" rx="5" ry="18" fill="${P.inner}"/><ellipse cx="76" cy="22" rx="10" ry="26" fill="${P.ear}"/><ellipse cx="76" cy="24" rx="5" ry="18" fill="${P.inner}"/>`;
  else if (kind === 'pup' || kind === 'lamb') ears = `<ellipse cx="22" cy="56" rx="12" ry="22" transform="rotate(20 22 56)" fill="${P.ear}"/><ellipse cx="98" cy="56" rx="12" ry="22" transform="rotate(-20 98 56)" fill="${P.ear}"/>`;
  else ears = `<path d="M24 46 L30 12 L54 32 Z" fill="${P.ear}" stroke="${P.ear}" stroke-width="6" stroke-linejoin="round"/><path d="M32 38 L34 22 L46 32 Z" fill="${P.inner}"/>
    <path d="M96 46 L90 12 L66 32 Z" fill="${P.ear}" stroke="${P.ear}" stroke-width="6" stroke-linejoin="round"/><path d="M88 38 L86 22 L74 32 Z" fill="${P.inner}"/>`;
  let mask = '';
  if (kind === 'raccoon') mask = `<path d="M26 60 Q40 48 56 60 Q60 64 64 60 Q80 48 94 60 Q92 74 78 74 Q66 72 60 66 Q54 72 42 74 Q28 74 26 60 Z" fill="#7C7392"/>`;
  if (kind === 'fox') mask = `<path d="M34 76 Q60 104 86 76 Q74 70 60 84 Q46 70 34 76 Z" fill="#FFF0E2"/>`;
  if (kind === 'lamb') mask = `<circle cx="44" cy="34" r="10" fill="#F4EEFF"/><circle cx="60" cy="30" r="11" fill="#F4EEFF"/><circle cx="76" cy="34" r="10" fill="#F4EEFF"/>`;
  return svg(`<defs>${gloss(g, P.c)}</defs>
    ${bg ? `<circle cx="60" cy="60" r="60" fill="${bg}"/>` : ''}
    <g transform="translate(6 10) scale(.9)">${ears}<ellipse cx="60" cy="66" rx="40" ry="36" fill="url(#${g})"/>${mask}
    <ellipse cx="60" cy="78" rx="5" ry="3.6" fill="${PLUM}"/>${face(60, 64, 26, .95)}</g>`);
}

// ── Scribbly doodle stars ───────────────────────────────────────────────────
function rng(seed) { let s = seed >>> 0; return () => ((s = (s * 1664525 + 1013904223) >>> 0) / 4294967296); }

function doodleStar(r, cx, cy, size, col, rot, filled) {
  const pts = (j) => { const out = []; for (let i = 0; i < 10; i++) { const rr = (i % 2 ? size * .46 : size) * (1 + (r() - .5) * j), a = rot - Math.PI / 2 + i * Math.PI / 5 + (r() - .5) * j * .3; out.push([cx + rr * Math.cos(a), cy + rr * Math.sin(a)]); } return out; };
  const path = (p) => 'M' + p.map(q => q.map(v => v.toFixed(1)).join(' ')).join(' L') + ' Z';
  const p1 = pts(.12), p2 = pts(.16);
  const id = uid('clip');
  let hatch = '';
  if (filled) {
    let z = ''; const step = size * .18;
    for (let y = cy - size; y < cy + size; y += step) z += `M${cx - size - 4} ${y + (r() - .5) * 3} L${cx + size + 4} ${y + step * .9} `;
    hatch = `<clipPath id="${id}"><path d="${path(p1)}"/></clipPath><path d="${z}" clip-path="url(#${id})" stroke="${col}" stroke-width="${Math.max(2, size * .07)}" stroke-linecap="round" opacity=".55" fill="none"/>`;
  }
  const w = Math.max(3.5, size * .1);
  return `<g stroke-linejoin="round" stroke-linecap="round" fill="none">${hatch}
    <path d="${path(p1)}" stroke="${col}" stroke-width="${w}"/>
    <path d="${path(p2)}" stroke="${col}" stroke-width="${w * .55}" opacity=".7"/></g>`;
}
function doodleSpiral(r, cx, cy, s, col) {
  let d = `M${cx} ${cy}`; for (let t = 0; t < 14; t += .35) { const rr = s * t / 14; d += ` L${(cx + rr * Math.cos(t)).toFixed(1)} ${(cy + rr * Math.sin(t)).toFixed(1)}`; }
  return `<path d="${d}" fill="none" stroke="${col}" stroke-width="3.5" stroke-linecap="round" opacity=".8"/>`;
}
function sparkle(cx, cy, s, col) {
  return `<path d="M${cx} ${cy - s} Q${cx} ${cy} ${cx + s} ${cy} Q${cx} ${cy} ${cx} ${cy + s} Q${cx} ${cy} ${cx - s} ${cy} Q${cx} ${cy} ${cx} ${cy - s} Z" fill="${col}"/>`;
}

// A full-page doodle layer: big scribbly stars, swirls, sparkles and dots.
function doodleLayer(w, h, seed, palette, opts = {}) {
  const r = rng(seed);
  const n = opts.count ?? 12;
  let out = '';
  for (let i = 0; i < n; i++) {
    const big = i < (opts.big ?? 5);
    const s = big ? 62 + r() * 46 : 18 + r() * 20;
    out += doodleStar(r, r() * w, r() * h, s, palette[i % palette.length], r() * 1.2, big || r() > .5);
  }
  for (let i = 0; i < (opts.spirals ?? 3); i++) out += doodleSpiral(r, r() * w, r() * h, 16 + r() * 10, palette[(i + 2) % palette.length]);
  for (let i = 0; i < (opts.sparkles ?? 14); i++) out += sparkle(r() * w, r() * h, 5 + r() * 7, palette[(i + 1) % palette.length]);
  for (let i = 0; i < (opts.dots ?? 18); i++) out += `<circle cx="${r() * w}" cy="${r() * h}" r="${2 + r() * 3}" fill="${palette[i % palette.length]}" opacity=".8"/>`;
  return `<svg width="${w}" height="${h}" viewBox="0 0 ${w} ${h}" xmlns="http://www.w3.org/2000/svg">${out}</svg>`;
}

// Fills every [data-toy] / [data-animal] / [data-doodles] element.
function mountToys(root = document) {
  root.querySelectorAll('[data-toy]').forEach(el => {
    const args = (el.dataset.args || '').split(',').filter(Boolean);
    el.innerHTML = TOYS[el.dataset.toy](...args);
  });
  root.querySelectorAll('[data-animal]').forEach(el => { el.innerHTML = animal(el.dataset.animal, el.dataset.bg); });
  root.querySelectorAll('[data-doodles]').forEach(el => {
    const b = el.getBoundingClientRect();
    const pal = (el.dataset.palette || '#FF9EC4,#8FC3FF,#FFD36E,#7FDDB0,#B9A2FF,#FFB088').split(',');
    el.innerHTML = doodleLayer(Math.ceil(b.width), Math.ceil(b.height), +el.dataset.doodles, pal,
      { count: +(el.dataset.count || 12), big: +(el.dataset.big || 5) });
  });
}
