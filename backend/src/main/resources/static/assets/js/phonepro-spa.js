// =============================================================================
// PhonePro SPA Router (hardened, 2026-11-15)
// Video pattern: sidebar + header stay frozen; only <main class="main-wrapper">
// is swapped with a fade-out / rise-in crossfade. No full page reloads.
//
// Hardening vs the original (dead) router:
//  - External scripts are NEVER re-executed (a second `const PhonePro` in
//    phonepro-api.js would crash the page). Missing libs load once, then persist.
//  - Page inline scripts run exactly once per path. Their DOMContentLoaded
//    handlers are captured (see the permanent addEventListener patch below) and
//    REPLAYED on every later visit against the fresh DOM — re-running the raw
//    script would throw on top-level `let`/`const` redeclaration.
//  - The capture patch is installed at boot (this file loads in <head>, before
//    the page's own body-end script), so the landing page's handlers are
//    captured too. While the document is still loading, handlers are ALSO
//    registered for real so the first natural DOMContentLoaded fires them.
//  - `transitioning` is reset in a finally block (the original wedged forever
//    after a failed fetch).
//  - The swap replaces the single wrapper (no stacked mains in the flex layout).
//  - Any anomaly falls back to a classic full navigation.
// =============================================================================
(function () {
    'use strict';
    if (typeof window === 'undefined') return;
    if (window.location.pathname.endsWith('login.html')) return;
    if (window.__PP_SPA_ACTIVE__) return;
    window.__PP_SPA_ACTIVE__ = true;

    var handlersByPath = {};   // path -> [DOMContentLoaded handlers]
    var executedPaths = {};    // path -> true once its inline scripts ran
    var scrollCache = {};      // path -> scrollY
    var capturePath = window.location.pathname; // bucket currently collecting handlers
    var transitioning = false;

    // Page-owned fragments: every page keeps its modals / print areas as body
    // children AFTER .app-layout (purchase-modal, checkout-modal, ...). They
    // must travel with the page or its scripts find null elements. Runtime
    // nodes created by phonepro-api.js (toast container) are persistent and
    // are never touched.
    var PERSISTENT_BODY_IDS = { 'toast-container': true };
    var currentFragments = null; // null until the first transition seeds it

    function bodyExtras(rootDoc) {
        var body = rootDoc.body;
        if (!body) return [];
        return Array.prototype.filter.call(body.children, function (el) {
            if (el.tagName === 'SCRIPT') return false;
            if (el.classList && el.classList.contains('app-layout')) return false;
            if (!el.id) return false;
            if (PERSISTENT_BODY_IDS[el.id]) return false;
            return true;
        });
    }

    // ---- Permanent capture patch: record per-page init handlers -------------
    var origDocAdd = document.addEventListener.bind(document);
    var origWinAdd = window.addEventListener.bind(window);

    function isInitType(target, type) {
        if (type === 'DOMContentLoaded') return true;
        if (target === window && type === 'load') return true;
        return false;
    }

    document.addEventListener = function (type, fn, opts) {
        if (isInitType(document, type) && typeof fn === 'function') {
            var bucket = handlersByPath[capturePath] || (handlersByPath[capturePath] = []);
            if (bucket.indexOf(fn) === -1) bucket.push(fn);
            if (document.readyState !== 'loading') {
                // SPA-time registration: the real event already fired and will
                // never fire again; the router replays the bucket after swap.
                return;
            }
        }
        return origDocAdd(type, fn, opts);
    };

    window.addEventListener = function (type, fn, opts) {
        if (isInitType(window, type) && typeof fn === 'function') {
            var bucket = handlersByPath[capturePath] || (handlersByPath[capturePath] = []);
            if (bucket.indexOf(fn) === -1) bucket.push(fn);
            if (document.readyState !== 'loading') return;
        }
        return origWinAdd(type, fn, opts);
    };

    // The landing page's own scripts execute naturally after this file.
    executedPaths[window.location.pathname] = true;
    try {
        window.history.replaceState({ ppSpa: true, path: window.location.pathname }, document.title, window.location.href);
    } catch (e) { /* non-fatal */ }

    // ---- Helpers -------------------------------------------------------------
    function syncSidebar(path) {
        var aside = document.querySelector('aside.sidebar');
        if (!aside) return;
        aside.querySelectorAll('a.nav-link').forEach(function (a) {
            a.classList.toggle('active', a.getAttribute('href') === path);
        });
    }

    function applyPageStyles(doc, path) {
        document.querySelectorAll('style[data-pp-spa]').forEach(function (s) { s.remove(); });
        doc.querySelectorAll('head style').forEach(function (st) {
            var txt = st.textContent || '';
            if (txt.indexOf('html{background:#070B14}') !== -1) return; // the anti-flash mask, identical on all pages
            var clone = document.createElement('style');
            clone.textContent = txt;
            clone.setAttribute('data-pp-spa', path);
            document.head.appendChild(clone);
        });
    }

    function loadExternal(src) {
        return new Promise(function (resolve) {
            var s = document.createElement('script');
            s.src = src;
            s.onload = function () { resolve(); };
            s.onerror = function () { resolve(); };
            document.head.appendChild(s);
        });
    }

    function scriptAlreadyLoaded(src) {
        if (document.querySelector('script[src="' + src + '"]')) return true;
        try {
            var abs = new URL(src, window.location.origin).href;
            if (document.querySelector('script[src="' + abs + '"]')) return true;
        } catch (e) { /* ignore */ }
        return false;
    }

    function replayHandlers(path) {
        var hs = handlersByPath[path] || [];
        hs.forEach(function (fn) {
            try { fn.call(document, new Event('DOMContentLoaded')); }
            catch (e) { console.error('PP-SPA init handler error on ' + path + ':', e); }
        });
    }

    async function runPageScripts(doc, path) {
        var scripts = Array.prototype.slice.call(doc.querySelectorAll('script'));
        // 1) External scripts: load only the ones never loaded before.
        for (var i = 0; i < scripts.length; i++) {
            var src = scripts[i].getAttribute('src');
            if (src && !scriptAlreadyLoaded(src)) {
                await loadExternal(src);
            }
        }
        // 2) Inline scripts: execute once per path; on revisits replay handlers.
        if (executedPaths[path]) {
            replayHandlers(path);
            return;
        }
        capturePath = path;
        try {
            scripts.forEach(function (sc) {
                if (sc.getAttribute('src')) return;
                var code = sc.textContent;
                if (!code || !code.trim()) return;
                var el = document.createElement('script');
                el.textContent = code;
                document.body.appendChild(el);
                el.remove();
            });
        } finally {
            executedPaths[path] = true;
            capturePath = window.location.pathname;
        }
        replayHandlers(path);
    }

    // ---- Transition engine ----------------------------------------------------
    async function transitionTo(urlStr, push) {
        if (transitioning) return;
        var url;
        try { url = new URL(urlStr, window.location.origin); } catch (e) { window.location.href = urlStr; return; }
        var path = url.pathname;
        var current = document.querySelector('main.main-wrapper');
        if (!current) { window.location.href = urlStr; return; }
        transitioning = true;
        scrollCache[window.location.pathname] = window.scrollY || document.documentElement.scrollTop || 0;
        try {
            var res = await fetch(url.href, { credentials: 'same-origin' });
            if (!res.ok) throw new Error('HTTP ' + res.status);
            var text = await res.text();
            var doc = new DOMParser().parseFromString(text, 'text/html');
            var fresh = doc.querySelector('main.main-wrapper');
            if (!fresh) throw new Error('target page has no main.main-wrapper');

            // Fade the old view out (chrome/sidebar untouched).
            current.style.transition = 'opacity 140ms ease, transform 140ms ease';
            current.style.opacity = '0';
            current.style.transform = 'translateY(4px)';
            await new Promise(function (r) { setTimeout(r, 145); });

            // Single-element swap; the fresh wrapper runs the CSS pp-rise-in.
            var imported = document.importNode(fresh, true);
            current.replaceWith(imported);

            // Swap the page-owned body fragments (modals / print areas).
            if (currentFragments === null) currentFragments = bodyExtras(document);
            currentFragments.forEach(function (n) { if (n.parentNode) n.parentNode.removeChild(n); });
            currentFragments = bodyExtras(doc).map(function (frag) {
                var imp = document.importNode(frag, true);
                document.body.appendChild(imp);
                return imp;
            });

            if (doc.title) document.title = doc.title;
            applyPageStyles(doc, path);
            if (push) {
                try { window.history.pushState({ ppSpa: true, path: path }, doc.title, url.href); } catch (e) { /* non-fatal */ }
            }
            syncSidebar(path);
            await runPageScripts(doc, path);

            // Parity with a full load: re-run session/licence enforcement
            // (it also re-injects the trial banner into the fresh wrapper).
            try {
                if (window.PhonePro && PhonePro.auth && PhonePro.auth.checkAndEnforce) {
                    PhonePro.auth.checkAndEnforce();
                }
            } catch (e) { /* non-fatal */ }

            var y = (!push && scrollCache[path]) ? scrollCache[path] : 0;
            window.scrollTo(0, y);
        } catch (err) {
            console.warn('PP-SPA: falling back to full navigation:', err);
            window.location.href = urlStr;
        } finally {
            transitioning = false;
        }
    }

    // ---- Click interception ---------------------------------------------------
    document.addEventListener('click', function (e) {
        if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
        var a = e.target && e.target.closest ? e.target.closest('a') : null;
        if (!a) return;
        var href = a.getAttribute('href');
        if (!href || href.charAt(0) === '#') return;
        if (/^(javascript|mailto|tel):/i.test(href)) return;
        if (a.target && a.target !== '_self') return;
        if (a.hasAttribute('download')) return;
        var url;
        try { url = new URL(a.href, window.location.origin); } catch (err) { return; }
        if (url.origin !== window.location.origin) return;
        if (!/\.html$/.test(url.pathname)) return;
        if (url.pathname.endsWith('login.html')) return; // logout etc. = full navigation
        if (url.pathname === window.location.pathname && !url.search) return;
        e.preventDefault();
        transitionTo(url.href, true);
    });

    // ---- Back / Forward ---------------------------------------------------------
    window.addEventListener('popstate', function () {
        if (/\.html$/.test(window.location.pathname) && !window.location.pathname.endsWith('login.html')) {
            transitionTo(window.location.href, false);
        } else {
            window.location.reload();
        }
    });
})();
