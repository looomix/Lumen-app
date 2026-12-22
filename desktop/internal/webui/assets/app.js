/* Lumen Desktop UI controller. Talks only to the localhost engine API. */
(() => {
  "use strict";
  const $ = (id) => document.getElementById(id);

  const LANGS = window.LUMEN_LANGS || [{ code: "en", label: "English" }];
  const I18N = window.LUMEN_I18N || { en: {} };
  const SKINS = [
    { id: "system", key: "skin.system" },
    { id: "dark", key: "skin.dark" }, { id: "light", key: "skin.light" },
    { id: "midnight", key: "skin.midnight" }, { id: "ocean", key: "skin.ocean" },
    { id: "aurora", key: "skin.aurora" }, { id: "sunset", key: "skin.sunset" },
    { id: "sakura", key: "skin.sakura" }, { id: "nord", key: "skin.nord" }
  ];
  const PROTO_KEYS = { auto: "proto.auto", "masque": "proto.masque", "masque-h2": "proto.masque-h2", wg: "proto.wg", awg: "proto.awg" };
  const PROTO_LIST = ["auto", "masque", "masque-h2", "wg", "awg"];
  const LANG_ALIAS = { zh: "zh-Hans", "zh-CN": "zh-Hans", "zh-SG": "zh-Hans", "zh-TW": "zh-Hant", "zh-HK": "zh-Hant", "zh-MO": "zh-Hant", pt: "pt", "pt-BR": "pt", "pt-PT": "pt" };

  let lang = localStorage.getItem("lumen.lang") || guessLang();
  let skin = localStorage.getItem("lumen.skin") || "dark";
  let status = null;
  let page = "home";
  let serverProto = "auto";
  let endpoints = null;
  let settingsDirty = false;
  let lastLogSig = "";
  let lastScanRunning = false;
  let sparkData = [];
  let online = true;
  let authError = false;
  let updateInfo = null;
  let busy = false;
  let logLines = [];
  let logCursor = 0;
  let logOpen = false;
  let pollTimer = null;
  const skinMatcher = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;

  function guessLang() {
    const nav = (navigator.language || "en").trim();
    const lower = nav.toLowerCase();
    for (const l of LANGS) {
      if (l.code.toLowerCase() === lower) return l.code;
    }
    const base = lower.split("-")[0];
    const alias = LANG_ALIAS[lower] || LANG_ALIAS[base];
    if (alias) return alias;
    for (const l of LANGS) {
      if (l.code.toLowerCase().split("-")[0] === base) return l.code;
    }
    return "en";
  }

  function t(key, vars) {
    const table = I18N[lang] || {};
    let s = table[key];
    if (s === undefined) s = (I18N.en || {})[key];
    if (s === undefined) s = key;
    if (vars) {
      for (const k of Object.keys(vars)) s = s.replaceAll("{" + k + "}", String(vars[k]));
    }
    return s;
  }

  async function api(path, opts) {
    const o = Object.assign({ method: "GET", headers: {}, credentials: "same-origin" }, opts || {});
    o.headers = Object.assign({}, o.headers);
    if (o.body && typeof o.body !== "string") {
      o.body = JSON.stringify(o.body);
      o.headers["Content-Type"] = "application/json";
    }
    const resp = await fetch(path, o);
    const text = await resp.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) { data = null; }
    if (!resp.ok) {
      if (resp.status === 401) authError = true;
      const msg = resp.status === 401 ? t("error.session") : ((data && data.error) || ("HTTP " + resp.status));
      throw new Error(msg);
    }
    return data;
  }

  async function bootstrapSession() {
    const hash = location.hash || "";
    if (!hash.startsWith("#bootstrap=")) return;
    const code = decodeURIComponent(hash.slice("#bootstrap=".length));
    history.replaceState(null, "", location.pathname + location.search);
    const resp = await fetch("/api/session", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ bootstrap: code })
    });
    if (!resp.ok) throw new Error(t("error.session"));
    authError = false;
  }

  /* ---------- Formatting ---------- */
  function fmtBytes(n) {
    n = Number(n) || 0;
    if (n < 1024) return n.toFixed(0) + " B";
    const units = ["KB", "MB", "GB", "TB"];
    let v = n;
    let i = -1;
    do { v /= 1024; i++; } while (v >= 1024 && i < units.length - 1);
    return v.toFixed(v >= 100 ? 0 : v >= 10 ? 1 : 2) + " " + units[i];
  }
  function fmtRate(bps) { return fmtBytes(bps) + "/s"; }
  function fmtDur(sec) {
    sec = Math.max(0, Math.floor(sec || 0));
    const h = String(Math.floor(sec / 3600)).padStart(2, "0");
    const m = String(Math.floor((sec % 3600) / 60)).padStart(2, "0");
    const s = String(sec % 60).padStart(2, "0");
    return h + ":" + m + ":" + s;
  }
  function fmtNum(v, suffix) {
    if (v === null || v === undefined) return "—";
    const n = Number(v);
    if (!isFinite(n) || n <= 0) return "—";
    return (n >= 100 ? n.toFixed(0) : n.toFixed(1)) + (suffix || "");
  }
  function protoLabel(p) {
    if (!p) return "—";
    return t(PROTO_KEYS[p] || p);
  }
  function esc(s) {
    return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  /* ---------- i18n & skins ---------- */
  function resolvedSkin() {
    if (skin !== "system") return skin;
    return skinMatcher && skinMatcher.matches ? "dark" : "light";
  }

  function applySkin() {
    document.documentElement.setAttribute("data-theme", resolvedSkin());
    document.documentElement.setAttribute("data-skin", skin);
    const sel = $("skinSelect");
    if (sel) sel.value = skin;
  }

  function populateSelects() {
    const ls = $("langSelect");
    ls.innerHTML = "";
    for (const l of LANGS) {
      const o = document.createElement("option");
      o.value = l.code;
      o.textContent = l.label;
      ls.appendChild(o);
    }
    ls.value = lang;

    const ss = $("skinSelect");
    ss.innerHTML = "";
    for (const s of SKINS) {
      const o = document.createElement("option");
      o.value = s.id;
      o.textContent = t(s.key);
      ss.appendChild(o);
    }
    ss.value = skin;
    applySkin();
  }

  function applyI18n() {
    document.documentElement.lang = lang;
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      const key = el.getAttribute("data-i18n");
      el.textContent = t(key);
    });
    populateSelects();
    buildProtoRow();
    buildServerTabs();
    renderProtocolOptions();
    $("pageTitle").textContent = t("nav." + page);
    if (endpoints) renderEndpoints();
    if (updateInfo) renderUpdateNote();
    render();
  }

  /* ---------- Navigation ---------- */
  function showPage(name) {
    page = name;
    document.querySelectorAll(".nav-item").forEach((b) => b.classList.toggle("active", b.dataset.page === name));
    document.querySelectorAll(".page").forEach((p) => p.classList.toggle("active", p.id === "page-" + name));
    $("pageTitle").textContent = t("nav." + name);
    if (name === "servers") loadEndpoints(serverProto);
    if (name === "settings") syncSettingsForm(true);
  }

  /* ---------- Dynamic builders ---------- */
  function buildProtoRow() {
    const row = $("protoRow");
    row.innerHTML = "";
    const current = status ? status.protocol : "auto";
    for (const p of PROTO_LIST) {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "proto-pill" + (p === current ? " active" : "");
      b.textContent = protoLabel(p);
      b.disabled = busy;
      b.addEventListener("click", () => setProtocol(p));
      row.appendChild(b);
    }
  }

  function renderProtocolOptions() {
    const sel = $("setProtocol");
    const cur = sel.value || (status && status.protocol) || "auto";
    sel.innerHTML = "";
    for (const p of PROTO_LIST) {
      const o = document.createElement("option");
      o.value = p;
      o.textContent = protoLabel(p);
      sel.appendChild(o);
    }
    sel.value = cur;
  }

  function buildServerTabs() {
    const tabs = $("serverTabs");
    tabs.innerHTML = "";
    for (const p of PROTO_LIST) {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "tab" + (p === serverProto ? " active" : "");
      b.textContent = protoLabel(p);
      b.addEventListener("click", () => { serverProto = p; buildServerTabs(); loadEndpoints(p); });
      tabs.appendChild(b);
    }
  }

  /* ---------- Settings ---------- */
  function syncSettingsForm(force) {
    if (!status) return;
    const st = status.settings;
    const selP = $("setProtocol");
    if (force || !settingsDirty) {
      if (selP.options.length === 0) renderProtocolOptions();
      selP.value = st.protocol;
      $("setMode").value = st.mode;
      $("setDns").value = st.dns;
      $("setMtu").value = st.mtu;
      $("setPort").value = st.mixed_port;
      $("setSample").value = st.sample_per_subnet;
      $("setIpv6").checked = !!st.ipv6;
      $("setAuto").checked = !!st.auto_connect;
    }
  }

  function setBusy(value) {
    busy = !!value;
    const controls = ["orbBtn", "rotateBtn", "saveSettings", "scanBtn", "serverScanBtn", "registerBtn", "setProtocol", "setMode", "setDns", "setMtu", "setPort", "setSample", "setIpv6", "setAuto"];
    for (const id of controls) {
      const el = $(id);
      if (el) el.disabled = busy;
    }
    document.querySelectorAll(".proto-pill, .tab").forEach((b) => { b.disabled = busy; });
  }

  async function saveSettings() {
    if (!status || busy) return;
    const next = Object.assign({}, status.settings, {
      protocol: $("setProtocol").value,
      mode: $("setMode").value,
      dns: $("setDns").value,
      mtu: Number($("setMtu").value) || 1280,
      mixed_port: Number($("setPort").value) || 7897,
      sample_per_subnet: Number($("setSample").value) || 3,
      ipv6: $("setIpv6").checked,
      auto_connect: $("setAuto").checked
    });
    try {
      const res = await api("/api/settings", { method: "PUT", body: next });
      settingsDirty = false;
      if (res && res.restart_required) {
        $("savedNote").textContent = t("settings.restartRequired", { fields: (res.pending_fields || []).join(", ") });
      } else {
        $("savedNote").textContent = t("settings.saved");
      }
      setTimeout(() => { $("savedNote").textContent = ""; }, 5000);
      await refresh();
    } catch (e) { $("savedNote").textContent = e.message; }
  }

  async function waitForState(predicate, timeoutMs) {
    const deadline = Date.now() + (timeoutMs || 12000);
    let lastError = null;
    while (Date.now() < deadline) {
      try {
        const s = await api("/api/status");
        status = s;
        online = true;
        render();
        if (predicate(s)) return s;
      } catch (e) {
        lastError = e;
      }
      await new Promise((r) => setTimeout(r, 200));
    }
    throw lastError || new Error(t("error.stateTimeout"));
  }

  async function setProtocol(p) {
    if (!status || busy) return;
    setBusy(true);
    try {
      const next = Object.assign({}, status.settings, { protocol: p });
      await api("/api/settings", { method: "PUT", body: next });
      if (status.state === "connected") {
        await api("/api/disconnect", { method: "POST", body: {} });
        await waitForState((s) => s.state === "disconnected", 12000);
        await api("/api/connect", { method: "POST", body: { protocol: p } });
      }
      await refresh();
    } catch (e) { flashMsg(e.message); }
    finally { setBusy(false); await refresh(); }
  }

  function flashMsg(msg) {
    $("stateMsg").textContent = msg;
  }

  /* ---------- Actions ---------- */
  async function toggleConnection() {
    if (!status || busy) return;
    try {
      if (status.state === "connected") {
        await api("/api/disconnect", { method: "POST", body: {} });
      } else if (status.state !== "connecting") {
        await api("/api/connect", { method: "POST", body: { protocol: status.settings.protocol } });
      }
      await refresh();
    } catch (e) { flashMsg(e.message); }
  }

  async function reconnect() {
    if (!status || busy) return;
    setBusy(true);
    try {
      if (status.state === "connected") {
        await api("/api/disconnect", { method: "POST", body: {} });
        await waitForState((s) => s.state === "disconnected", 12000);
      }
      await api("/api/connect", { method: "POST", body: { protocol: status.settings.protocol } });
      await refresh();
    } catch (e) { flashMsg(e.message); }
    finally { setBusy(false); await refresh(); }
  }

  async function startScan(proto) {
    if (busy) return;
    try {
      await api("/api/scan", { method: "POST", body: { protocol: proto, force: true } });
      await refresh();
    } catch (e) { flashMsg(e.message); }
  }

  async function refreshLogs() {
    if (!logOpen) return;
    try {
      const res = await api("/api/logs?since=" + encodeURIComponent(logCursor) + "&n=200");
      const incoming = (res && res.logs) || [];
      if (logCursor === 0) logLines = incoming;
      else if (incoming.length) logLines = logLines.concat(incoming).slice(-500);
      logCursor = (res && res.cursor) || logCursor;
      renderLogs();
    } catch (_) {}
  }

  function renderLogs() {
    const sig = logLines.length + "|" + (logLines.length ? logLines[logLines.length - 1].id + ":" + logLines[logLines.length - 1].msg : "");
    if (sig === lastLogSig) return;
    lastLogSig = sig;
    const box = $("logBox");
    const stick = box.scrollTop + box.clientHeight >= box.scrollHeight - 24;
    box.textContent = logLines.map((l) => "[" + l.time + "] " + l.level.padEnd(5) + " " + l.msg).join("\n");
    if (stick) box.scrollTop = box.scrollHeight;
  }

  async function loadEndpoints(proto) {
    try {
      endpoints = await api("/api/endpoints?protocol=" + encodeURIComponent(proto));
      renderEndpoints();
    } catch (e) { endpoints = null; renderEndpoints(); }
  }

  function renderEndpoints() {
    const res = endpoints;
    const body = $("endpointBody");
    body.innerHTML = "";
    if (!res || res.empty || (!res.picks?.length && !res.working?.length && !res.torn?.length)) {
      $("serversEmpty").classList.remove("hidden");
      $("serversSummary").textContent = "—";
      return;
    }
    $("serversEmpty").classList.add("hidden");
    const torn = res.torn || [];
    const working = (res.picks && res.picks.length ? res.picks : res.working) || [];
    const best = res.best || "";
    const scanned = res.scanned_at ? new Date(res.scanned_at).toLocaleString() : "";
    $("serversSummary").textContent = t("servers.summary", {
      working: res.working_count ?? working.length,
      torn: torn.length,
      best: best || t("servers.noBest")
    }) + (scanned ? " · " + t("servers.scanned", { time: scanned }) : "");

    const seen = new Set();
    const rows = [];
    for (const ep of working) { if (!seen.has(ep.endpoint)) { seen.add(ep.endpoint); rows.push({ ep, best: ep.endpoint === best, torn: false }); } }
    for (const ep of torn) { if (!seen.has(ep.endpoint)) { seen.add(ep.endpoint); rows.push({ ep, best: false, torn: true }); } }

    for (const r of rows.slice(0, 400)) {
      const ep = r.ep;
      const tr = document.createElement("tr");
      const loc = [ep.node_city, ep.node_country].filter(Boolean).join(", ") || ep.seen_as || "—";
      const ping = ep.tun_ping_ms != null ? fmtNum(ep.tun_ping_ms, " ms") : fmtNum(ep.ping_ms, " ms");
      const stateBadge = r.torn
        ? `<span class="badge bad">${esc(t("table.torn"))}</span>`
        : r.best ? `<span class="badge good">★ ${esc(t("table.best"))}</span>`
        : `<span class="badge">${esc(t("table.working"))}</span>`;
      tr.innerHTML = `<td>${esc(ep.endpoint)}</td><td>${esc(ep.node || "—")}</td><td>${esc(loc)}</td>` +
        `<td>${esc(fmtNum(ep.ping_ms, " ms"))}</td><td>${esc(ping)}</td><td>${esc(ep.loss_pct != null ? Number(ep.loss_pct).toFixed(0) + "%" : "—")}</td><td>${stateBadge}</td>`;
      body.appendChild(tr);
    }
  }

  /* ---------- Rendering ---------- */
  function render() {
    if (!status) {
      if (authError) {
        $("stateTitle").textContent = t("state.error");
        $("stateMsg").textContent = t("error.session");
      }
      return;
    }
    const s = status;
    $("sideVersion").textContent = s.version;
    $("aboutVersion").textContent = s.version;

    $("engineDot").className = "dot " + (online ? "ok" : "err");
    $("engineText").textContent = t(online ? "engine.online" : "engine.offline");

    const states = { disconnected: ["state.disconnected", ""], connecting: ["state.connecting", "busy"], connected: ["state.connected", "ok"], error: ["state.error", "err"] };
    const [titleKey, dotCls] = states[s.state] || states.disconnected;
    $("stateTitle").textContent = t(titleKey);
    $("stateDot").className = "dot " + dotCls;
    $("stateMsg").textContent = s.message || "";

    const wrap = document.querySelector(".orb-wrap");
    wrap.classList.toggle("connected", s.state === "connected");
    wrap.classList.toggle("busy", s.state === "connecting" || (s.scan && s.scan.running));
    const orb = $("orbBtn");
    const orbLabel = s.state === "connected" ? t("a11y.disconnect") : (s.state === "connecting" ? t("a11y.connecting") : t("a11y.connect"));
    orb.setAttribute("aria-label", orbLabel);
    orb.setAttribute("aria-busy", s.state === "connecting" ? "true" : "false");
    orb.setAttribute("aria-pressed", s.state === "connected" ? "true" : "false");
    orb.title = orbLabel;
    orb.disabled = busy || s.state === "connecting" && (s.scan && s.scan.running);

    const effectiveMode = s.state === "connected" && s.active_mode ? s.active_mode : s.mode;
    $("sessionTime").textContent = fmtDur(s.session_seconds);
    $("activeProto").textContent = protoLabel(s.active_protocol);
    $("modeBadge").textContent = effectiveMode === "tun" ? t("mode.shortTun") : t("mode.shortProxy");

    $("statExit").textContent = s.exit && s.exit.ip ? s.exit.ip : "—";
    $("statExitSub").textContent = s.exit && s.exit.ip ? [s.exit.country, s.exit.colo].filter(Boolean).join(" · ") : "—";
    $("statNode").textContent = s.node || "—";
    $("statEndpoint").textContent = s.endpoint || "—";
    $("statLatency").textContent = s.latency_ms > 0 ? Math.round(s.latency_ms) + " ms" : "—";
    $("statLoss").textContent = (s.state === "connected" ? t("table.loss") + " " + Number(s.loss_pct || 0).toFixed(0) + "%" : "—");
    $("statDown").textContent = "↓ " + fmtRate(s.down_bps);
    $("statUp").textContent = "↑ " + fmtRate(s.up_bps);
    $("trafficTotals").textContent = "↓ " + fmtBytes(s.down_bytes) + " · ↑ " + fmtBytes(s.up_bytes);

    sparkData.push(s.down_bps || 0);
    if (sparkData.length > 60) sparkData.shift();
    drawSpark();

    document.querySelectorAll(".proto-pill").forEach((b, i) => {
      b.classList.toggle("active", PROTO_LIST[i] === s.protocol);
      b.disabled = busy || s.state === "connecting";
    });

    const scan = s.scan || {};
    if (scan.running) {
      $("scanBar").classList.remove("hidden");
      const pct = scan.total > 0 ? Math.min(100, Math.round((scan.done / scan.total) * 100)) : 12;
      $("scanFill").style.width = pct + "%";
      $("scanText").textContent = t("scan.running", { proto: protoLabel(scan.proto), phase: scan.phase || "", done: scan.done || 0, total: scan.total || 0 });
    } else {
      if (lastScanRunning && page === "servers") loadEndpoints(serverProto);
      $("scanBar").classList.add("hidden");
    }
    lastScanRunning = !!scan.running;

    syncSettingsForm(false);

    $("coreWarpscout").textContent = s.cores && s.cores.warpscout ? t("settings.ready") : t("settings.missing");
    $("coreWarpscout").style.color = s.cores && s.cores.warpscout ? "var(--success)" : "var(--danger)";
    $("coreMihomo").textContent = s.cores && s.cores.mihomo ? (s.cores.mihomo_version || t("settings.ready")) : t("settings.missing");
    $("coreMihomo").style.color = s.cores && s.cores.mihomo ? "var(--success)" : "var(--danger)";
    $("coreAccount").textContent = s.account_ready ? (s.masque_ready ? t("settings.registered") : t("settings.registered") + " · MASQUE —") : t("settings.notRegistered");
    $("coreElevated").textContent = s.elevated ? t("settings.adminYes") : t("settings.adminNo");

    const locked = busy || s.state === "connecting" || s.registering;
    ["setProtocol", "setMode", "setDns", "setMtu", "setPort", "setSample", "setIpv6", "setAuto", "saveSettings", "registerBtn"].forEach((id) => {
      const el = $(id);
      if (el) el.disabled = locked;
    });
    $("registerBtn").textContent = s.registering ? t("register.running") : t("settings.register");
    $("scanBtn").disabled = locked || scan.running;
    $("serverScanBtn").disabled = locked || scan.running;
    $("rotateBtn").disabled = locked;
    const pending = s.pending_restart && s.pending_fields && s.pending_fields.length;
    $("pendingNote").textContent = pending ? t("settings.restartRequired", { fields: s.pending_fields.join(", ") }) : "";

    if (s.releases_url) $("releasesLink").href = s.releases_url;
    if (s.contact_mail) $("mailLink").href = "mailto:" + s.contact_mail;
  }

  function drawSpark() {
    const svg = $("spark");
    const W = 600, H = 80;
    if (!sparkData.length) { svg.innerHTML = ""; return; }
    const max = Math.max(1024, ...sparkData);
    const n = sparkData.length;
    const step = n > 1 ? W / (n - 1) : W;
    const pts = sparkData.map((v, i) => [i * step, H - 6 - (v / max) * (H - 12)]);
    const line = pts.map((p) => p[0].toFixed(1) + "," + p[1].toFixed(1)).join(" ");
    const poly = "0," + H + " " + line + " " + (pts[pts.length - 1][0]).toFixed(1) + "," + H;
    svg.innerHTML = `<polygon points="${poly}"></polygon><polyline points="${line}"></polyline>`;
  }

  /* ---------- Polling ---------- */
  async function refresh() {
    try {
      const s = await api("/api/status");
      status = s;
      online = true;
      authError = false;
      render();
    } catch (e) {
      online = false;
      $("engineDot").className = "dot err";
      $("engineText").textContent = authError ? t("error.session") : t("engine.offline");
      if (authError) render();
    }
  }

  function schedulePoll() {
    if (pollTimer) clearTimeout(pollTimer);
    const delay = document.visibilityState === "visible" ? 1500 : 8000;
    pollTimer = setTimeout(async () => {
      await refresh();
      if (document.visibilityState === "visible" && logOpen) await refreshLogs();
      schedulePoll();
    }, delay);
  }

  /* ---------- Update check ---------- */
  function parseVersion(v) {
    const raw = String(v || "0").replace(/^v/, "");
    const [core, pre] = raw.split("-", 2);
    const nums = core.split(".").map((x) => parseInt(x, 10) || 0);
    return { nums, pre: pre || "" };
  }
  function compareVersions(a, b) {
    const va = parseVersion(a), vb = parseVersion(b);
    for (let i = 0; i < Math.max(va.nums.length, vb.nums.length); i++) {
      const d = (va.nums[i] || 0) - (vb.nums[i] || 0);
      if (d !== 0) return d > 0 ? 1 : -1;
    }
    if (!va.pre && vb.pre) return 1;
    if (va.pre && !vb.pre) return -1;
    return va.pre === vb.pre ? 0 : (va.pre > vb.pre ? 1 : -1);
  }

  function renderUpdateNote() {
    if (!updateInfo) return;
    if (updateInfo.error) $("updateNote").textContent = t("update.failed");
    else if (updateInfo.latest && compareVersions(updateInfo.latest, updateInfo.current) > 0) {
      $("updateNote").textContent = t("update.available", { v: updateInfo.latest });
    } else {
      $("updateNote").textContent = t("update.latest", { v: updateInfo.current });
    }
  }

  async function checkUpdate() {
    $("updateNote").textContent = t("update.checking");
    try {
      updateInfo = await api("/api/update");
    } catch (_) {
      updateInfo = { current: status ? status.version : "", error: true };
    }
    renderUpdateNote();
  }

  /* ---------- Event wiring ---------- */
  function wire() {
    document.querySelectorAll(".nav-item").forEach((b) => b.addEventListener("click", () => showPage(b.dataset.page)));
    $("skinSelect").addEventListener("change", (e) => {
      skin = e.target.value;
      localStorage.setItem("lumen.skin", skin);
      applySkin();
    });
    $("langSelect").addEventListener("change", (e) => {
      lang = e.target.value;
      localStorage.setItem("lumen.lang", lang);
      applyI18n();
    });

    $("orbBtn").addEventListener("click", toggleConnection);
    $("rotateBtn").addEventListener("click", reconnect);
    $("scanBtn").addEventListener("click", () => startScan(status ? status.settings.protocol : "auto"));
    $("serverScanBtn").addEventListener("click", () => startScan(serverProto));

    ["setProtocol", "setMode", "setDns", "setMtu", "setPort", "setSample", "setIpv6", "setAuto"].forEach((id) => {
      $(id).addEventListener("change", () => { settingsDirty = true; });
      $(id).addEventListener("input", () => { settingsDirty = true; });
    });
    $("saveSettings").addEventListener("click", saveSettings);
    $("registerBtn").addEventListener("click", async () => {
      try {
        await api("/api/register", { method: "POST", body: {} });
        $("savedNote").textContent = t("register.running");
        await refresh();
      } catch (e) { $("savedNote").textContent = e.message; }
    });
    $("updateBtn").addEventListener("click", checkUpdate);
    $("quitBtn").addEventListener("click", async () => {
      if (!confirm(t("quit.confirm"))) return;
      try { await api("/api/quit", { method: "POST", body: {} }); } catch (_) {}
      setTimeout(() => { window.close(); }, 600);
    });
    const logCard = document.querySelector("details.log-card");
    if (logCard) {
      logCard.addEventListener("toggle", () => {
        logOpen = logCard.open;
        if (logOpen) refreshLogs();
      });
    }
    if (skinMatcher && skinMatcher.addEventListener) {
      skinMatcher.addEventListener("change", () => { if (skin === "system") applySkin(); });
    }
    document.addEventListener("visibilitychange", schedulePoll);
  }

  async function init() {
    applySkin();
    applyI18n();
    wire();
    try {
      await bootstrapSession();
    } catch (_) {
      authError = true;
    }
    await refresh();
    schedulePoll();
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init);
  else init();
})();
