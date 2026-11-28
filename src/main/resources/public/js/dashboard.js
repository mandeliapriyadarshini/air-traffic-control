// Operations dashboard: statistics, controls, events, runways, gates and the policy experiment.

let state = null;
let sliderBusy = false;

function render(s) {
  state = s;
  const st = s.stats;
  $("kLand").textContent = st.landings;
  $("kDep").textContent = st.departures;
  $("kArrDelay").textContent = st.avgArrivalDelay + " min";
  $("kDepDelay").textContent = st.avgDepartureDelay + " min";
  $("kOnTime").textContent = st.onTimePct + "%";
  $("kDiv").textContent = st.diversions;
  $("kHold").textContent = st.holding;
  $("kGates").textContent = st.gatesOccupied + " / " + st.gatesTotal;

  document.querySelectorAll("#policyBtns button").forEach(b => b.classList.toggle("on", b.dataset.policy === s.policy));
  $("policyDesc").textContent = s.policyDescription;
  $("pauseBtn").textContent = s.paused ? "Resume" : "Pause";
  document.querySelectorAll("#speedBtns button").forEach(b => b.classList.toggle("on", Number(b.dataset.speed) === s.speed));
  if (!sliderBusy) { $("traffic").value = s.trafficRate; $("trafficVal").textContent = s.trafficRate; }

  // MAYDAY candidates: flights still waiting for a runway
  const candidates = s.flights.filter(f => ["APPROACHING", "HOLDING", "READY_FOR_DEPARTURE"].includes(f.status) && f.priority !== "EMERGENCY");
  const sel = $("maydaySel"), keep = sel.value;
  sel.innerHTML = candidates.map(f => `<option value="${f.callsign}">${f.callsign} · ${f.model} · ${f.status.replaceAll("_", " ").toLowerCase()}</option>`).join("")
    || `<option value="">No flights waiting</option>`;
  if (candidates.some(f => f.callsign === keep)) sel.value = keep;

  renderRunways(s);
  renderGates(s);
  renderScore(s);
}

function renderScore(s) {
  $("bigScore").textContent = s.score.score;
  $("bigScore").classList.toggle("neg", s.score.score < 0);
  $("modeBadge").textContent = s.mode;
  $("modeBadge").className = "badge " + (s.mode === "MANUAL" ? "b-red" : "b-normal");
  setHtml("points", s.score.recent.map(c => `<li><span class="num muted">${clockText(c.time)}</span>
      <span class="${c.points >= 0 ? "plus" : "minus"}">${c.points > 0 ? "+" : ""}${c.points}</span><span>${esc(c.reason)}</span></li>`).join("")
    || `<div class="empty">${s.mode === "MANUAL" ? "Clear your first flight to score." : "Switch to Manual mode to start scoring."}</div>`);
}

const lastHtml = {};
function setHtml(id, html) {      // only redraw when something changed, so selects and buttons keep working
  if (lastHtml[id] === html) return false;
  $(id).innerHTML = html; lastHtml[id] = html;
  return true;
}
const manualPick = {};            // runway id -> callsign chosen in its drop-down

function renderRunways(s) {
  const byCs = Object.fromEntries(s.flights.map(f => [f.callsign, f]));
  const chip = (cs) => {
    const f = byCs[cs]; if (!f) return "";
    const cls = f.priority === "EMERGENCY" ? "emer" : f.priority === "LOW_FUEL" ? "low" : "";
    return `<span class="chip ${cls}" data-open="${esc(cs)}">${f.kind === "ARRIVAL" ? "↓" : "↑"} ${esc(cs)}</span>`;
  };
  const open = s.runways.filter(r => r.open);
  const waiting = s.arrivalQueue.concat(s.departureQueue).map(cs => byCs[cs]).filter(Boolean);
  $("rwHint").textContent = s.mode === "MANUAL" ? "Manual: pick a flight under a runway and press Clear" : "";
  const html = s.runways.map((r) => {
    // the first open runway prefers arrivals, the second prefers departures (same rule as the Java scheduler)
    const role = !r.open ? "closed" : open.length === 1 ? "mixed" : open[0].id === r.id ? "arrivals" : "departures";
    const queue = role === "arrivals" ? s.arrivalQueue : role === "departures" ? s.departureQueue
      : role === "mixed" ? s.arrivalQueue.concat(s.departureQueue) : [];
    const usage = s.stats.runwayUsagePct[r.id] || 0;
    return `<div class="runway-card ${r.open ? "" : "closed"}">
      <div class="top">
        <div><span class="name">${r.id}</span>
          <span class="badge ${r.open ? "b-ok" : "b-red"}" style="margin-left:8px">${r.open ? "OPEN · " + role : "CLOSED" + (r.closedUntil >= 0 ? " until " + clockText(r.closedUntil) : "")}</span></div>
        <div>${r.open ? `<button class="ghost small" data-close="${r.id}">Close</button>` : `<button class="small" data-reopen="${r.id}">Reopen</button>`}</div>
      </div>
      <div class="usage"><span style="width:${usage}%"></span></div>
      <div class="muted" style="font-size:12px">${usage}% busy · ${r.movements} movements · last wake: ${r.lastWake || "–"}</div>
      <div class="timeline">
        ${r.current ? `<span class="chip now" data-open="${esc(r.current)}">ON RUNWAY ${esc(r.current)}</span>` : `<span class="chip">runway clear</span>`}
        ${s.mode === "MANUAL" ? "" : queue.slice(0, 7).map(chip).join("")}
      </div>
      ${s.mode === "MANUAL" ? manualClear(s, r, waiting) : ""}
    </div>`;
  }).join("");
  const focused = document.activeElement;
  if (focused && focused.tagName === "SELECT" && $("runways").contains(focused)) return;   // don't close an open drop-down
  if (!setHtml("runways", html)) return;
  document.querySelectorAll("[data-close]").forEach(b => b.onclick = () =>
    post("events", { type: "STORM", runway: b.dataset.close, minutes: $("stormMinutes").value }).catch(() => {}));
  document.querySelectorAll("[data-reopen]").forEach(b => b.onclick = () =>
    post("events", { type: "REOPEN", runway: b.dataset.reopen }).catch(() => {}));
  document.querySelectorAll("#runways [data-open]").forEach(c => c.onclick = () => openFlight(c.dataset.open));
  document.querySelectorAll("[data-pick]").forEach(sel => sel.onchange = () => { manualPick[sel.dataset.pick] = sel.value; lastHtml.runways = null; });
  document.querySelectorAll("[data-manual-clear]").forEach(b => b.onclick = () => {
    const cs = $("pick" + b.dataset.manualClear).value;
    if (cs) post("clear", { callsign: cs, runway: b.dataset.manualClear }).catch(() => {});
  });
}

/** Manual mode: choose any waiting flight and clear it onto this runway. Shows when it is safe. */
function manualClear(s, r, waiting) {
  if (!waiting.some(f => f.callsign === manualPick[r.id])) manualPick[r.id] = waiting[0] ? waiting[0].callsign : "";
  const opts = waiting.map(f => {
    const a = runwayAdvice(r, f, s.time);
    return `<option value="${esc(f.callsign)}" ${f.callsign === manualPick[r.id] ? "selected" : ""}>${f.kind === "ARRIVAL" ? "↓" : "↑"} ${esc(f.callsign)} · ${esc(f.model)} · ${a.ok ? "safe now" : esc(a.text)}</option>`;
  }).join("");
  return `<div class="manual-clear">
    <select id="pick${r.id}" data-pick="${r.id}" ${waiting.length ? "" : "disabled"}>${opts || "<option value=''>Nobody waiting</option>"}</select>
    <button class="small" data-manual-clear="${r.id}" ${waiting.length && r.open ? "" : "disabled"}>Clear on ${r.id}</button>
  </div>`;
}

function renderGates(s) {
  $("gateCount").textContent = s.stats.gatesOccupied + " of " + s.stats.gatesTotal + " used";
  setHtml("gates", s.gates.map(g => `<div class="gate ${g.occupant ? "busy" : ""} ${g.remote ? "remote" : ""}" ${g.occupant ? `data-open="${esc(g.occupant)}"` : ""}
      title="${g.size}${g.remote ? " remote stand" : ""}${g.occupant ? " · " + esc(g.occupant) + " ready " + clockText(g.readyAt) : ""}"><b>${g.id}</b>${g.occupant ? esc(g.occupant) : g.size.toLowerCase()}</div>`).join(""));
}

// ------------------------------------------------------------------ experiment
function bars(results, key, label, unit) {
  const max = Math.max(1, ...results.map(r => r[key]));
  return `<div class="bar-row"><span>${label}</span><div class="track">
    ${results.map(r => `<div class="b ${r.policy === "FCFS" ? "fcfs" : "pri"}" style="width:${Math.max(6, r[key] / max * 100)}%">${r.policy} ${r[key]}${unit}</div>`).join("")}
  </div></div>`;
}

async function runExperiment() {
  $("expOut").innerHTML = `<div class="empty">Running both simulations…</div>`;
  const q = new URLSearchParams({ rate: $("expRate").value, minutes: $("expMin").value, seed: $("expSeed").value });
  const res = await fetch("/api/experiment?" + q);
  const data = await res.json();
  if (!res.ok) { toast(data.error, true); $("expOut").innerHTML = ""; return; }
  const r = data.results;
  $("expOut").innerHTML = `
    <table class="simple">
      <thead><tr><th>Policy</th><th>Landed</th><th>Departed</th><th>Diverted</th><th>Avg arrival delay</th><th>Avg departure delay</th><th>Max delay</th><th>On time</th><th>MAYDAY waited</th></tr></thead>
      <tbody>${r.map(x => `<tr><td><b>${x.policy}</b></td><td>${x.landings}</td><td>${x.departures}</td><td><b>${x.diversions}</b></td>
        <td>${x.avgArrivalDelay} min</td><td>${x.avgDepartureDelay} min</td><td>${x.maxDelay} min</td><td>${x.onTimePct}%</td>
        <td>${x.emergencyWait < 0 ? "–" : x.emergencyWait + " min"}</td></tr>`).join("")}</tbody>
    </table>
    <div class="bars" style="margin-top:12px">
      ${bars(r, "diversions", "Diversions", "")}
      ${bars(r, "avgArrivalDelay", "Avg arrival delay", "m")}
      ${bars(r, "emergencyWait", "MAYDAY wait", "m")}
    </div>
    <p class="muted" style="font-size:12px;margin-top:8px">${summary(r)}</p>`;
}

function summary(r) {
  const f = r[0], p = r[1];
  const saved = f.diversions - p.diversions;
  return saved > 0
    ? `Priority scheduling prevented ${saved} diversion${saved > 1 ? "s" : ""} and handled the emergency faster, at the cost of ${Math.max(0, (p.avgArrivalDelay - f.avgArrivalDelay)).toFixed(1)} extra minutes of average arrival delay.`
    : `With this traffic both policies coped similarly. Try a higher traffic rate.`;
}

// ------------------------------------------------------------------ wiring
document.querySelectorAll("#policyBtns button").forEach(b => b.onclick = () => post("policy", { name: b.dataset.policy }).catch(() => {}));
$("pauseBtn").onclick = () => post("control", { action: state && state.paused ? "resume" : "pause" }).catch(() => {});
document.querySelectorAll("#speedBtns button").forEach(b => b.onclick = () => post("control", { speed: b.dataset.speed }).catch(() => {}));
$("traffic").oninput = () => { sliderBusy = true; $("trafficVal").textContent = $("traffic").value; };
$("traffic").onchange = () => post("control", { traffic: $("traffic").value }).finally(() => sliderBusy = false).catch(() => {});
$("maydayBtn").onclick = () => { if ($("maydaySel").value) post("events", { type: "MAYDAY", callsign: $("maydaySel").value }).catch(() => {}); };
$("stormBtn").onclick = () => post("events", { type: "STORM", runway: $("stormRunway").value, minutes: $("stormMinutes").value }).catch(() => {});
document.querySelectorAll("[data-surge]").forEach(b => b.onclick = () => post("events", { type: "SURGE", count: b.dataset.surge }).catch(() => {}));
$("addForm").onsubmit = (e) => {
  e.preventDefault();
  post("flights", Object.fromEntries(new FormData(e.target))).then(() => e.target.reset()).catch(() => {});
};
$("expBtn").onclick = () => runExperiment().catch(err => toast(err.message, true));
$("expCsv").onclick = () => { if (!$("expOut").querySelector("table")) { toast("Run the experiment first.", true); return; } window.location.href = "/api/export/experiment"; };
$("flightsCsv").onclick = () => { window.location.href = "/api/export/flights"; };
$("reportBtn").onclick = exportReport;
$("gates").addEventListener("click", (e) => { const g = e.target.closest("[data-open]"); if (g) openFlight(g.dataset.open); });

fetch("/api/models").then(r => r.json()).then(models => {
  $("modelSel").innerHTML = models.map(m => `<option ${m === "A320" ? "selected" : ""}>${m}</option>`).join("");
});
connectLive(render);
