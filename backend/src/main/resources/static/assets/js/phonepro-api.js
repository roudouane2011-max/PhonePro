/**
 * PhonePro Core API Client & Shared State
 *
 * PHASE 0 CHANGES
 *  - sends "Authorization: Bearer <token>" on every API call (was never sent)
 *  - keeps a short-lived access token + a refresh token, renews silently on 401
 *  - sends the user back to login.html when the session is really gone
 *  - storeId / userId now come from the login response instead of being hardcoded
 *  - esc() helper for values injected into the DOM
 *
 * Everything below the "REPAIRS" section is unchanged.
 */
const PhonePro = {
    apiBase: "/api/v1",

    K: {
        access: 'phonepro_token',
        refresh: 'phonepro_refresh',
        storeId: 'phonepro_store_id',
        userId: 'phonepro_user_id',
        userName: 'phonepro_user',
        storeName: 'phonepro_store_name'
    },

    // kept only so old pages never break before the first login
    FALLBACK_STORE_ID: "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    FALLBACK_USER_ID: "00000000-0000-0000-0000-000000000001",

    // ---------- session state ----------
    // Remember-me split: a persistent session lives in localStorage; a
    // session-only one in sessionStorage. Reads check the session store
    // first; writes go to whichever store currently holds the session.
    _get(key) {
        const v = sessionStorage.getItem(key);
        return v !== null ? v : localStorage.getItem(key);
    },
    _activeStore() {
        return sessionStorage.getItem(this.K.access) ? sessionStorage : localStorage;
    },
    _set(key, value) {
        this._activeStore().setItem(key, value);
    },

    get token() { return this._get(this.K.access); },
    get refreshToken() { return this._get(this.K.refresh); },
    get storeId() { return this._get(this.K.storeId) || this.FALLBACK_STORE_ID; },
    set storeId(v) { if (v) this._set(this.K.storeId, v); },
    get currentUserId() { return this._get(this.K.userId) || this.FALLBACK_USER_ID; },
    get currentTechnicianId() { return this.currentUserId; },
    get currentUserName() { return this._get(this.K.userName) || ''; },
    get storeName() { return this._get(this.K.storeName) || 'PhonePro'; },

    saveSession(data) {
        if (!data) return;
        const store = this._activeStore();
        const other = store === localStorage ? sessionStorage : localStorage;
        Object.values(this.K).forEach(k => other.removeItem(k));
        if (data.token) store.setItem(this.K.access, data.token);
        if (data.refreshToken) store.setItem(this.K.refresh, data.refreshToken);
        if (data.storeId) store.setItem(this.K.storeId, data.storeId);
        if (data.storeName) store.setItem(this.K.storeName, data.storeName);
        if (data.userId) store.setItem(this.K.userId, data.userId);
        if (data.username) store.setItem(this.K.userName, data.username);
    },

    clearSession() {
        Object.values(this.K).forEach(k => {
            localStorage.removeItem(k);
            sessionStorage.removeItem(k);
        });
    },

    redirectToLogin() {
        if (!window.location.pathname.endsWith('login.html')) {
            window.location.href = '/login.html';
        }
    },

    /** Escape a value before it is placed inside innerHTML. */
    esc(value) {
        if (value === null || value === undefined) return '';
        return String(value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
    },

    async tryRefresh() {
        const rt = this.refreshToken;
        if (!rt) return false;
        try {
            const res = await fetch(`${this.apiBase}/auth/refresh`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ refreshToken: rt })
            });
            if (!res.ok) return false;
            const data = await res.json();
            if (!data || !data.token) return false;
            this._set(this.K.access, data.token);
            if (data.refreshToken) this._set(this.K.refresh, data.refreshToken);
            return true;
        } catch (e) {
            console.warn('Token refresh failed:', e);
            return false;
        }
    },

    /**
     * The desktop launcher hands the per-install secret to this page exactly
     * once, in the launch URL fragment (#ds=...). Keep it for this tab
     * session only and scrub the fragment so it never leaks into history,
     * links or screenshots.
     */
    captureDesktopSecret() {
        try {
            if (window.location.hash && window.location.hash.indexOf('ds=') >= 0) {
                const ds = new URLSearchParams(window.location.hash.substring(1)).get('ds');
                if (ds) {
                    sessionStorage.setItem('phonepro_desktop_secret', ds);
                    history.replaceState(null, '', window.location.pathname + window.location.search);
                }
            }
        } catch (e) { /* best effort: without it the user simply logs in by password */ }
    },

    async tryLocalDesktopLogin() {
        try {
            const headers = { 'Content-Type': 'application/json' };
            const ds = sessionStorage.getItem('phonepro_desktop_secret');
            if (ds) headers['X-Desktop-Secret'] = ds;
            const res = await fetch(`${this.apiBase}/auth/local-desktop-token`, {
                method: 'POST',
                headers
            });
            if (!res.ok) return false;
            const data = await res.json();
            if (data && data.success && data.token) {
                this.saveSession(data);
                return true;
            }
            return false;
        } catch (e) {
            return false;
        }
    },

    // ---------- core request ----------
    async request(endpoint, options = {}, allowRetry = true) {
        const url = endpoint.startsWith('http') ? endpoint : `${this.apiBase}${endpoint}`;
        const headers = {
            'Content-Type': 'application/json',
            ...(options.headers || {})
        };
        // FormData uploads: the browser must set the multipart Content-Type
        // (with its boundary) itself; forcing application/json breaks them.
        if (typeof FormData !== 'undefined' && options.body instanceof FormData) {
            delete headers['Content-Type'];
        }

        let token = this.token;
        if (!token && allowRetry) {
            const loggedIn = await this.tryLocalDesktopLogin();
            if (loggedIn) token = this.token;
        }
        if (token) headers['Authorization'] = `Bearer ${token}`;

        let res;
        try {
            res = await fetch(url, { ...options, headers });
        } catch (networkError) {
            console.error(`Network error on [${options.method || 'GET'} ${url}]:`, networkError);
            throw new Error('تعذر الاتصال بالخادم. تحقق من الشبكة ثم أعد المحاولة.');
        }

        // expired access token -> renew once, then replay the request
        if (res.status === 401 && allowRetry) {
            let renewed = false;
            if (this.refreshToken) {
                renewed = await this.tryRefresh();
            }
            if (!renewed) {
                renewed = await this.tryLocalDesktopLogin();
            }
            if (renewed) return this.request(endpoint, options, false);
        }

        if (res.status === 401) {
            this.clearSession();
            this.redirectToLogin();
            throw new Error('انتهت الجلسة. يرجى تسجيل الدخول من جديد.');
        }

        if (!res.ok) {
            const errData = await res.json().catch(() => ({ message: res.statusText }));
            const error = new Error(errData.message || `Erreur serveur: ${res.status}`);
            error.status = res.status;
            throw error;
        }
        if (res.status === 204) return null;
        return await res.json();
    },

    // --- REPAIRS ---
    repairs: {
        async getKanban(storeId = PhonePro.storeId) {
            return PhonePro.request(`/repairs/kanban?storeId=${storeId}`);
        },

        async getList(storeId = PhonePro.storeId, query = '', page = 0, size = 20) {
            const q = query ? `&query=${encodeURIComponent(query)}` : '';
            return PhonePro.request(`/repairs?storeId=${storeId}&page=${page}&size=${size}${q}`);
        },

        async getDetails(ticketId) {
            return PhonePro.request(`/repairs/${ticketId}`);
        },

        async createTicket(payload) {
            return PhonePro.request('/repairs', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    userId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async updateStatus(ticketId, newStatus, notes = '') {
            return PhonePro.request(`/repairs/${ticketId}/status`, {
                method: 'PATCH',
                body: JSON.stringify({
                    status: newStatus,
                    notes: notes,
                    userId: PhonePro.currentUserId
                })
            });
        },

        async revealPasscode(ticketId, technicianId = PhonePro.currentTechnicianId, reason = 'Diagnostic atelier') {
            return PhonePro.request(`/repairs/${ticketId}/passcode?technicianId=${technicianId}&reason=${encodeURIComponent(reason)}`);
        },

        async addPart(ticketId, productId, quantity = 1) {
            return PhonePro.request(`/repairs/${ticketId}/parts`, {
                method: 'POST',
                body: JSON.stringify({ productId, quantity })
            });
        },

        async addPayment(ticketId, amount, paymentType = 'FINAL_PAYMENT', paymentMethod = 'CASH', notes = '') {
            return PhonePro.request(`/repairs/${ticketId}/payments`, {
                method: 'POST',
                body: JSON.stringify({
                    amount,
                    paymentType,
                    paymentMethod,
                    cashierId: PhonePro.currentUserId,
                    notes
                })
            });
        }
    },

    // --- USED PHONES & POLICE REGISTER ---
    usedPhones: {
        async checkBlacklist(imei) {
            return PhonePro.request(`/used-phones/blacklist-check?imei=${encodeURIComponent(imei)}`);
        },

        async purchase(payload) {
            return PhonePro.request('/used-phones/purchase', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    userId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async getPoliceRegister(storeId = PhonePro.storeId, page = 0, size = 50) {
            return PhonePro.request(`/used-phones/police-register?storeId=${storeId}&page=${page}&size=${size}`);
        },

        async revealSellerCin(purchaseId, auditorId = PhonePro.currentUserId, reason = 'Contrôle légal') {
            return PhonePro.request(`/used-phones/${purchaseId}/reveal-cin?auditorId=${auditorId}&reason=${encodeURIComponent(reason)}`);
        }
    },

    // --- FLEXY OPERATORS & FLOAT ---
    flexy: {
        async getOperators(storeId = PhonePro.storeId) {
            return PhonePro.request(`/flexy/operators?storeId=${storeId}`);
        },

        async topup(operatorCode, amount) {
            return PhonePro.request('/flexy/topup', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    operatorCode,
                    amount,
                    cashierId: PhonePro.currentUserId
                })
            });
        },

        async sell(operatorCode, phoneNumber, amount) {
            return PhonePro.request('/flexy/sell', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    operatorCode,
                    phoneNumber,
                    amount,
                    cashierId: PhonePro.currentUserId
                })
            });
        },

        async getTransactions(storeId = PhonePro.storeId, page = 0, size = 50) {
            return PhonePro.request(`/flexy/transactions?storeId=${storeId}&page=${page}&size=${size}`);
        }
    },

    // --- CATALOG & INVENTORY ---
    catalog: {
        async getBrands() {
            return PhonePro.request('/catalog/brands');
        },

        async getModels(brandId) {
            return PhonePro.request(`/catalog/brands/${brandId}/models`);
        },

        async getProducts(storeId = PhonePro.storeId, query = '') {
            const q = query ? `&query=${encodeURIComponent(query)}` : '';
            return PhonePro.request(`/catalog/products?storeId=${storeId}${q}`);
        },

        async getSpareParts(storeId = PhonePro.storeId) {
            return PhonePro.request(`/catalog/spare-parts?storeId=${storeId}`);
        },

        async getStockPhones(storeId = PhonePro.storeId, query = '') {
            const q = query ? `&query=${encodeURIComponent(query)}` : '';
            return PhonePro.request(`/catalog/stock-phones?storeId=${storeId}${q}`);
        }
    },

    // --- PRODUCTS & INVENTORY CRUD ---
    products: {
        async getList(storeId = PhonePro.storeId, query = '', productType = '', categoryId = '', page = 0, size = 50) {
            let url = `/products?storeId=${storeId}&page=${page}&size=${size}`;
            if (query) url += `&query=${encodeURIComponent(query)}`;
            if (productType && productType !== 'ALL') url += `&productType=${encodeURIComponent(productType)}`;
            if (categoryId) url += `&categoryId=${encodeURIComponent(categoryId)}`;
            return PhonePro.request(url);
        },

        async getById(id) {
            return PhonePro.request(`/products/${id}`);
        },

        async create(payload) {
            return PhonePro.request('/products', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    userId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async update(id, payload) {
            return PhonePro.request(`/products/${id}`, {
                method: 'PUT',
                body: JSON.stringify({
                    userId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async delete(id) {
            return PhonePro.request(`/products/${id}?userId=${PhonePro.currentUserId}`, {
                method: 'DELETE'
            });
        },

        async adjustStock(productId, adjustedQuantity, reason, isAbsolute = false, notes = '') {
            return PhonePro.request('/products/adjust-stock', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    userId: PhonePro.currentUserId,
                    productId: productId,
                    adjustedQuantity: adjustedQuantity,
                    isAbsoluteNewStock: isAbsolute,
                    reason: reason,
                    notes: notes
                })
            });
        },

        async getLowStock(storeId = PhonePro.storeId) {
            return PhonePro.request(`/products/low-stock?storeId=${storeId}`);
        },

        async getStats(storeId = PhonePro.storeId) {
            return PhonePro.request(`/products/stats?storeId=${storeId}`);
        },

        async getByBarcode(barcode, storeId = PhonePro.storeId) {
            return PhonePro.request(`/products/barcode/${encodeURIComponent(barcode)}?storeId=${storeId}`);
        }
    },

    // --- SUPPLIERS & PURCHASES ---
    suppliers: {
        async getList(storeId = PhonePro.storeId) {
            return PhonePro.request(`/suppliers?storeId=${storeId}`);
        },

        async getActive(storeId = PhonePro.storeId) {
            return PhonePro.request(`/suppliers/active?storeId=${storeId}`);
        },

        async create(payload) {
            return PhonePro.request('/suppliers', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    ...payload
                })
            });
        },

        async createPurchase(payload) {
            return PhonePro.request('/suppliers/purchases', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    userId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async getPurchases(storeId = PhonePro.storeId, page = 0, size = 50) {
            return PhonePro.request(`/suppliers/purchases?storeId=${storeId}&page=${page}&size=${size}`);
        },

        async remove(id, storeId = PhonePro.storeId) {
            return PhonePro.request(`/suppliers/${id}?storeId=${storeId}`, {
                method: 'DELETE'
            });
        }
    },

    // --- CUSTOMERS ---
    customers: {
        async search(query = '') {
            return PhonePro.request(`/customers?storeId=${PhonePro.storeId}&query=${encodeURIComponent(query)}`);
        },

        async create(payload) {
            return PhonePro.request('/customers', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    ...payload
                })
            });
        }
    },

    // --- SALES / POS ---
    sales: {
        async create(payload) {
            return PhonePro.request('/sales', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    cashierId: PhonePro.currentUserId,
                    ...payload
                })
            });
        },

        async getList(storeId = PhonePro.storeId, page = 0, size = 30) {
            return PhonePro.request(`/sales?storeId=${storeId}&page=${page}&size=${size}`);
        }
    },

    // --- INSTALLMENTS & VIP ---
    installments: {
        async list(status = 'ALL', storeId = PhonePro.storeId) {
            const q = status && status !== 'ALL' ? `&status=${encodeURIComponent(status)}` : '';
            return PhonePro.request(`/installments?storeId=${storeId}${q}`);
        },

        async details(id) {
            return PhonePro.request(`/installments/${id}`);
        },

        async checkout(payload) {
            return PhonePro.request('/installments/checkout', {
                method: 'POST',
                body: JSON.stringify({
                    storeId: PhonePro.storeId,
                    ...payload
                })
            });
        },

        async pay(id, payload) {
            return PhonePro.request(`/installments/${id}/pay`, {
                method: 'POST',
                body: JSON.stringify(payload)
            });
        }
    },

    // --- AUTH & LICENSING ---
    auth: {
        async getStatus() {
            return PhonePro.request('/auth/status');
        },

        async checkAndEnforce() {
            if (window.location.pathname.endsWith('login.html')) return;
            try {
                if (!PhonePro.token) {
                    PhonePro.redirectToLogin();
                    return;
                }
                const status = await this.getStatus();
                if (!status.registered || (!status.trialActive && status.plan !== 'PRO_LIFETIME' && status.plan !== 'PRO_365_DAYS')) {
                    window.location.href = '/login.html';
                    return;
                }

                if (status.storeName) {
                    PhonePro._set('phonepro_store_name', status.storeName);
                    const storeNameEl = document.querySelector('.sidebar-header .logo-text span');
                    if (storeNameEl) {
                        storeNameEl.textContent = status.storeName;
                    }
                }

                if (status.trialActive) {
                    this.renderTrialBanner(status.daysRemaining);
                }
            } catch (e) {
                console.warn('Licensing verification warning:', e);
            }
        },

        renderTrialBanner(daysRemaining) {
            if (document.getElementById('phonepro-trial-banner')) return;
            const banner = document.createElement('div');
            banner.id = 'phonepro-trial-banner';
            banner.style.cssText = `
                background: linear-gradient(90deg, #0F1A3D 0%, #1A2D6B 100%);
                color: #ffffff;
                padding: 10px 20px;
                font-size: 14px;
                font-weight: 700;
                display: flex;
                align-items: center;
                justify-content: space-between;
                box-shadow: 0 2px 10px rgba(0,0,0,0.3);
                z-index: 9999;
                direction: rtl;
                border-bottom: 2px solid #C9A84C;
            `;
            banner.innerHTML = `
                <div style="display:flex; align-items:center; gap:10px;">
                    <span style="display: inline-flex; color: #C9A84C;"><svg width="18" height="18" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z"></path></svg></span>
                    <span>نسخة تجريبية مجانية: متبقي لك <strong>${daysRemaining}</strong> يوم / أيام للاستمتاع بكافة مزايا البرنامج.</span>
                </div>
                <div style="display:flex; align-items:center; gap:12px;">
                    <a href="/login.html" style="background:linear-gradient(135deg,#C9A84C,#E8C76A); color:#0F1A3D; padding:5px 14px; border-radius:6px; text-decoration:none; font-size:12.5px; font-weight:800; box-shadow:0 1px 3px rgba(0,0,0,0.2);"> إدخال مفتاح التفعيل الدائم
                    </a>
                </div>
            `;

            const wrapper = document.querySelector('.main-wrapper') || document.body;
            if (wrapper.firstChild) {
                wrapper.insertBefore(banner, wrapper.firstChild);
            } else {
                wrapper.appendChild(banner);
            }
        },

        logout() {
            PhonePro.clearSession();
            window.location.href = '/login.html';
        }
    },

    // UI Toast notifications
    showToast(message, type = 'info') {
        let container = document.getElementById('toast-container');
        if (!container) {
            container = document.createElement('div');
            container.id = 'toast-container';
            container.style.cssText = 'position: fixed; bottom: 20px; left: 20px; z-index: 9999; display: flex; flex-direction: column; gap: 10px;';
            document.body.appendChild(container);
        }

        const toast = document.createElement('div');
        const typeColors = {
            success: '#10b981',
            error: '#ef4444',
            info: '#C9A84C',
            warning: '#f59e0b'
        };
        const accent = typeColors[type] || typeColors.info;

        toast.style.cssText = `
            background: #0D1424;
            border: 1px solid ${accent};
            border-inline-start: 4px solid ${accent};
            color: #fff;
            padding: 12px 20px;
            border-radius: 8px;
            font-size: 0.9rem;
            font-weight: 700;
            box-shadow: 0 4px 15px rgba(0,0,0,0.3);
            display: flex;
            align-items: center;
            gap: 10px;
            direction: rtl;
            animation: fadeIn 0.3s ease;
        `;
        toast.innerHTML = `<span>${PhonePro.esc(message)}</span>`;
        container.appendChild(toast);

        setTimeout(() => {
            toast.style.opacity = '0';
            toast.style.transition = 'opacity 0.3s ease';
            setTimeout(() => toast.remove(), 300);
        }, 4000);
    }
};

// Capture the launcher's desktop secret before anything can call the
// local-desktop-token endpoint.
PhonePro.captureDesktopSecret();

// Automatic session + licence enforcement.
// Direct entry: with no session yet, first ask the local desktop endpoint
// (the launcher handed this page its secret in the #ds fragment) and only
// fall back to the login card when that honest attempt fails. Redirecting
// before trying was the bug that showed the login page to every customer
// who had just installed from the store.
if (typeof window !== 'undefined' && !window.location.pathname.endsWith('login.html')) {
    if (!PhonePro.token) {
        PhonePro.tryLocalDesktopLogin().then((ok) => {
            if (ok) {
                if (document.readyState === 'loading') {
                    window.addEventListener('DOMContentLoaded', () => {
                        PhonePro.auth.checkAndEnforce();
                    });
                } else {
                    PhonePro.auth.checkAndEnforce();
                }
            } else {
                PhonePro.redirectToLogin();
            }
        });
    } else {
        window.addEventListener('DOMContentLoaded', () => {
            PhonePro.auth.checkAndEnforce();
        });
    }
}

window.PhonePro = PhonePro;

// ---------- Unified sidebar: ONE source of truth, rendered on every app page ----------
const PHONEPRO_SIDEBAR_HTML = `
      <div class="sidebar-header">
        <div class="logo-badge"><img src="/assets/img/phonepro-logo.png" alt="PhonePro" style="width:26px;height:26px;object-fit:contain"></div>
        <div class="logo-text">
          <h1>PhonePro</h1>
          <span>ERP &amp; Repair Workshop</span>
        </div>
      </div>

      <nav class="sidebar-nav">
        <div class="nav-section-title">لوحة القيادة</div>
        <a href="/index.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 12l2-2m0 0l7-7 7 7M5 10v10a1 1 0 001 1h3m10-11l2 2m-2-2v10a1 1 0 01-1 1h-3m-6 0a1 1 0 001-1v-4a1 1 0 011-1h2a1 1 0 011 1v4a1 1 0 001 1m-6 0h6"></path></svg>
          <span>الرئيسية</span>
        </a>
        <a href="/pos.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M3 3h2l.4 2M7 13h10l4-8H5.4M7 13L5.4 5M7 13l-2.293 2.293c-.63.63-.184 1.707.707 1.707H17m0 0a2 2 0 100 4 2 2 0 000-4zm-8 2a2 2 0 11-4 0 2 2 0 014 0z"></path></svg>
          <span>نقطة البيع</span>
        </a>
        <a href="/intake.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 4v16m8-8H4"></path></svg>
          <span>استلام جهاز جديد</span>
        </a>

        

        <div class="nav-section-title">المخزن والمنتجات</div>
        <a href="/products.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M20 7l-8-4-8 4m16 0l-8 4m8-4v10l-8 4m0-10L4 7m8 4v10M4 7v10l8 4"></path></svg>
          <span>المخزن والمنتجات</span>
        </a>
        <a href="/stock-phones.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 18h.01M8 21h8a2 2 0 002-2V5a2 2 0 00-2-2H8a2 2 0 00-2 2v14a2 2 0 002 2z"></path></svg>
          <span>مخزون الهواتف</span>
        </a>
        <a href="/suppliers.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M17 20h5v-2a3 3 0 00-5.356-1.857M17 20H7m10 0v-2c0-.656-.126-1.283-.356-1.857M7 20H2v-2a3 3 0 015.356-1.857M7 20v-2c0-.656.126-1.283.356-1.857m0 0a5.002 5.002 0 019.288 0M15 7a3 3 0 11-6 0 3 3 0 016 0zm6 3a2 2 0 11-4 0 2 2 0 014 0zM7 10a2 2 0 11-4 0 2 2 0 014 0z"></path></svg>
          <span>الموردين وفواتير الشراء</span>
        </a>

        <div class="nav-section-title">ورشة الصيانة</div>
        <a href="/repairs.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M10.325 4.317c.426-1.756 2.924-1.756 3.35 0a1.724 1.724 0 002.573 1.066c1.543-.94 3.31.826 2.37 2.37a1.724 1.724 0 001.065 2.572c1.756.426 1.756 2.924 0 3.35a1.724 1.724 0 00-1.066 2.573c.94 1.543-.826 3.31-2.37 2.37a1.724 1.724 0 00-2.572 1.065c-.426 1.756-2.924 1.756-3.35 0a1.724 1.724 0 00-2.573-1.066c-1.543.94-3.31-.826-2.37-2.37a1.724 1.724 0 00-1.065-2.572c-1.756-.426-1.756-2.924 0-3.35a1.724 1.724 0 001.066-2.573c-.94-1.543.826-3.31 2.37-2.37.996.608 2.296.07 2.572-1.065z"></path><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M15 12a3 3 0 11-6 0 3 3 0 016 0z"></path></svg>
          <span>لوحة الصيانة</span>
        </a>
        <div class="nav-section-title">المبيعات والمستعمل</div>
        <a href="/police-register.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z"></path></svg>
          <span>سجل شراء المستعمل</span>
        </a>

        <div class="nav-section-title">شحن الرصيد والخدمات</div>
        <a href="/flexy.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M13 10V3L4 14h7v7l9-11h-7z"></path></svg>
          <span>رصيد فليكسي</span>
        </a>
      <div class="nav-section-title">المالية والحسابات</div>
        <a href="/finance.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8c-1.657 0-3 .895-3 2s1.343 2 3 2 3 .895 3 2-1.343 2-3 2m0-8c1.11 0 2.08.402 2.599 1M12 8V7m0 1v8m0 0v1m0-1c-1.11 0-2.08-.402-2.599-1M21 12a9 9 0 11-18 0 9 9 0 0118 0z"></path></svg>
          <span>الصندوق والديون</span>
        </a>
        <a href="/installments.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 7V3m8 4V3m-9 8h10M5 21h14a2 2 0 002-2V7a2 2 0 00-2-2H5a2 2 0 00-2 2v12a2 2 0 002 2z"></path></svg>
          <span>البيع بالتقسيط</span>
        </a>

        <div class="nav-section-title">النظام</div>
        <a href="/settings.html" class="nav-link">
          <svg fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 8h9m4 0h3M4 16h3m4 0h9"></path><circle cx="15" cy="8" r="2"></circle><circle cx="9" cy="16" r="2"></circle></svg>
          <span>الإعدادات</span>
        </a>
      </nav>

      <div class="sidebar-footer">
        <div class="user-snippet">
          <div class="user-avatar" id="sb-user-avatar">؟</div>
          <div class="user-info">
            <div class="name" id="sb-user-name">المستخدم</div>
            <div class="role" id="sb-user-role"></div>
          </div>
          <button type="button" id="sb-logout-btn" title="تسجيل الخروج" onclick="if(window.PhonePro&&PhonePro.ui&&PhonePro.ui.logout){PhonePro.ui.logout();}else{localStorage.clear();sessionStorage.clear();window.location.href='/login.html';}" style="margin-right:auto;background:rgba(239,68,68,0.14);border:1px solid rgba(239,68,68,0.35);color:#f87171;border-radius:8px;padding:6px 10px;cursor:pointer;display:inline-flex;align-items:center;gap:5px;font-family:inherit;font-size:0.78rem;font-weight:700;">
            <svg width="15" height="15" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M17 16l4-4m0 0l-4-4m4 4H7m6 4v1a3 3 0 01-3 3H6a3 3 0 01-3-3V7a3 3 0 013-3h4a3 3 0 013 3v1"></path></svg>
            <span>خروج</span>
          </button>
        </div>
      </div>
    `;
function renderPhoneProSidebar() {
    const aside = document.querySelector('aside.sidebar');
    if (!aside) return;
    aside.innerHTML = PHONEPRO_SIDEBAR_HTML;
    const path = window.location.pathname;
    aside.querySelectorAll('a.nav-link').forEach(a => {
        if (a.getAttribute('href') === path) a.classList.add('active');
    });
    const storedStore = PhonePro._get('phonepro_store_name');
    const storeSpan = aside.querySelector('.logo-text span');
    if (storeSpan && storedStore) storeSpan.textContent = storedStore;
    const uname = PhonePro.currentUserName || 'المستخدم';
    const nameEl = document.getElementById('sb-user-name');
    if (nameEl) nameEl.textContent = uname;
    const av = document.getElementById('sb-user-avatar');
    if (av) av.textContent = (uname.trim().charAt(0) || '؟').toUpperCase();
    const roleEl = document.getElementById('sb-user-role');
    if (roleEl) roleEl.textContent = storedStore || '';
}
document.addEventListener('DOMContentLoaded', renderPhoneProSidebar);
// Smooth page-leave (quick mask until the SPA round): brief fade-out before full navigations
document.addEventListener('click', function (e) {
    if (window.__PP_SPA_ACTIVE__) return; // the SPA router owns navigation now
    if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
    const a = e.target.closest ? e.target.closest('a') : null;
    if (!a || a.target === '_blank' || a.hasAttribute('download')) return;
    let url;
    try { url = new URL(a.href, window.location.origin); } catch (_) { return; }
    if (url.origin !== window.location.origin || !url.pathname.endsWith('.html')) return;
    if (url.pathname === window.location.pathname && url.search === window.location.search) return;
    e.preventDefault();
    document.body.classList.add('pp-leave');
    setTimeout(function () { window.location.href = url.href; }, 130);
});
window.addEventListener('pageshow', function () { document.body.classList.remove('pp-leave'); });
