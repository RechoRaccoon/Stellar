const ABC = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

/** What [text] says in base58 (Bitcoin's alphabet, as keys are written). */
export function base58(text) {
  const out = [];
  for (const c of text) {
    let carry = ABC.indexOf(c);
    if (carry < 0) return new Uint8Array();
    for (let i = 0; i < out.length; i++) {
      carry += out[i] * 58;
      out[i] = carry & 255;
      carry >>= 8;
    }
    while (carry) { out.push(carry & 255); carry >>= 8; }
  }
  for (const c of text) { if (c !== "1") break; out.push(0); }
  return Uint8Array.from(out.reverse());
}
