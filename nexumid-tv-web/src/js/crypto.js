// Cifrado de las activaciones, compatible con el panel (WebCrypto: PBKDF2-SHA256 + AES-256-GCM).
// Si el televisor trae WebCrypto se usa ese; si no (modelos viejos), se usa esta versión en JavaScript.

const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);
const H0 = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
const W = new Int32Array(64);

/** Procesa un bloque de 16 palabras (w) sobre el estado st (8 palabras). */
function compress(st, w) {
  for (let i = 0; i < 16; i++) W[i] = w[i];
  for (let i = 16; i < 64; i++) {
    const a = W[i - 15], b = W[i - 2];
    const s0 = ((a >>> 7) | (a << 25)) ^ ((a >>> 18) | (a << 14)) ^ (a >>> 3);
    const s1 = ((b >>> 17) | (b << 15)) ^ ((b >>> 19) | (b << 13)) ^ (b >>> 10);
    W[i] = (W[i - 16] + s0 + W[i - 7] + s1) | 0;
  }
  let a = st[0], b = st[1], c = st[2], d = st[3], e = st[4], f = st[5], g = st[6], h = st[7];
  for (let i = 0; i < 64; i++) {
    const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
    const t1 = (h + S1 + ((e & f) ^ (~e & g)) + K[i] + W[i]) | 0;
    const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
    const t2 = (S0 + ((a & b) ^ (a & c) ^ (b & c))) | 0;
    h = g; g = f; f = e; e = (d + t1) | 0; d = c; c = b; b = a; a = (t1 + t2) | 0;
  }
  st[0] = (st[0] + a) | 0; st[1] = (st[1] + b) | 0; st[2] = (st[2] + c) | 0; st[3] = (st[3] + d) | 0;
  st[4] = (st[4] + e) | 0; st[5] = (st[5] + f) | 0; st[6] = (st[6] + g) | 0; st[7] = (st[7] + h) | 0;
}

function sha256Words(prefixState, prefixLen, bytes) {
  const st = prefixState ? Int32Array.from(prefixState) : Int32Array.from(H0);
  const total = prefixLen + bytes.length;
  const padLen = ((bytes.length + 9 + 63) >> 6) << 6;
  const buf = new Uint8Array(padLen);
  buf.set(bytes);
  buf[bytes.length] = 0x80;
  const bits = total * 8;
  buf[padLen - 4] = (bits >>> 24) & 255; buf[padLen - 3] = (bits >>> 16) & 255;
  buf[padLen - 2] = (bits >>> 8) & 255; buf[padLen - 1] = bits & 255;
  buf[padLen - 5] = Math.floor(bits / 0x100000000) & 255;
  const w = new Int32Array(16);
  for (let off = 0; off < padLen; off += 64) {
    for (let i = 0; i < 16; i++) {
      const j = off + i * 4;
      w[i] = (buf[j] << 24) | (buf[j + 1] << 16) | (buf[j + 2] << 8) | buf[j + 3];
    }
    compress(st, w);
  }
  return st;
}

function wordsToBytes(st) {
  const out = new Uint8Array(st.length * 4);
  for (let i = 0; i < st.length; i++) {
    out[i * 4] = st[i] >>> 24; out[i * 4 + 1] = (st[i] >>> 16) & 255;
    out[i * 4 + 2] = (st[i] >>> 8) & 255; out[i * 4 + 3] = st[i] & 255;
  }
  return out;
}

export function sha256(bytes) { return wordsToBytes(sha256Words(null, 0, bytes)); }

/** PBKDF2-HMAC-SHA256 optimizado: 2 bloques por iteración. */
export function pbkdf2Sha256(password, salt, iterations, keyLen) {
  let key = password;
  if (key.length > 64) key = sha256(key);
  const k = new Uint8Array(64); k.set(key);
  const ipad = new Uint8Array(64), opad = new Uint8Array(64);
  for (let i = 0; i < 64; i++) { ipad[i] = k[i] ^ 0x36; opad[i] = k[i] ^ 0x5c; }
  const toW = (b) => { const w = new Int32Array(16); for (let i = 0; i < 16; i++) w[i] = (b[i * 4] << 24) | (b[i * 4 + 1] << 16) | (b[i * 4 + 2] << 8) | b[i * 4 + 3]; return w; };
  const ist = Int32Array.from(H0); compress(ist, toW(ipad));
  const ost = Int32Array.from(H0); compress(ost, toW(opad));

  // bloque fijo para mensajes de 32 bytes tras el prefijo de 64: longitud total 96 bytes = 768 bits
  const blk = new Int32Array(16);
  blk[8] = 0x80000000 | 0; blk[15] = 768;
  const st = new Int32Array(8);
  const hmac32 = (u) => { // u: Int32Array(8) -> Int32Array(8)
    for (let i = 0; i < 8; i++) { st[i] = ist[i]; blk[i] = u[i]; }
    compress(st, blk);
    for (let i = 0; i < 8; i++) blk[i] = st[i];
    for (let i = 0; i < 8; i++) st[i] = ost[i];
    compress(st, blk);
    return Int32Array.from(st);
  };

  const out = new Uint8Array(keyLen);
  const blocks = Math.ceil(keyLen / 32);
  for (let n = 1; n <= blocks; n++) {
    const msg = new Uint8Array(salt.length + 4);
    msg.set(salt);
    msg[salt.length] = n >>> 24; msg[salt.length + 1] = (n >>> 16) & 255; msg[salt.length + 2] = (n >>> 8) & 255; msg[salt.length + 3] = n & 255;
    const inner = sha256Words(ist, 64, msg);
    let u = sha256Words(ost, 64, wordsToBytes(inner));
    const t = Int32Array.from(u);
    for (let i = 1; i < iterations; i++) {
      u = hmac32(u);
      for (let j = 0; j < 8; j++) t[j] ^= u[j];
    }
    const tb = wordsToBytes(t);
    out.set(tb.subarray(0, Math.min(32, keyLen - (n - 1) * 32)), (n - 1) * 32);
  }
  return out;
}

// ---------------------------------------------------------------- AES-256 (solo cifrado de bloque, para CTR/GCM)

const SBOX = new Uint8Array(256);
(function initSbox() {
  const p = new Uint8Array(256), l = new Uint8Array(256);
  for (let i = 0, x = 1; i < 256; i++) { p[i] = x; l[x] = i; x ^= (x << 1) ^ (x & 0x80 ? 0x1b : 0); x &= 255; }
  SBOX[0] = 0x63;
  for (let i = 1; i < 256; i++) {
    let x = p[255 - l[i]];
    let s = x;
    for (let r = 0; r < 4; r++) { x = ((x << 1) | (x >>> 7)) & 255; s ^= x; }
    SBOX[i] = s ^ 0x63;
  }
})();

function xtime(x) { return ((x << 1) ^ (x & 0x80 ? 0x1b : 0)) & 255; }

function expandKey(key) {
  const nk = key.length / 4, nr = nk + 6;
  const w = new Uint8Array(16 * (nr + 1));
  w.set(key);
  let rcon = 1;
  for (let i = nk; i < 4 * (nr + 1); i++) {
    let t0 = w[(i - 1) * 4], t1 = w[(i - 1) * 4 + 1], t2 = w[(i - 1) * 4 + 2], t3 = w[(i - 1) * 4 + 3];
    if (i % nk === 0) {
      const tmp = t0;
      t0 = SBOX[t1] ^ rcon; t1 = SBOX[t2]; t2 = SBOX[t3]; t3 = SBOX[tmp];
      rcon = xtime(rcon);
    } else if (nk > 6 && i % nk === 4) {
      t0 = SBOX[t0]; t1 = SBOX[t1]; t2 = SBOX[t2]; t3 = SBOX[t3];
    }
    w[i * 4] = w[(i - nk) * 4] ^ t0; w[i * 4 + 1] = w[(i - nk) * 4 + 1] ^ t1;
    w[i * 4 + 2] = w[(i - nk) * 4 + 2] ^ t2; w[i * 4 + 3] = w[(i - nk) * 4 + 3] ^ t3;
  }
  return { w, nr };
}

function aesEncryptBlock(ks, input) {
  const s = new Uint8Array(16);
  for (let i = 0; i < 16; i++) s[i] = input[i] ^ ks.w[i];
  const t = new Uint8Array(16);
  for (let r = 1; r <= ks.nr; r++) {
    // SubBytes + ShiftRows
    for (let c = 0; c < 4; c++) for (let row = 0; row < 4; row++) t[c * 4 + row] = SBOX[s[((c + row) % 4) * 4 + row]];
    if (r < ks.nr) { // MixColumns
      for (let c = 0; c < 4; c++) {
        const a0 = t[c * 4], a1 = t[c * 4 + 1], a2 = t[c * 4 + 2], a3 = t[c * 4 + 3];
        const all = a0 ^ a1 ^ a2 ^ a3;
        s[c * 4] = a0 ^ all ^ xtime(a0 ^ a1);
        s[c * 4 + 1] = a1 ^ all ^ xtime(a1 ^ a2);
        s[c * 4 + 2] = a2 ^ all ^ xtime(a2 ^ a3);
        s[c * 4 + 3] = a3 ^ all ^ xtime(a3 ^ a0);
      }
    } else s.set(t);
    for (let i = 0; i < 16; i++) s[i] ^= ks.w[r * 16 + i];
  }
  return s;
}

// ---------------------------------------------------------------- GCM

function gfMul(x, y) { // bloques de 16 bytes
  const z = new Uint8Array(16), v = Uint8Array.from(y);
  for (let i = 0; i < 128; i++) {
    if ((x[i >> 3] >>> (7 - (i & 7))) & 1) for (let j = 0; j < 16; j++) z[j] ^= v[j];
    const lsb = v[15] & 1;
    for (let j = 15; j > 0; j--) v[j] = (v[j] >>> 1) | ((v[j - 1] & 1) << 7);
    v[0] >>>= 1;
    if (lsb) v[0] ^= 0xe1;
  }
  return z;
}

function ghash(h, data) {
  let y = new Uint8Array(16);
  for (let off = 0; off < data.length; off += 16) {
    for (let j = 0; j < 16 && off + j < data.length; j++) y[j] ^= data[off + j];
    y = gfMul(y, h);
  }
  return y;
}

function inc32(ctr) {
  for (let i = 15; i >= 12; i--) { ctr[i] = (ctr[i] + 1) & 255; if (ctr[i] !== 0) break; }
}

/** AES-GCM descifrado (iv de 12 bytes, etiqueta de 16 bytes al final, como WebCrypto). */
export function aesGcmDecrypt(key, iv, data) {
  if (data.length < 16) throw new Error("datos cortos");
  const ks = expandKey(key);
  const h = aesEncryptBlock(ks, new Uint8Array(16));
  let j0;
  if (iv.length === 12) { j0 = new Uint8Array(16); j0.set(iv); j0[15] = 1; } else {
    const padded = new Uint8Array(Math.ceil(iv.length / 16) * 16 + 16);
    padded.set(iv);
    const bits = iv.length * 8;
    padded[padded.length - 4] = bits >>> 24; padded[padded.length - 3] = (bits >>> 16) & 255;
    padded[padded.length - 2] = (bits >>> 8) & 255; padded[padded.length - 1] = bits & 255;
    j0 = ghash(h, padded);
  }
  const ct = data.subarray(0, data.length - 16), tag = data.subarray(data.length - 16);
  // etiqueta
  const ghIn = new Uint8Array(Math.ceil(ct.length / 16) * 16 + 16);
  ghIn.set(ct);
  const bits = ct.length * 8;
  ghIn[ghIn.length - 4] = bits >>> 24; ghIn[ghIn.length - 3] = (bits >>> 16) & 255;
  ghIn[ghIn.length - 2] = (bits >>> 8) & 255; ghIn[ghIn.length - 1] = bits & 255;
  ghIn[ghIn.length - 5] = Math.floor(bits / 0x100000000) & 255;
  const s = ghash(h, ghIn);
  const ek = aesEncryptBlock(ks, j0);
  let diff = 0;
  for (let i = 0; i < 16; i++) diff |= (s[i] ^ ek[i]) ^ tag[i];
  if (diff !== 0) throw new Error("etiqueta inválida");
  // CTR
  const out = new Uint8Array(ct.length);
  const ctr = Uint8Array.from(j0);
  for (let off = 0; off < ct.length; off += 16) {
    inc32(ctr);
    const k = aesEncryptBlock(ks, ctr);
    for (let j = 0; j < 16 && off + j < ct.length; j++) out[off + j] = ct[off + j] ^ k[j];
  }
  return out;
}

// ---------------------------------------------------------------- utilidades

export function utf8(s) {
  if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(s);
  const b = unescape(encodeURIComponent(s));
  const out = new Uint8Array(b.length);
  for (let i = 0; i < b.length; i++) out[i] = b.charCodeAt(i);
  return out;
}

export function fromUtf8(bytes) {
  if (typeof TextDecoder !== "undefined") return new TextDecoder().decode(bytes);
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
  return decodeURIComponent(escape(s));
}

export function unb64(s) {
  const bin = atob(String(s).replace(/\s/g, ""));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function hex(bytes) {
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += (bytes[i] < 16 ? "0" : "") + bytes[i].toString(16);
  return s;
}

function subtle() {
  try { return (window.crypto && window.crypto.subtle) || null; } catch (e) { return null; }
}

export async function sha256Hex(text) {
  const s = subtle();
  if (s) {
    try { return hex(new Uint8Array(await s.digest("SHA-256", utf8(text)))); } catch (e) { /* respaldo */ }
  }
  return hex(sha256(utf8(text)));
}

/** Descifra un archivo de activación { salt, iv, data, iter } con el código del equipo. */
export async function decryptActivation(file, code) {
  const salt = unb64(file.salt), iv = unb64(file.iv), data = unb64(file.data);
  const iter = file.iter || 60000;
  const s = subtle();
  if (s) {
    try {
      const base = await s.importKey("raw", utf8(code), "PBKDF2", false, ["deriveKey"]);
      const key = await s.deriveKey({ name: "PBKDF2", salt, iterations: iter, hash: "SHA-256" }, base,
        { name: "AES-GCM", length: 256 }, false, ["decrypt"]);
      const pt = await s.decrypt({ name: "AES-GCM", iv }, key, data);
      return JSON.parse(fromUtf8(new Uint8Array(pt)));
    } catch (e) {
      if (e && e.name === "OperationError") throw new Error("no se pudo leer la activación");
      // WebCrypto incompleto: se sigue con la versión en JavaScript
    }
  }
  const key = pbkdf2Sha256(utf8(code), salt, iter, 32);
  return JSON.parse(fromUtf8(aesGcmDecrypt(key, iv, data)));
}
