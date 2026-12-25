/* EL GOLEA DEV — Offline-first license verifier for Web/Electron clients. */
(function (global) {
  const CACHE_KEY = 'elgolea_license_cache';
  const textEncoder = new TextEncoder();

  function base64UrlToBytes(value) {
    const normalized = value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - value.length % 4) % 4);
    const raw = atob(normalized);
    return Uint8Array.from(raw, ch => ch.charCodeAt(0));
  }

  function pemToBytes(pem) {
    return base64UrlToBytes(pem.replace(/-----BEGIN PUBLIC KEY-----|-----END PUBLIC KEY-----|\s/g, ''));
  }

  async function verify(license, publicKeyPem) {
    if (!license?.payload || !license?.signature || !publicKeyPem) return false;
    const key = await crypto.subtle.importKey('spki', pemToBytes(publicKeyPem), { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
    const canonical = btoa(unescape(encodeURIComponent(JSON.stringify(license.payload))))
      .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
    return crypto.subtle.verify('RSASSA-PKCS1-v1_5', key, base64UrlToBytes(license.signature), textEncoder.encode(canonical));
  }

  function save(license) { localStorage.setItem(CACHE_KEY, JSON.stringify(license)); }
  function load() { try { return JSON.parse(localStorage.getItem(CACHE_KEY) || 'null'); } catch { return null; } }
  function isUsable(license, productCode, installationId, now = Date.now()) {
    const p = license?.payload;
    if (!p || p.productCode !== productCode || p.installationId !== installationId || !p.offlineAllowed) return false;
    if (p.expiresAt && now >= Date.parse(p.expiresAt)) return false;
    if (p.offlineGraceUntil && now >= Date.parse(p.offlineGraceUntil)) return false;
    return p.plan === 'PRO_LIFETIME' || !!p.expiresAt;
  }

  global.ElGoleaOfflineLicense = { verify, save, load, isUsable };
})(window);
