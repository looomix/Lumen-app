/* Lumen Desktop UI controller. Talks only to the localhost engine API. */
(() => {
  "use strict";
  const $ = (id) => document.getElementById(id);
  const params = new URLSearchParams(location.search);
  let TOKEN = params.get("token") || sessionStorage.getItem("lumen.token") || "";
  if (TOKEN) sessionStorage.setItem("lumen.token", TOKEN);
  if (params.has("token")) history.replaceState(null, "", location.pathname);

  const LANGS = window.LUMEN_LANGS || [{ code: "en", label: "English" }];
  const I18N = window.LUMEN_I18N || { en: {} };
  const SKINS = [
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
  let updateInfo = null;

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
    const o = Object.assign({ method: "GET", headers: {} }, opts || {});
    o.headers["X-Lumen-Token"] = TOKEN;
    if (o.body && typeof o.body !== "string") {
      o.body = JSON.stringify(o.body);
      o.headers["Content-Type"] = "application/json";
    }
    const resp = await fetch(path, o);
    const text = await resp.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch (_) { data = null; }
    if (!resp.ok) {
      const msg = (data && data.error) || ("HTTP " + resp.status);
      throw new Error(msg);
    }
    return data;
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

  /* ---------- i18n & skins ---------- */
  function applySkin() {
    document.documentElement.setAttribute("data-theme", skin);
    $("skinSelect").value = skin;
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
  }

  function applyI18n() {
    document.documentElement.lang = lang;
    document.querySelectorAll("[data-i18n]").forEach((el) => {
      const key = el.getAttribute("data-i18n");
      if (el.tagName === "OPTION") el.textContent = t(key);
      else el.textContent = t(key);
    });
    populateSelects();
    buildProtoRow();
    buildServerTabs();
    renderProtocolOptions();
    $("pageTitle").textContent = t("nav." + page);
    if (endpoints) renderEndpoints();
    if (updateInfo) renderUpdateNote();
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
      b.className = "proto-pill" + (p === current ? " active" : "");
      b.textContent = protoLabel(p);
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

  async function saveSettings() {
    if (!status) return;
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
      await api("/api/settings", { method: "PUT", body: next });
      settingsDirty = false;
      $("savedNote").textContent = t("settings.saved");
      setTimeout(() => { $("savedNote").textContent = ""; }, 2200);
      await refresh();
    } catch (e) { $("savedNote").textContent = e.message; }
  }

  async function setProtocol(p) {
    if (!status) return;
    const next = Object.assign({}, status.settings, { protocol: p });
    try {
      await api("/api/settings", { method: "PUT", body: next });
      if (status.state === "connected") {
        await api("/api/disconnect", { method: "POST", body: {} });
        await new Promise((r) => setTimeout(r, 1200));
        await api("/api/connect", { method: "POST", body: { protocol: p } });
      }
      await refresh();
    } catch (e) { flashMsg(e.message); }
  }

  function flashMsg(msg) {
    $("stateMsg").textContent = msg;
  }

  /* ---------- Actions ---------- */
  async function toggleConnection() {
    if (!status) return;
    try {
      if (status.state === "connected") await api("/api/disconnect", { method: "POST", body: {} });
      else if (status.state !== "connecting") await api("/api/connect", { method: "POST", body: { protocol: status.settings.protocol } });
      setTimeout(refresh, 200);
    } catch (e) { flashMsg(e.message); }
  }

  async function reconnect() {
    if (!status) return;
    try {
      if (status.state === "connected") {
        await api("/api/disconnect", { method: "POST", body: {} });
        await new Promise((r) => setTimeout(r, 1200));
      }
      await api("/api/connect", { method: "POST", body: { protocol: status.settings.protocol } });
      setTimeout(refresh, 200);
    } catch (e) { flashMsg(e.message); }
  }

  async function startScan(proto) {
    try {
      await api("/api/scan", { method: "POST", body: { protocol: proto, force: true } });
      setTimeout(refresh, 300);
    } catch (e) { flashMsg(e.message); }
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

  function esc(s) {
    return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  }

  /* ---------- Rendering ---------- */
  function render() {
    if (!status) return;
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
    $("orbBtn").title = s.state === "connected" ? t("state.connected") : t("state.disconnected");

    $("sessionTime").textContent = fmtDur(s.session_seconds);
    $("activeProto").textContent = protoLabel(s.active_protocol);
    $("modeBadge").textContent = s.mode === "tun" ? t("mode.shortTun") : t("mode.shortProxy");

    $("statExit").textContent = s.exit && s.exit.ip ? s.exit.ip : "—";
    $("statExitSub").textContent = s.exit && s.exit.ip ? [s.exit.country, s.exit.colo].filter(Boolean).join(" · ") : "—";
    $("statNode").textContent = s.node || "—";
    $("statEndpoint").textContent = s.endpoint || "—";
    $("statLatency").textContent = s.latency_ms > 0 ? Math.round(s.latency_ms) + " ms" : "—";
    $("statLoss").textContent = (s.state === "connected" ? t("table.loss") + " " + Number(s.loss_pct || 0).toFixed(0) + "%" : "—");
    $("statDown").textContent = "↓ " + fmtRate(s.down_bps);
    $("statUp").textContent = "↑ " + fmtRate(s.up_bps);
    $("trafficTotals").textContent = "↓ " + fmtBytes(s.down_bytes) + " · ↑ " + fmtBytes(s.up_bytes);

    // sparkline samples
    sparkData.push(s.down_bps || 0);
    if (sparkData.length > 60) sparkData.shift();
    drawSpark();

    // protocol pills
    document.querySelectorAll(".proto-pill").forEach((b, i) => {
      b.classList.toggle("active", PROTO_LIST[i] === s.protocol);
    });

    // scan progress
    const scan = s.scan || {};
    if (scan.running) {
      $("scanBar").classList.remove("hidden");
      const pct = scan.total > 0 ? Math.min(100, Math.round((scan.done / scan.total) * 100)) : 12;
      $("scanFill").style.width = pct + "%";
      $("scanText").textContent = t("scan.running", { proto: protoLabel(scan.proto), phase: scan.phase || "", done: scan.done || 0, total: scan.total || 0 });
    } else {
      if (lastScanRunning) {
        $("scanBar").classList.add("hidden");
        if (page === "servers") loadEndpoints(serverProto);
      }
      $("scanBar").classList.add("hidden");
    }
    lastScanRunning = !!scan.running;

    // logs
    const logs = s.logs || [];
    const sig = logs.length + "|" + (logs.length ? logs[logs.length - 1].time + logs[logs.length - 1].msg : "");
    if (sig !== lastLogSig) {
      lastLogSig = sig;
      const box = $("logBox");
      const stick = box.scrollTop + box.clientHeight >= box.scrollHeight - 24;
      box.textContent = logs.map((l) => "[" + l.time + "] " + l.level.padEnd(5) + " " + l.msg).join("\n");
      if (stick) box.scrollTop = box.scrollHeight;
    }

    // settings form (if user is not editing)
    syncSettingsForm(false);

    // cores
    $("coreWarpscout").textContent = s.cores && s.cores.warpscout ? t("settings.ready") : t("settings.missing");
    $("coreWarpscout").style.color = s.cores && s.cores.warpscout ? "var(--success)" : "var(--danger)";
    $("coreMihomo").textContent = s.cores && s.cores.mihomo ? (s.cores.mihomo_version || t("settings.ready")) : t("settings.missing");
    $("coreMihomo").style.color = s.cores && s.cores.mihomo ? "var(--success)" : "var(--danger)";
    $("coreAccount").textContent = s.account_ready ? (s.masque_ready ? t("settings.registered") : t("settings.registered") + " · MASQUE —") : t("settings.notRegistered");
    $("coreElevated").textContent = s.elevated ? t("settings.adminYes") : t("settings.adminNo");

    // about links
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
      if (!online) online = true;
      render();
    } catch (e) {
      online = false;
      $("engineDot").className = "dot err";
      $("engineText").textContent = t("engine.offline");
    }
  }

  /* ---------- Update check ---------- */
  function renderUpdateNote() {
    if (!updateInfo) return;
    const vi = (v) => String(v || "0").replace(/^v/, "").split(".").map((x) => parseInt(x, 10) || 0);
    const a = vi(updateInfo.latest), b = vi(updateInfo.current);
    let newer = false;
    for (let i = 0; i < Math.max(a.length, b.length); i++) {
      if ((a[i] || 0) > (b[i] || 0)) { newer = true; break; }
      if ((a[i] || 0) < (b[i] || 0)) break;
    }
    if (updateInfo.error) $("updateNote").textContent = t("update.failed");
    else if (updateInfo.latest && newer) $("updateNote").textContent = t("update.available", { v: updateInfo.latest });
    else $("updateNote").textContent = t("update.latest", { v: updateInfo.current });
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
    $("skinSelect").addEventListener("change", (e) => { skin = e.target.value; localStorage.setItem("lumen.skin", skin); applySkin(); });
    $("langSelect").addEventListener("change", (e) => { lang = e.target.value; localStorage.setItem("lumen.lang", lang); applyI18n(); render(); });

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
        $("savedNote").textContent = "…";
        setTimeout(() => { $("savedNote").textContent = ""; }, 2500);
      } catch (e) { $("savedNote").textContent = e.message; }
    });
    $("updateBtn").addEventListener("click", checkUpdate);
    $("quitBtn").addEventListener("click", async () => {
      if (!confirm(t("quit.confirm"))) return;
      try { await api("/api/quit", { method: "POST", body: {} }); } catch (_) {}
      setTimeout(() => { window.close(); }, 600);
    });
  }

  async function init() {
    applySkin();
    applyI18n();
    wire();
    await refresh();
    setInterval(refresh, 1000);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", init);
  else init();
})();