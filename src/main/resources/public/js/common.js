// Shared helpers for all SkyControl screens.
// The pages only DISPLAY the airport: every decision is made by the Java engine.

const SIM_START_MINUTES = 18 * 60;   // the simulation starts at 18:00 (evening rush)
const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? "").replace(/[&<>"]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));

/** Simulated minute -> "18:42". */
function clockText(minute) {
  if (minute == null || minute < 0) return "--:--";
  const total = (SIM_START_MINUTES + minute) % (24 * 60);
  return String(Math.floor(total / 60)).padStart(2, "0") + ":" + String(total % 60).padStart(2, "0");
}

/** POST form fields to the Java API; shows the server's message or error. */
async function post(path, fields) {
  const res = await fetch("/api/" + path, { method: "POST", body: new URLSearchParams(fields) });
  const data = await res.json();
  if (!res.ok) { toast(data.error, true); throw new Error(data.error); }
  if (data.message) toast(data.message);
  return data;
}

function toast(msg, isError) {
  let box = $("toasts");
  if (!box) { box = document.createElement("div"); box.id = "toasts"; document.body.appendChild(box); }
  const el = document.createElement("div");
  el.className = "toast" + (isError ? " err" : "");
  el.textContent = msg;
  box.appendChild(el);
  setTimeout(() => el.remove(), 4000);
}

function priorityBadge(p) {
  if (p === "EMERGENCY") return '<span class="badge b-emer">MAYDAY</span>';
  if (p === "LOW_FUEL") return '<span class="badge b-low">LOW FUEL</span>';
  return "";
}

function fuelBar(fuel) {
  if (fuel == null) return "";
  const pct = Math.max(4, Math.min(100, fuel / 60 * 100));
  const cls = fuel < 10 ? "crit" : fuel < 20 ? "low" : "";
  return `<span class="fuelbar"><span class="${cls}" style="width:${pct}%"></span></span> <span class="num">${fuel}m</span>`;
}

/** Fills in the shared top bar (clock, policy, live dot) on every page. */
function updateTopbar(s) {
  if ($("clock")) $("clock").textContent = clockText(s.time);
  if ($("policyPill")) $("policyPill").textContent = s.policy + " policy";
  if ($("statePill")) $("statePill").textContent = s.paused ? "PAUSED" : s.speed + "x";
}

/** Opens the live feed; calls onState(state) twice a second. Reconnects automatically. */
function connectLive(onState) {
  const es = new EventSource("/api/stream");
  es.onopen = () => $("liveDot") && $("liveDot").classList.add("on");
  es.onerror = () => $("liveDot") && $("liveDot").classList.remove("on");
  es.onmessage = (ev) => {
    const s = JSON.parse(ev.data);
    updateTopbar(s);
    onState(s);
  };
}
