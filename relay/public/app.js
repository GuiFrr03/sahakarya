// Sahakarya dashboard. Plain JS, no build step.
// The password is kept in sessionStorage (or localStorage if "Remember" is ticked)
// and sent as a Bearer header — never in the URL.
const $ = (s) => document.querySelector(s);
const KEY = "sahakarya-admin";
let token = sessionStorage.getItem(KEY) || localStorage.getItem(KEY) || "";
let timer = null;
let lastInteraction = Date.now();
const revealed = new Set();
const shotUrls = new Map(); // device id -> {at, url}

// ---------- helpers ----------
function el(tag, attrs = {}, ...kids) {
  const n = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (k === "class") n.className = v;
    else if (k.startsWith("on")) n.addEventListener(k.slice(2), v);
    else if (v !== undefined && v !== null && v !== false) n.setAttribute(k, v);
  }
  for (const k of kids.flat()) if (k !== null && k !== undefined) n.append(k.nodeType ? k : String(k));
  return n;
}

async function api(path, opts = {}) {
  const res = await fetch(`/api/admin/${path}`, {
    ...opts,
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", ...(opts.headers || {}) },
  });
  if (res.status === 401) { signOut(); throw new Error("Signed out"); }
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || `Error ${res.status}`);
  return data;
}

function ago(ms) {
  const s = Math.max(0, Math.round((Date.now() - ms) / 1000));
  if (s < 60) return `${s}s ago`;
  if (s < 3600) return `${Math.round(s / 60)} min ago`;
  if (s < 86400) return `${Math.round(s / 3600)} h ago`;
  return new Date(ms).toLocaleDateString();
}
const time = (ms) => new Date(ms).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" });
const appName = (pkg) => (pkg ? pkg.split(".").pop() : "—");

const ICONS = {
  phone: '<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/></svg>',
  tablet: '<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="4" width="18" height="16" rx="3"/><path d="M11 17h2"/></svg>',
};

// ---------- auth ----------
function showLogin() { document.body.classList.add("signed-out"); $("#login").hidden = false; $("#app").hidden = true; $("#logout").hidden = true; $("#pw").focus(); }
function showApp() { document.body.classList.remove("signed-out"); $("#login").hidden = true; $("#app").hidden = false; $("#logout").hidden = false; }
function signOut() {
  token = ""; sessionStorage.removeItem(KEY); localStorage.removeItem(KEY);
  clearTimeout(timer); showLogin();
}

$("#login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  token = $("#pw").value.trim();
  $("#login-error").hidden = true;
  $("#login-btn").disabled = true; $("#login-btn").textContent = "Signing in…";
  try {
    const res = await fetch("/api/admin/session", { headers: { Authorization: `Bearer ${token}` } });
    if (res.status === 503) throw new Error((await res.json().catch(() => ({}))).error || "Relay secrets are not set");
    if (!res.ok) throw new Error("Wrong password");
    ($("#remember").checked ? localStorage : sessionStorage).setItem(KEY, token);
    $("#pw").value = "";
    showApp(); refresh();
  } catch (err) {
    $("#login-error").textContent = err.message; $("#login-error").hidden = false;
  } finally {
    $("#login-btn").disabled = false; $("#login-btn").textContent = "Sign in";
  }
});
$("#logout").addEventListener("click", signOut);
$("#pw-toggle").addEventListener("click", () => {
  const show = $("#pw").type === "password";
  $("#pw").type = show ? "text" : "password";
  $("#pw-toggle").textContent = show ? "Hide" : "Show";
  $("#pw-toggle").setAttribute("aria-label", show ? "Hide password" : "Show password");
});

// ---------- devices ----------
function statusClass(d) {
  if (d.online) return ["on", "Online"];
  if (d.status && Date.now() - d.status.lastSeen < 120_000) return ["idle", "Just left"];
  return ["off", "Offline"];
}

async function loadShot(d, box) {
  const cached = shotUrls.get(d.id);
  try {
    const shot = await api(`shot/${d.id}`);
    if (!cached || cached.at !== shot.at) {
      const bin = atob(shot.image), bytes = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
      const blob = new Blob([bytes], { type: "image/jpeg" });
      if (cached) URL.revokeObjectURL(cached.url);
      shotUrls.set(d.id, { at: shot.at, url: URL.createObjectURL(blob) });
    }
  } catch { /* no screenshot yet */ }
  const s = shotUrls.get(d.id);
  box.replaceChildren();
  if (!s) { box.append(el("span", { class: "empty" }, "No screenshot yet")); return; }
  box.append(el("img", { src: s.url, alt: `Last screenshot of ${d.name}` }),
    el("span", { class: "veil" }, revealed.has(d.id) ? `Taken ${ago(s.at)}` : "Tap to reveal"));
  box.classList.toggle("revealed", revealed.has(d.id));
  box.onclick = () => {
    if (!revealed.has(d.id)) { revealed.add(d.id); box.classList.add("revealed"); box.querySelector(".veil").textContent = `Taken ${ago(s.at)}`; }
    else { $("#viewer-img").src = s.url; $("#viewer").showModal(); }
  };
}

function deviceCard(d) {
  const [cls, label] = statusClass(d);
  const st = d.status || {};
  const icon = el("div", { class: "device-icon" });
  icon.innerHTML = /tab/i.test(d.id + d.name + (st.model || "")) ? ICONS.tablet : ICONS.phone;
  const shot = el("div", { class: "shot" });
  loadShot(d, shot);
  return el("article", { class: "card device" },
    el("div", { class: "device-top" }, icon,
      el("div", {}, el("div", { class: "device-title" }, d.name),
        el("div", { class: "device-sub" }, [st.model, st.android && `Android ${st.android}`].filter(Boolean).join(" · ") || `ID: ${d.id}`)),
      el("span", { class: `pill ${cls}` }, el("span", { class: "dot" }), label)),
    el("div", { class: "stats" },
      el("div", { class: "stat" }, el("b", {}, st.battery != null ? `${st.battery}%${st.charging ? " ⚡" : ""}` : "—"), el("span", {}, "Battery")),
      el("div", { class: "stat" }, el("b", { title: st.app || "" }, appName(st.app)), el("span", {}, "Open app")),
      el("div", { class: "stat" }, el("b", {}, st.lastSeen ? ago(st.lastSeen) : "never"), el("span", {}, "Last seen"))),
    shot,
    el("div", { class: "device-actions" },
      el("span", { class: "tag" }, d.id),
      el("button", { class: "btn ghost small", onclick: () => openDialog(d) }, "Show key / rename"),
      el("button", { class: "btn danger small", onclick: () => removeDevice(d) }, "Remove")));
}

async function removeDevice(d) {
  if (!confirm(`Remove "${d.name}"? Its key will stop working right away.`)) return;
  await api(`devices/${d.id}`, { method: "DELETE" });
  refresh();
}

// ---------- activity log ----------
// Plain-words version of each tool call, e.g. "Opened YouTube".
function friendly(e) {
  let a = {};
  try { a = e.args ? JSON.parse(e.args) : {}; } catch { /* do_steps and typed text are pre-summarised */ }
  switch (e.action) {
    case "tap": return ["tap", "Tapped the screen"];
    case "long_press": return ["tap", "Pressed and held"];
    case "tap_text": return ["tap", `Tapped “${a.text ?? ""}”`];
    case "swipe": return ["swipe", "Scrolled"];
    case "type_text": return ["type", "Typed some text"];
    case "press_key": return ["key", `Pressed ${(a.key ?? "a key").replace(/_/g, " ")}`];
    case "open_app": return ["app", `Opened ${a.name ?? "an app"}`];
    case "list_apps": return ["app", "Checked the apps"];
    case "screenshot": return ["look", "Looked at the screen"];
    case "read_screen": return ["look", "Read the screen"];
    case "do_steps": {
      const m = /^(\d+) steps: (.*)$/.exec(e.args || "");
      const nice = { tap: "tap", long_press: "hold", swipe: "scroll", tap_text: "tap", type_text: "type",
        press_key: "key", open_app: "open app" };
      return ["steps", m ? `Did ${m[1]} steps (${m[2].split(" → ").map((x) => nice[x] || x).join(" → ")})` : "Did several steps"];
    }
    default: return ["tap", e.action];
  }
}
// Present tense, for the live strip.
function doing(e) {
  const [, past] = friendly(e);
  return past
    .replace(/^Tapped/, "Tapping").replace(/^Pressed and held/, "Pressing and holding").replace(/^Pressed/, "Pressing")
    .replace(/^Scrolled/, "Scrolling").replace(/^Typed/, "Typing").replace(/^Opened/, "Opening")
    .replace(/^Checked/, "Checking").replace(/^Looked at/, "Looking at").replace(/^Read the/, "Reading the")
    .replace(/^Did/, "Doing");
}
const GLYPH = { tap: "●", swipe: "↕", type: "Aa", key: "↵", app: "▢", look: "◎", steps: "⋯" };

function renderLog(entries, devices) {
  const names = Object.fromEntries(devices.map((d) => [d.id, d.name]));
  const f = $("#filter").value;
  const items = entries.filter((e) => !f || e.device === f).map((e) => {
    const [kind, done] = friendly(e);
    const words = e.ok === undefined ? doing(e) : done;
    const state = e.ok === true ? "ok" : e.ok === false ? "fail" : "wait";
    const badge = e.ok === true ? `${(e.ms / 1000).toFixed(1)} s` : e.ok === false ? "Failed" : "Running";
    return el("li", { class: `act ${state}` },
      el("span", { class: `act-icon k-${kind}`, "aria-hidden": "true" }, GLYPH[kind] || "•"),
      el("div", { class: "act-body" },
        el("div", { class: "act-words" }, words),
        el("div", { class: "act-meta" }, `${names[e.device] || e.device} · ${time(e.at)}`)),
      el("span", { class: `badge ${state}` }, badge));
  });
  $("#log").replaceChildren(...(items.length ? items : [el("li", { class: "act-empty muted" }, "No activity yet.")]));
}

// ---------- live strip ----------
// A command with no result yet = the AI is doing it right now.
function renderLive(entries, devices) {
  const now = Date.now();
  const chips = devices.filter((d) => d.online).map((d) => {
    const latest = entries.find((e) => e.device === d.id);
    const running = latest && latest.ok === undefined && now - latest.at < 30_000;
    const recent = latest && now - latest.at < 20_000;
    const text = running ? doing(latest) : recent ? friendly(latest)[1] : "Ready · waiting for an AI";
    return el("div", { class: `live-chip ${running ? "busy" : recent ? "recent" : "idle"}` },
      el("span", { class: "live-dot", "aria-hidden": "true" }),
      el("b", {}, d.name), el("span", { class: "live-text" }, text));
  });
  $("#live").replaceChildren(...chips);
  $("#live").hidden = !chips.length;
  return chips.some((c) => c.classList.contains("busy"));
}

function renderFilter(devices) {
  const sel = $("#filter"), cur = sel.value;
  sel.replaceChildren(el("option", { value: "" }, "All devices"), ...devices.map((d) => el("option", { value: d.id }, d.name)));
  sel.value = devices.some((d) => d.id === cur) ? cur : "";
}

let lastLog = [], lastDevices = [], busy = false;
$("#filter").addEventListener("change", () => renderLog(lastLog, lastDevices));

// ---------- refresh loop ----------
async function refresh() {
  clearTimeout(timer);
  if (!token) return;
  try {
    const [devices, log] = await Promise.all([api("devices"), api("log")]);
    lastDevices = devices; lastLog = log;
    const online = devices.filter((d) => d.online).length;
    $("#summary").textContent = devices.length
      ? `${devices.length} device${devices.length > 1 ? "s" : ""} · ${online} online`
      : "No devices yet. Add your phone and tablet to get started.";
    $("#devices").replaceChildren(...devices.map(deviceCard));
    renderFilter(devices);
    renderLog(log, devices);
    busy = renderLive(log, devices);
  } catch (err) {
    if (token) $("#summary").textContent = `Couldn't refresh: ${err.message}`;
  }
  if (document.visibilityState === "visible" && token) {
    const idle = Date.now() - lastInteraction > 5 * 60_000;
    timer = setTimeout(refresh, busy ? 2_000 : idle ? 30_000 : 5_000);
  }
}
document.addEventListener("visibilitychange", () => { if (document.visibilityState === "visible") refresh(); });
["pointerdown", "keydown"].forEach((ev) => addEventListener(ev, () => { lastInteraction = Date.now(); }, { passive: true }));

// ---------- add / rename / show key ----------
let editing = null;
function openDialog(device = null) {
  editing = device;
  $("#dlg-title").textContent = device ? `${device.name}` : "Add device";
  $("#d-id").value = device ? device.id : "";
  $("#d-id").disabled = !!device;
  $("#d-name").value = device ? device.name : "";
  $("#dlg-fields").hidden = false; $("#dlg-result").hidden = true; $("#dlg-error").hidden = true;
  $("#dlg-save").hidden = false; $("#dlg-save").textContent = device ? "Save & show key" : "Create";
  $("#dlg").showModal();
}
$("#add-btn").addEventListener("click", () => openDialog());
$("#dlg-cancel").addEventListener("click", () => $("#dlg").close());
$("#dlg-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const d = await api("devices", {
      method: "POST",
      body: JSON.stringify({ id: editing ? editing.id : $("#d-id").value.trim().toLowerCase(), name: $("#d-name").value }),
    });
    $("#r-id").textContent = d.id; $("#r-key").textContent = d.key;
    $("#dlg-fields").hidden = true; $("#dlg-result").hidden = false; $("#dlg-save").hidden = true;
    refresh();
  } catch (err) {
    $("#dlg-error").textContent = err.message; $("#dlg-error").hidden = false;
  }
});
$("#copy-key").addEventListener("click", async () => {
  await navigator.clipboard.writeText($("#r-key").textContent);
  $("#copy-key").textContent = "Copied ✓";
  setTimeout(() => ($("#copy-key").textContent = "Copy key"), 1500);
});

// ---------- start ----------
if (token) { showApp(); refresh(); } else showLogin();
