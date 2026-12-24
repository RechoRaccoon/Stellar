// Whoever signs a request is really looked up where it's deployed: a token with
// a made-up signature is refused for just that, and nothing breaks before it.
// Not one of the tests: `node test/deployed.js https://…`
const part = (x) => Buffer.from(typeof x === "string" ? x : JSON.stringify(x)).toString("base64url");
const url = process.argv[2];
// (Bluesky's own account: any that's there will do.)
const token = [{ typ: "JWT", alg: "ES256K" }, { iss: "did:plc:z72i7hdynmk6r22z27h6tvur", aud: "did:web:stellar-appview.creatorharbor.workers.dev", lxm: "com.rechoraccoon.stellar.mod.me", exp: Math.floor(Date.now() / 1000) + 60 }, "a".repeat(64)].map(part).join(".");
const r = await fetch(`${url}/mod/me`, { method: "POST", headers: { Authorization: `Bearer ${token}` }, body: "{}" });
const said = await r.text();
console.log(r.status, said);
process.exit(r.status === 401 && said.includes("Not signed by that account") ? 0 : 1);
