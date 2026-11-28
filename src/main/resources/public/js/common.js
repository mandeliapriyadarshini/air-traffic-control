// Shared helpers for all SkyControl screens: top bar, live feed, and the three windows
// (flight details, file a flight plan, open schedule). The pages DISPLAY the airport and send
// the controller's decisions; every rule is checked again by the Java engine.

const SIM_START_MINUTES = 18 * 60;   // the simulation starts at 18:00 (evening rush)
const $ = (id) => document.getElementById(id);
const esc = (s) => String(s ?? "").replace(/[&<>"]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const SC = { state: null, models: [], modelInfo: {} };   // latest airport picture, shared by every script

/** Simulated minute -> "18:42". */
function clockText(minute) {
  if (minute == null || minute < 0) return "--:--";
  const total = (SIM_START_MINUTES + minute) % (24 * 60);
  return String(Math.floor(total / 60)).padStart(2, "0") + ":" + String(total % 60).padStart(2, "0");
}
const statusWords = (s) => String(s || "").replaceAll("_", " ").toLowerCase();

/** POST form fields to the Java API; shows the server's message or error. */
async function post(path, fields, opts = {}) {
  const res = await fetch("/api/" + path, { method: "POST", body: new URLSearchParams(fields) });
  const data = await res.json();
  if (!res.ok) {
    if (!opts.quiet) toast(data.error, true);
    const err = new Error(data.error); err.data = data; throw err;
  }
  if (data.message && !opts.silent) toast(data.message);
  return data;
}

function toast(msg, isError) {
  let box = $("toasts");
  if (!box) { box = document.createElement("div"); box.id = "toasts"; document.body.appendChild(box); }
  const el = document.createElement("div");
  el.className = "toast" + (isError ? " err" : "");
  el.textContent = msg;
  box.appendChild(el);
  setTimeout(() => el.remove(), isError ? 6500 : 4000);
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

// ===================================================================================
//  Wake separation: same table as WakeCategory.java, used to SHOW when a runway is safe.
//  (The engine still makes the decision and refuses unsafe clearances.)
// ===================================================================================
const SEP = {
  LIGHT: { LIGHT: 2, MEDIUM: 2, HEAVY: 2, SUPER: 2 },
  MEDIUM: { LIGHT: 3, MEDIUM: 2, HEAVY: 2, SUPER: 2 },
  HEAVY: { LIGHT: 4, MEDIUM: 3, HEAVY: 2, SUPER: 2 },
  SUPER: { LIGHT: 5, MEDIUM: 4, HEAVY: 3, SUPER: 2 },
};
/** {ok, text} describing whether a flight could use this runway right now. */
function runwayAdvice(r, f, now) {
  if (!r.open) return { ok: false, closed: true, text: "closed" };
  if (r.current) return { ok: false, text: `${r.current} on runway · clear ${clockText(r.busyUntil)}` };
  const sepEnd = r.lastWake ? r.lastStart + SEP[r.lastWake][f.wake] : 0;
  const safeAt = Math.max(r.busyUntil, sepEnd);
  if (now < safeAt) return { ok: false, text: `too soon behind ${r.lastWake} · safe ${clockText(safeAt)}` };
  return { ok: true, text: "clear now" };
}

const isQueued = (s, cs) => s.arrivalQueue.includes(cs) || s.departureQueue.includes(cs);

/** Quick "clear on 30L / 30R" buttons for a queue row (manual mode only). */
function quickClearButtons(s, f) {
  if (s.mode !== "MANUAL") return "";
  return `<span class="quick">${s.runways.map(r => {
    const a = runwayAdvice(r, f, s.time);
    return `<button class="tiny ${a.ok ? "" : "ghost danger"}" ${r.open ? "" : "disabled"} title="${esc(r.id + ": " + a.text)}"
      data-clear="${esc(f.callsign)}" data-runway="${r.id}">${r.id}</button>`;
  }).join("")}</span>`;
}
/** Wires every [data-clear] button inside 'root'. */
function wireClearButtons(root) {
  root.querySelectorAll("[data-clear]").forEach(b => b.onclick = (e) => {
    e.stopPropagation();
    post("clear", { callsign: b.dataset.clear, runway: b.dataset.runway }).catch(() => {});
  });
}

// ===================================================================================
//  Top bar: mode switch, score and file tools are added to every page
// ===================================================================================
function buildTopbar() {
  const nav = document.querySelector(".topbar .nav");
  const clockbox = document.querySelector(".topbar .clockbox");
  if (!nav || !clockbox) return;
  const tools = document.createElement("div");
  tools.className = "tools";
  tools.innerHTML = `<button class="plan" id="planBtn" title="Add your own flight and its return flight">+ Flight plan</button>
    <button id="openBtn" title="Load a schedule .csv file and start a new run">Open schedule</button>
    <button id="exportBtn" title="Save a report of this run">Export report</button>
    <input type="file" id="openFile" accept=".csv,.txt,text/csv" class="hidden">`;
  nav.after(tools);
  clockbox.insertAdjacentHTML("afterbegin", `
    <div class="mode" id="modeBtns"><button data-mode="AUTO">Auto</button><button data-mode="MANUAL">Manual</button></div>
    <span class="pill score" id="scorePill" title="Score (manual mode)">Score 0</span>`);
  document.querySelectorAll("#modeBtns button").forEach(b => b.onclick = () => post("mode", { mode: b.dataset.mode }).catch(() => {}));
  $("planBtn").onclick = openFlightPlan;
  $("openBtn").onclick = () => { $("openFile").value = ""; $("openFile").click(); };
  $("openFile").onchange = () => { const file = $("openFile").files[0]; if (file) confirmOpenSchedule(file); };
  $("exportBtn").onclick = exportReport;
}

/** Fills in the shared top bar (clock, policy, mode, score, live dot) on every page. */
function updateTopbar(s) {
  if ($("clock")) $("clock").textContent = clockText(s.time);
  if ($("policyPill")) {                       // the policy only matters while the scheduler is in charge
    $("policyPill").textContent = s.policy;
    $("policyPill").classList.toggle("hidden", s.mode === "MANUAL");
  }
  if ($("statePill")) $("statePill").textContent = s.paused ? "PAUSED" : s.speed + "x";
  document.querySelectorAll("#modeBtns button").forEach(b => b.classList.toggle("on", b.dataset.mode === s.mode));
  const sp = $("scorePill");
  if (sp) {
    sp.textContent = "Score " + s.score.score;
    sp.classList.toggle("neg", s.score.score < 0);
    const last = s.score.recent[0];
    sp.title = last ? `Last: ${last.points > 0 ? "+" : ""}${last.points} ${last.reason}` : "Score goes up for on-time landings, down for unsafe clearances and diversions";
  }
}

/** Opens the live feed; calls onState(state) twice a second. Reconnects automatically. */
function connectLive(onState) {
  buildTopbar();
  const es = new EventSource("/api/stream");
  es.onopen = () => $("liveDot") && $("liveDot").classList.add("on");
  es.onerror = () => $("liveDot") && $("liveDot").classList.remove("on");
  es.onmessage = (ev) => {
    const s = JSON.parse(ev.data);
    SC.state = s;
    updateTopbar(s);
    onState(s);
    if (Detail.cs) renderFlightDetail();
  };
}

fetch("/api/models/details").then(r => r.json()).then(list => {
  SC.models = list;
  for (const m of list) SC.modelInfo[m.model] = m;
}).catch(() => {});

// ===================================================================================
//  Windows (modals)
// ===================================================================================
function openModal(id, html, cls = "") {
  closeModal(id);
  const back = document.createElement("div");
  back.className = "modal-back";
  back.id = id;
  back.innerHTML = `<div class="modal ${cls}" role="dialog" aria-modal="true">${html}</div>`;
  back.addEventListener("mousedown", (e) => { if (e.target === back) closeModal(id); });
  document.body.appendChild(back);
  back.querySelectorAll("[data-close-modal]").forEach(b => b.onclick = () => closeModal(id));
  return back;
}
function closeModal(id) {
  const el = $(id);
  if (el) el.remove();
  if (id === "flightModal") Detail.cs = null;
}
document.addEventListener("keydown", (e) => {
  if (e.key !== "Escape") return;
  const open = document.querySelectorAll(".modal-back");
  if (open.length) closeModal(open[open.length - 1].id);
});

// ===================================================================================
//  Flight details window: opened from the boards, the radar and the gates
// ===================================================================================
const Detail = { cs: null, gatePick: "", html: "" };

function openFlight(callsign) {
  if (!callsign) return;
  openModal("flightModal", `<div class="modal-head"><h2 id="fdTitle"></h2><button class="x" data-close-modal title="Close">×</button></div>
    <div class="modal-body" id="fdBody"></div>`, "wide");
  Detail.cs = callsign;            // set AFTER openModal, which clears it when replacing an old window
  Detail.gatePick = "";
  Detail.html = "";
  renderFlightDetail();
}

function findFlight(s, cs) {
  const live = s.flights.find(f => f.callsign === cs);
  if (live) return { f: live, where: "active" };
  const done = s.finished.find(f => f.callsign === cs);
  if (done) return { f: done, where: "finished" };
  const plan = s.planned.find(p => p.callsign === cs || p.returnCallsign === cs);
  if (plan) return { plan, where: "planned" };
  return null;
}

function renderFlightDetail() {
  const s = SC.state, body = $("fdBody");
  if (!s || !body) return;
  const hit = findFlight(s, Detail.cs);
  if (!hit) {
    $("fdTitle").innerHTML = `<span class="cs">${esc(Detail.cs)}</span>`;
    body.innerHTML = `<div class="empty">This flight is no longer on the system.</div>`;
    Detail.html = "";
    return;
  }
  if (hit.where === "planned") { Detail.html = ""; return renderPlanDetail(hit.plan); }

  const f = hit.f, now = s.time;
  const queuePos = (f.kind === "ARRIVAL" ? s.arrivalQueue : s.departureQueue).indexOf(f.callsign);
  const waiting = hit.where === "active" && queuePos >= 0;
  const airborne = hit.where === "active" && (f.status === "APPROACHING" || f.status === "HOLDING");
  const parked = hit.where === "active" && f.status === "AT_GATE";
  const manual = s.mode === "MANUAL";
  const gate = f.gate && s.gates.find(g => g.id === f.gate);

  $("fdTitle").innerHTML = `<span class="cs">${esc(f.callsign)}</span> <span class="muted" style="font-size:15px;font-weight:500">${f.kind === "ARRIVAL" ? "from" : "to"} ${esc(f.airport)}</span> ${priorityBadge(waiting || airborne ? f.priority : "")}`;

  const row = (k, v) => `<div class="row"><span>${k}</span><span>${v}</span></div>`;
  const delay = Math.max(0, (f.runwayStart >= 0 ? f.runwayStart : now) - f.expectedAt);
  let facts = row("Airline", esc(f.airline))
    + row("Aircraft", `${esc(f.model)} · ${esc(f.category)}`)
    + row("Wake category", esc(f.wake))
    + row("Status", `<b>${esc(statusWords(f.status))}</b>`)
    + row(f.kind === "ARRIVAL" ? "Expected" : "Ready", clockText(f.expectedAt))
    + row("Delay", delay > 0 ? `<span style="color:${delay > 15 ? "var(--red)" : "var(--amber)"}">${delay} min</span>` : "on time");
  if (f.fuel != null && f.kind === "ARRIVAL" && hit.where === "active" && f.status !== "AT_GATE" && f.status !== "TAXIING_IN") facts += row("Fuel", fuelBar(f.fuel));
  if (waiting) facts += row("Queue position", `#${queuePos + 1} of ${(f.kind === "ARRIVAL" ? s.arrivalQueue : s.departureQueue).length}`);
  if (f.runway) facts += row("Runway", esc(f.runway) + (f.runwayStart >= 0 ? " at " + clockText(f.runwayStart) : ""));
  if (f.gate) facts += row("Gate", esc(f.gate) + (parked && gate && gate.readyAt >= 0 ? ` · ready ${clockText(gate.readyAt)}` : ""));
  if (f.returnCallsign || f.linked) facts += row(f.kind === "ARRIVAL" ? "Return flight" : "Arrived as",
    `<a href="#" data-open="${esc(f.returnCallsign || f.linked)}">${esc(f.returnCallsign || f.linked)}</a>${f.returnTo ? " to " + esc(f.returnTo) : ""}${f.plannedDeparture >= 0 ? " at " + clockText(f.plannedDeparture) : ""}`);

  // ---- actions: each one is only enabled when it makes sense for this flight
  const why = (ok, reason) => ok ? "" : `disabled title="${esc(reason)}"`;
  const notWaiting = hit.where !== "active" ? "This flight has finished." : `Only flights waiting for a runway (this one is ${statusWords(f.status)}).`;

  const rwButtons = s.runways.map(r => {
    const a = runwayAdvice(r, f, now);
    const ok = manual && waiting && r.open;
    const reason = !manual ? "Switch to Manual mode to clear flights yourself." : !waiting ? notWaiting : "Runway " + r.id + " is closed.";
    return `<button class="${a.ok || !ok ? "" : "warn"}" data-act="clear" data-runway="${r.id}" ${why(ok, reason)}>
      Clear on ${r.id}<small>${waiting ? esc(a.text) : r.open ? "open" : "closed"}</small></button>`;
  }).join("");

  const fitting = s.gates.filter(g => !g.occupant && sizeRank(g.size) >= sizeRank(f.gateSize));
  if (!fitting.some(g => g.id === Detail.gatePick)) Detail.gatePick = fitting[0] ? fitting[0].id : "";
  const gateOptions = fitting.map(g => `<option value="${g.id}" ${g.id === Detail.gatePick ? "selected" : ""}>${g.id} · ${g.size.toLowerCase()}${g.remote ? " remote" : ""}</option>`).join("");

  const html = `<div class="facts">${facts}</div>
    <div class="act-group">
      <h3>Runway clearance ${manual ? "" : `<span class="badge b-normal" style="margin-left:6px">AUTO mode</span>`}</h3>
      <div class="rw-buttons">${rwButtons}</div>
      <div class="why">${manual ? (waiting ? "Red buttons mean it is too soon: clearing anyway is refused and costs points." : esc(notWaiting))
        : "In Auto mode the scheduler clears flights. Switch Mode → Manual in the top bar to do it yourself."}</div>
    </div>
    <div class="act-group">
      <h3>Queue and emergencies</h3>
      <div class="actions">
        <button class="ghost" data-act="back" ${why(waiting, notWaiting)}>Send to back of queue</button>
        <button class="danger" data-act="mayday" ${why(waiting && f.priority !== "EMERGENCY", f.priority === "EMERGENCY" ? "Already declared MAYDAY." : notWaiting)}>Declare MAYDAY</button>
        <button class="ghost danger" data-act="divert" ${why(airborne, hit.where !== "active" ? "This flight has finished." : "Only arrivals still in the air can be diverted.")}>Divert to Abu Dhabi</button>
      </div>
    </div>
    <div class="act-group">
      <h3>Gate</h3>
      <div class="actions">
        <select id="fdGate" style="flex:1;min-width:0" ${parked && fitting.length ? "" : "disabled"}>${parked ? (gateOptions || "<option>No free gate fits</option>") : `<option>${f.gate ? "At " + esc(f.gate) : "Not at a gate"}</option>`}</select>
        <button data-act="gate" ${why(parked && fitting.length > 0, !parked ? "Only aircraft parked at a gate can be moved." : "No free gate is big enough.")}>Move to gate</button>
      </div>
      ${parked ? `<div class="why">Needs a ${f.gateSize.toLowerCase()} gate or bigger. The turnaround timer carries on.</div>` : ""}
    </div>`;
  const focused = document.activeElement;
  if (focused && focused.id === "fdGate") return;      // don't close the gate list while it is open
  if (html === Detail.html) return;
  Detail.html = html;
  body.innerHTML = html;

  body.querySelectorAll("[data-open]").forEach(a => a.onclick = (e) => { e.preventDefault(); openFlight(a.dataset.open); });
  if ($("fdGate")) $("fdGate").onchange = () => Detail.gatePick = $("fdGate").value;
  body.querySelectorAll("[data-act]").forEach(b => b.onclick = () => {
    const cs = f.callsign;
    const act = b.dataset.act;
    const call = act === "clear" ? post("clear", { callsign: cs, runway: b.dataset.runway })
      : act === "back" ? post("flight/back", { callsign: cs })
      : act === "mayday" ? post("events", { type: "MAYDAY", callsign: cs })
      : act === "divert" ? post("flight/divert", { callsign: cs })
      : post("flight/gate", { callsign: cs, gate: $("fdGate").value });
    call.catch(() => {});
  });
}

function renderPlanDetail(p) {
  $("fdTitle").innerHTML = `<span class="cs">${esc(p.callsign)}</span> <span class="badge b-ok">FILED</span>`;
  const row = (k, v) => `<div class="row"><span>${k}</span><span>${v}</span></div>`;
  $("fdBody").innerHTML = `<div class="facts">
      ${row("Airline", esc(p.airline))}${row("Aircraft", esc(p.model))}
      ${row("From", esc(p.origin))}${row("Arrives", p.arrivalTime)}
      ${row("On radar from", clockText(Math.max(0, p.arrivalAt - 25)))}${row("Return flight", esc(p.returnCallsign) + " to " + esc(p.destination))}
      ${row("Departs", p.departureTime)}${row("Status", "<b>scheduled</b>")}
    </div>
    <div class="why muted">A filed flight appears on radar 25 minutes before it arrives. Actions become available then.</div>`;
}

const sizeRank = (s) => ({ SMALL: 0, MEDIUM: 1, LARGE: 2 }[s] ?? 0);

// ===================================================================================
//  File a flight plan
// ===================================================================================
const FLIGHT_NUMBER = /^([A-Z]{2,3}|[A-Z][0-9]|[0-9][A-Z])[0-9]{1,4}[A-Z]?$/;
const PLAN_FIELDS = ["callsign", "airline", "model", "origin", "arrivalTime", "fuel", "returnCallsign", "destination", "departureTime"];
const touched = new Set();

function nextNumber(cs) {
  const m = cs.match(/^(.*?)(\d+)$/);
  if (!m) return "";
  return m[1] + String(Number(m[2]) + 1).padStart(m[2].length, "0");
}
function parseClock(t) {
  const m = String(t || "").trim().match(/^([01]\d|2[0-3]):([0-5]\d)$/);
  return m ? Number(m[1]) * 60 + Number(m[2]) : -1;
}

function openFlightPlan() {
  touched.clear();
  const field = (name, label, attrs = "") => `<div><label for="fp_${name}">${label}</label>
    <input id="fp_${name}" name="${name}" ${attrs} autocomplete="off"><div class="err-text" id="fpe_${name}"></div><div class="hint" id="fph_${name}"></div></div>`;
  const models = SC.models.map(m => `<option value="${m.model}" ${m.model === "A320" ? "selected" : ""}>${m.model} · ${m.category}</option>`).join("");
  const nowClock = SC.state ? clockText(SC.state.time + 30) : "19:00";
  openModal("planModal", `<div class="modal-head"><h2>File a flight plan</h2><button class="x" data-close-modal>×</button></div>
    <form class="modal-body" id="planForm" novalidate>
      <h3 style="margin-bottom:8px">Arrival</h3>
      <div class="form-row">${field("callsign", "Flight number", 'placeholder="EK512" style="text-transform:uppercase"')}${field("airline", "Airline", 'placeholder="Emirates"')}</div>
      <div class="form-row">
        <div><label for="fp_model">Aircraft</label><select id="fp_model" name="model">${models}</select><div class="err-text" id="fpe_model"></div><div class="hint" id="fph_model"></div></div>
        ${field("origin", "From", 'placeholder="London"')}
      </div>
      <div class="form-row">${field("arrivalTime", "Arrival time (24h)", `placeholder="${nowClock}" inputmode="numeric"`)}${field("fuel", "Fuel on arrival at radar (minutes)", 'value="60" inputmode="numeric"')}</div>
      <h3 style="margin:14px 0 8px">Return flight</h3>
      <div class="form-row">${field("returnCallsign", "Flight number", 'placeholder="EK513" style="text-transform:uppercase"')}${field("destination", "To", 'placeholder="London"')}</div>
      <div class="form-row">${field("departureTime", "Departure time (24h)", 'placeholder="21:00" inputmode="numeric"')}<div></div></div>
      <div class="err-text" id="fpe_form" style="margin:6px 0"></div>
      <div class="actions" style="justify-content:flex-end;margin-top:8px">
        <button type="button" class="ghost" data-close-modal>Cancel</button>
        <button type="submit">File flight plan</button>
      </div>
    </form>`);
  const form = $("planForm");
  form.querySelectorAll("input, select").forEach(el => {
    el.addEventListener("input", () => { autoFill(el.name); checkPlan(false); });
    el.addEventListener("blur", () => { touched.add(el.name); checkPlan(false); });
  });
  form.onsubmit = submitPlan;
  checkPlan(false);
  $("fp_callsign").focus();
}

/** Return flight number and destination are filled in for you (you can change them). */
function autoFill(changed) {
  const ret = $("fp_returnCallsign"), dest = $("fp_destination");
  if (changed === "callsign" && (!ret.value || ret.dataset.auto === "1")) {
    const cs = $("fp_callsign").value.trim().toUpperCase();
    ret.value = FLIGHT_NUMBER.test(cs) ? nextNumber(cs) : "";
    ret.dataset.auto = "1";
  }
  if (changed === "returnCallsign") ret.dataset.auto = "0";
  if (changed === "origin" && (!dest.value || dest.dataset.auto === "1")) { dest.value = $("fp_origin").value; dest.dataset.auto = "1"; }
  if (changed === "destination") dest.dataset.auto = "0";
}

/** Same rules as FlightPlanValidator.java, so mistakes show in red while typing. Returns the errors. */
function planErrors(v) {
  const e = {}, h = {};
  const now = SC.state ? SC.state.time : 0;
  const nowClock = (SIM_START_MINUTES + now) % 1440;
  const cs = v.callsign.toUpperCase(), back = v.returnCallsign.toUpperCase();
  if (!cs) e.callsign = "Flight number is required.";
  else if (!FLIGHT_NUMBER.test(cs)) e.callsign = "Use an airline code and 1-4 digits, like EK512.";
  if (!v.airline.trim()) e.airline = "Airline is required.";
  if (!v.origin.trim()) e.origin = "Where is it flying from?";
  const info = SC.modelInfo[v.model];
  if (info) h.model = `${info.wake.toLowerCase()} wake · ${info.turnaround} min turnaround · needs ${info.gateSize.toLowerCase()} gate`;

  let ahead = -1;
  const arr = parseClock(v.arrivalTime);
  if (arr < 0) e.arrivalTime = "Use 24-hour HH:MM, like 19:45.";
  else {
    const a = ((arr - nowClock) % 1440 + 1440) % 1440;
    if (a === 0 || a > 720) e.arrivalTime = `${v.arrivalTime} is in the past (it is ${clockText(now)} now).`;
    else if (a < 3) e.arrivalTime = "Too soon: give the aircraft at least 3 minutes to arrive.";
    else { ahead = a; h.arrivalTime = `In ${a} min · on radar from ${clockText(now + Math.max(0, a - 25))}`; }
  }
  const fuel = Number(v.fuel);
  if (!/^\d+$/.test(v.fuel.trim())) e.fuel = "Fuel must be a whole number of minutes.";
  else if (fuel <= 0) e.fuel = "Fuel must be a positive number of minutes.";
  else if (ahead > 0) {
    const needed = Math.min(25, ahead) + 6;
    if (fuel < needed) e.fuel = `Not enough fuel: needs at least ${needed} minutes to arrive with a reserve.`;
  }
  if (!back) e.returnCallsign = "Return flight number is required.";
  else if (!FLIGHT_NUMBER.test(back)) e.returnCallsign = "Use an airline code and 1-4 digits, like EK513.";
  else if (back === cs) e.returnCallsign = "The return flight needs a different number.";
  if (!v.destination.trim()) e.destination = "Where does the return flight go?";

  const dep = parseClock(v.departureTime);
  if (dep < 0) e.departureTime = "Use 24-hour HH:MM, like 21:30.";
  else if (ahead > 0 && info) {
    const need = info.runway + 3 + info.turnaround;
    const after = ((dep - arr) % 1440 + 1440) % 1440;
    const earliest = clockText(now + ahead + need);
    if (after > 720 || after < need) e.departureTime = `Departs before the turnaround is done: an ${info.model} needs ${info.turnaround} min at the gate, so the earliest is ${earliest}.`;
    else h.departureTime = `${after} min after landing (earliest ${earliest})`;
  }
  // before a valid departure time is typed, still tell the user the earliest one
  if (ahead > 0 && info && !h.departureTime) h.departureTime = `Earliest ${clockText(now + ahead + info.runway + 3 + info.turnaround)}`;
  return { e, h };
}

function planValues() {
  const v = {};
  for (const n of PLAN_FIELDS) v[n] = ($("fp_" + n) ? $("fp_" + n).value : "").trim();
  return v;
}

function showPlanErrors(errors, hints, all) {
  for (const n of PLAN_FIELDS) {
    const show = all || touched.has(n);
    const msg = show ? errors[n] || "" : "";
    $("fpe_" + n).textContent = msg;
    $("fp_" + n).classList.toggle("bad", !!msg);
    $("fph_" + n).textContent = msg ? "" : (hints[n] || "");
  }
}

function checkPlan(all) {
  if (!$("planForm")) return {};
  const { e, h } = planErrors(planValues());
  showPlanErrors(e, h, all);
  return e;
}

async function submitPlan(ev) {
  ev.preventDefault();
  PLAN_FIELDS.forEach(n => touched.add(n));
  $("fpe_form").textContent = "";
  const errors = checkPlan(true);
  if (Object.keys(errors).length) {
    $("fpe_form").textContent = `Please fix the ${Object.keys(errors).length} box${Object.keys(errors).length > 1 ? "es" : ""} in red.`;
    return;
  }
  try {
    await post("flightplan", planValues(), { quiet: true });
    closeModal("planModal");
  } catch (err) {
    // the server found something the form could not (for example a flight number already in use)
    const fields = (err.data && err.data.fields) || {};
    showPlanErrors(fields, {}, true);
    $("fpe_form").textContent = Object.keys(fields).length ? "The tower rejected the plan: see the boxes in red." : err.message;
  }
}

// ===================================================================================
//  Open schedule (file picker) and Export report (save dialog)
// ===================================================================================
async function confirmOpenSchedule(file) {
  const text = await file.text();
  const rows = text.split(/\r?\n/).filter(l => l.trim() && !l.trim().startsWith("#") && !/^appear_minute/i.test(l.trim())).length;
  openModal("openModal", `<div class="modal-head"><h2>Open schedule</h2><button class="x" data-close-modal>×</button></div>
    <div class="modal-body">
      <div class="dropzone"><b style="color:var(--navy)">${esc(file.name)}</b><br>${rows} flight row${rows === 1 ? "" : "s"} · ${(file.size / 1024).toFixed(1)} KB</div>
      <p style="font-size:13px">Opening a schedule <b>saves the current run as a report</b> and <b>starts a new run</b> at 18:00 with these flights.
        If the file has mistakes, nothing changes and the current run keeps going.</p>
      <p class="muted" style="font-size:12px;margin:0">Format: <span class="mono">appear_minute,callsign,airline,model,origin,fuel_minutes,minutes_out</span></p>
      <div id="openErr"></div>
      <div class="actions" style="justify-content:flex-end;margin-top:14px">
        <button class="ghost" data-close-modal>Cancel</button>
        <button id="openGo">Save run and open</button>
      </div>
    </div>`);
  $("openGo").onclick = async () => {
    $("openGo").disabled = true;
    try {
      await post("schedule/open", { name: file.name, text }, { quiet: true });
      closeModal("openModal");
    } catch (err) {
      const probs = (err.data && err.data.problems) || [];
      const back = $("openModal");
      if (back) back.querySelector(".modal").classList.add("alert");
      $("openErr").innerHTML = `<p class="err-text" style="font-size:13px;margin-top:12px">${esc(probs.length ? "This file could not be opened. The current run is still going." : err.message)}</p>
        ${probs.length ? `<ul class="problems">${probs.slice(0, 8).map(p => `<li>${esc(p)}</li>`).join("")}${probs.length > 8 ? `<li>…and ${probs.length - 8} more</li>` : ""}</ul>` : ""}`;
      $("openGo").textContent = "Choose another file";
      $("openGo").disabled = false;
      $("openGo").onclick = () => { closeModal("openModal"); $("openFile").value = ""; $("openFile").click(); };
    }
  };
}

async function exportReport() {
  try {
    const res = await fetch("/api/export/report");
    if (!res.ok) { toast((await res.json()).error, true); return; }
    const blob = await res.blob();
    const name = ((res.headers.get("Content-Disposition") || "").match(/filename="([^"]+)"/) || [])[1] || "skycontrol_report.csv";
    if (window.showSaveFilePicker) {          // Chrome / Edge: a real "Save as" window
      try {
        const handle = await window.showSaveFilePicker({ suggestedName: name, types: [{ description: "CSV report", accept: { "text/csv": [".csv"] } }] });
        const w = await handle.createWritable();
        await w.write(blob);
        await w.close();
        toast("Report saved as " + handle.name);
      } catch (e) {
        if (e.name !== "AbortError") throw e;   // the user pressed Cancel
      }
      return;
    }
    const a = document.createElement("a");    // other browsers: normal download
    a.href = URL.createObjectURL(blob);
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 1000);
    toast("Report downloaded: " + name);
  } catch (e) {
    toast("Could not export: " + e.message, true);
  }
}
