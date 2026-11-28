import { webcrypto as wc } from "node:crypto";
import assert from "node:assert";
import { sha256, pbkdf2Sha256, aesGcmDecrypt, hex, utf8 } from "../src/js/crypto.js";
const enc = new TextEncoder();
for (const s of ["", "abc", "x".repeat(55), "y".repeat(64), "nexumid-activacion:ABCDE23456", "z".repeat(1000)]) {
  const ref = hex(new Uint8Array(await wc.subtle.digest("SHA-256", enc.encode(s))));
  assert.equal(hex(sha256(enc.encode(s))), ref, "sha " + s.length);
}
for (const [pw, iter] of [["ABCDE23456", 1], ["ABCDE23456", 2], ["ABCDE23456", 1000], ["k".repeat(80), 5]]) {
  const salt = wc.getRandomValues(new Uint8Array(16));
  const base = await wc.subtle.importKey("raw", enc.encode(pw), "PBKDF2", false, ["deriveBits"]);
  const ref = new Uint8Array(await wc.subtle.deriveBits({ name: "PBKDF2", salt, iterations: iter, hash: "SHA-256" }, base, 256));
  assert.equal(hex(pbkdf2Sha256(enc.encode(pw), salt, iter, 32)), hex(ref), "pbkdf2 " + iter);
}
for (const len of [0, 1, 15, 16, 17, 300, 1000]) {
  const key = wc.getRandomValues(new Uint8Array(32)), iv = wc.getRandomValues(new Uint8Array(12));
  const pt = wc.getRandomValues(new Uint8Array(len));
  const k = await wc.subtle.importKey("raw", key, "AES-GCM", false, ["encrypt"]);
  const ct = new Uint8Array(await wc.subtle.encrypt({ name: "AES-GCM", iv }, k, pt));
  assert.equal(hex(aesGcmDecrypt(key, iv, ct)), hex(pt), "gcm " + len);
  ct[0] ^= 1; if (len) assert.throws(() => aesGcmDecrypt(key, iv, ct));
}
const t = Date.now(); pbkdf2Sha256(utf8("ABCDE23456"), new Uint8Array(16), 60000, 32); console.log("pbkdf2 60000 ms:", Date.now() - t);
console.log("crypto OK");
