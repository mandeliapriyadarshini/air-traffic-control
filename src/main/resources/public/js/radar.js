// Radar screen: draws the airport and every aircraft on a canvas, 60 times a second.
// Positions are worked out from each flight's status and times sent by the Java engine.

const canvas = $("radar");
const ctx = canvas.getContext("2d");
let state = null;            // latest picture from the server
let stateAt = 0;             // when it arrived (to animate smoothly between updates)
let selected = null;         // callsign picked by the user
const drawn = {};            // callsign -> {x, y} last drawn position (for smoothing)
const hits = [];             // clickable aircraft positions for this frame

const RED = "#c8102e", INK = "#1d1d1f", AMBER = "#d97706", RING = "#f3c4ca", MUTED = "#9a9aa3";
const MAX_MINUTES = 32;      // radar edge = 32 minutes from the airport

// ------------------------------------------------------------------ geometry helpers
function hash(s) { let h = 0; for (const c of s) h = (h * 31 + c.charCodeAt(0)) >>> 0; return h; }
function bearing(callsign) { return (hash(callsign) % 360) * Math.PI / 180; }

function layout() {
  const w = canvas.clientWidth, h = canvas.clientHeight;
  const R = Math.min(w, h) / 2 - 24;
  const cx = w / 2, cy = h / 2;
  const rwLen = R * 0.56, gap = 44;
  return {
    w, h, R, cx, cy, rwLen,
    runway: {
      "30L": { x1: cx + rwLen / 2, x2: cx - rwLen / 2, y: cy - gap / 2 },
      "30R": { x1: cx + rwLen / 2, x2: cx - rwLen / 2, y: cy + gap / 2 },
    },
    holdR: R * 0.44,
    terminalY: cy + gap / 2 + 42,
  };
}

/** Simulated time right now, including the fraction of a minute since the last update. */
function simTime() {
  if (!state) return 0;
  if (state.paused) return state.time;
  const msPerMinute = 1000 / state.speed;
  return state.time + Math.min(1, (performance.now() - stateAt) / msPerMinute);
}

function gatePos(L, gateId) {
  if (!state || !gateId) return { x: L.cx, y: L.terminalY };
  const ids = state.gates.map(g => g.id);
  const i = Math.max(0, ids.indexOf(gateId));
  const span = L.rwLen * 1.1;
  return { x: L.cx - span / 2 + (span * i) / Math.max(1, ids.length - 1), y: L.terminalY + 10 };
}

/** Where should this flight be drawn at time t? */
function positionOf(f, t, L, depIndex, holdIndex) {
  const b = bearing(f.callsign);
  switch (f.status) {
    case "APPROACHING": {
      const minutesOut = Math.max(0, f.expectedAt - t);
      const r = L.holdR + (minutesOut / MAX_MINUTES) * (L.R - L.holdR);
      return { x: L.cx + Math.cos(b) * r, y: L.cy + Math.sin(b) * r };
    }
    case "HOLDING": {
      // four holding stacks around the airport; each aircraft orbits its stack
      // stacks sit north-east, north-west, east and west: away from the terminal in the south
      const STACKS = [-50, -130, 12, 168];
      const stack = Math.floor(((b * 180 / Math.PI) % 360) / 90);
      const sa = STACKS[stack] * Math.PI / 180;
      const sr = L.holdR * 1.08;
      const sx = L.cx + Math.cos(sa) * sr, sy = L.cy + Math.sin(sa) * sr;
      const orbit = 16 + (holdIndex % 4) * 7;
      const ang = (performance.now() / 2500) + (hash(f.callsign) % 628) / 100;
      return { x: sx + Math.cos(ang) * orbit, y: sy + Math.sin(ang) * orbit * 0.6 };
    }
    case "LANDING": case "TAKING_OFF": {
      const rw = L.runway[f.runway] || L.runway["30L"];
      const p = Math.min(1, Math.max(0, (t - f.runwayStart) / Math.max(1, f.runwayEnd - f.runwayStart)));
      return { x: rw.x1 + (rw.x2 - rw.x1) * p, y: rw.y };
    }
    case "TAXIING_IN": {
      const rw = L.runway[f.runway] || L.runway["30L"];
      return { x: rw.x2 + 18, y: (rw.y + L.terminalY) / 2 };
    }
    case "AT_GATE": return gatePos(L, f.gate);
    case "READY_FOR_DEPARTURE": {
      const rw = L.runway["30R"];
      return { x: rw.x1 + 14 + (depIndex % 8) * 11, y: rw.y + 12 + Math.floor(depIndex / 8) * 11 };
    }
    case "DEPARTED": {
      const rw = L.runway[f.runway] || L.runway["30R"];
      const since = t - f.finishedAt;
      const r = 8 + (since / MAX_MINUTES) * L.R * 2.2;
      return { x: rw.x2 + Math.cos(b) * r, y: rw.y + Math.sin(b) * r };
    }
    default: return null;
  }
}

// ------------------------------------------------------------------ drawing
function draw() {
  const dpr = window.devicePixelRatio || 1;
  if (canvas.width !== canvas.clientWidth * dpr) {
    canvas.width = canvas.clientWidth * dpr;
    canvas.height = canvas.clientHeight * dpr;
  }
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  const L = layout();
  ctx.clearRect(0, 0, L.w, L.h);

  // range rings every 10 minutes
  ctx.font = "11px Inter, sans-serif";
  for (const m of [10, 20, 30]) {
    const r = L.holdR + (m / MAX_MINUTES) * (L.R - L.holdR);
    ctx.strokeStyle = RING; ctx.lineWidth = 1;
    ctx.beginPath(); ctx.arc(L.cx, L.cy, r, 0, Math.PI * 2); ctx.stroke();
    ctx.fillStyle = RED; ctx.fillText(m + " min", L.cx + 4, L.cy - r + 13);
  }
  // holding ring
  ctx.setLineDash([4, 5]); ctx.strokeStyle = RING;
  ctx.beginPath(); ctx.arc(L.cx, L.cy, L.holdR, 0, Math.PI * 2); ctx.stroke();
  ctx.setLineDash([]);

  // approach centreline from the east
  ctx.setLineDash([6, 6]); ctx.strokeStyle = "#e3e3e8";
  ctx.beginPath(); ctx.moveTo(L.runway["30L"].x1, L.runway["30L"].y); ctx.lineTo(L.cx + L.holdR, L.runway["30L"].y); ctx.stroke();
  ctx.setLineDash([]);

  if (!state) { requestAnimationFrame(draw); return; }

  // runways
  for (const r of state.runways) {
    const g = L.runway[r.id];
    ctx.fillStyle = r.open ? "#3a3a40" : "#f7d4d9";
    ctx.fillRect(g.x2, g.y - 5, g.x1 - g.x2, 10);
    if (!r.open) {
      ctx.strokeStyle = RED; ctx.lineWidth = 2;
      for (let x = g.x2; x < g.x1; x += 14) { ctx.beginPath(); ctx.moveTo(x, g.y - 5); ctx.lineTo(x + 10, g.y + 5); ctx.stroke(); }
    } else {
      ctx.strokeStyle = "#fff"; ctx.setLineDash([8, 8]); ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(g.x2 + 6, g.y); ctx.lineTo(g.x1 - 6, g.y); ctx.stroke(); ctx.setLineDash([]);
    }
    ctx.fillStyle = r.open ? INK : RED;
    ctx.font = "bold 12px Inter, sans-serif";
    ctx.fillText(r.id + (r.open ? "" : "  CLOSED"), g.x1 + 8, g.y + 4);
  }

  // terminal and gates
  const span = L.rwLen * 1.1;
  ctx.fillStyle = "#fdecee"; ctx.strokeStyle = RING;
  ctx.fillRect(L.cx - span / 2 - 12, L.terminalY + 2, span + 24, 18);
  ctx.strokeRect(L.cx - span / 2 - 12, L.terminalY + 2, span + 24, 18);
  for (const g of state.gates) {
    const p = gatePos(L, g.id);
    ctx.fillStyle = g.occupant ? RED : "#fff";
    ctx.strokeStyle = g.remote ? MUTED : RED;
    ctx.beginPath(); ctx.rect(p.x - 3, p.y - 3, 6, 6); ctx.fill(); ctx.stroke();
  }
  ctx.fillStyle = RED; ctx.font = "11px Inter, sans-serif";
  ctx.fillText("Terminal · gates A (large) · B (medium) · C (small) · R (remote)", L.cx - span / 2 - 10, L.terminalY + 36);

  // aircraft
  const t = simTime();
  hits.length = 0;
  const depOrder = state.departureQueue;
  const holdOrder = state.arrivalQueue;
  const recentDeps = state.finished.filter(f => f.status === "DEPARTED" && t - f.finishedAt < 14);
  for (const f of state.flights.concat(recentDeps)) {
    const target = positionOf(f, t, L, Math.max(0, depOrder.indexOf(f.callsign)), Math.max(0, holdOrder.indexOf(f.callsign)));
    if (!target) continue;
    const prev = drawn[f.callsign];
    const pos = prev && Math.hypot(prev.x - target.x, prev.y - target.y) < 120
      ? { x: prev.x + (target.x - prev.x) * 0.25, y: prev.y + (target.y - prev.y) * 0.25 }
      : target;
    drawn[f.callsign] = pos;
    drawAircraft(f, pos);
    hits.push({ callsign: f.callsign, x: pos.x, y: pos.y });
  }
  requestAnimationFrame(draw);
}

function drawAircraft(f, p) {
  const atGate = f.status === "AT_GATE";
  const onGround = atGate || f.status === "TAXIING_IN" || f.status === "READY_FOR_DEPARTURE";
  // priority colours only matter while the flight still needs the runway
  const stillUrgent = !["AT_GATE", "TAXIING_IN", "DEPARTED"].includes(f.status);
  const emergency = stillUrgent && f.priority === "EMERGENCY", low = stillUrgent && f.priority === "LOW_FUEL";
  const color = emergency ? RED : low ? AMBER : INK;
  const size = onGround ? 3 : f.wake === "SUPER" ? 6 : f.wake === "HEAVY" ? 5 : f.wake === "LIGHT" ? 3.5 : 4.5;

  if (emergency) {   // pulsing ring
    const pulse = 10 + (performance.now() / 60) % 14;
    ctx.strokeStyle = "rgba(200,16,46," + (1 - (pulse - 10) / 14) + ")"; ctx.lineWidth = 2;
    ctx.beginPath(); ctx.arc(p.x, p.y, pulse, 0, Math.PI * 2); ctx.stroke();
  }
  if (selected === f.callsign) {
    ctx.strokeStyle = RED; ctx.lineWidth = 2;
    ctx.beginPath(); ctx.arc(p.x, p.y, size + 6, 0, Math.PI * 2); ctx.stroke();
  }
  ctx.beginPath(); ctx.arc(p.x, p.y, size, 0, Math.PI * 2);
  if (f.kind === "DEPARTURE") { ctx.fillStyle = "#fff"; ctx.fill(); ctx.strokeStyle = color; ctx.lineWidth = 2; ctx.stroke(); }
  else { ctx.fillStyle = color; ctx.fill(); }

  if (!onGround || selected === f.callsign) {
    ctx.font = "bold 11px Inter, sans-serif"; ctx.fillStyle = color;
    ctx.fillText(f.callsign, p.x + size + 4, p.y - 2);
    ctx.font = "10px Inter, sans-serif"; ctx.fillStyle = MUTED;
    const extra = f.fuel != null && f.kind === "ARRIVAL" && f.status !== "LANDING" ? " · " + f.fuel + "m fuel" : "";
    ctx.fillText(f.model + extra, p.x + size + 4, p.y + 10);
  }
}

// ------------------------------------------------------------------ side panel
function render(s) {
  state = s; stateAt = performance.now();
  $("pauseBtn").textContent = s.paused ? "Resume" : "Pause";
  document.querySelectorAll("#speedBtns button").forEach(b => b.classList.toggle("on", Number(b.dataset.speed) === s.speed));
  $("summary").textContent = `${s.flights.length} active · ${s.stats.holding} holding · ${s.stats.landings} landed · ${s.stats.diversions} diverted`;

  const byCs = Object.fromEntries(s.flights.map(f => [f.callsign, f]));
  $("arrCount").textContent = s.arrivalQueue.length + " waiting";
  $("arrQueue").innerHTML = s.arrivalQueue.map((cs, i) => {
    const f = byCs[cs]; if (!f) return "";
    return `<li data-cs="${cs}" class="${selected === cs ? "sel" : ""}"><span class="pos">${i + 1}</span>
      <div><span class="cs">${esc(cs)}</span> ${priorityBadge(f.priority)}<div class="sub">${esc(f.model)} · from ${esc(f.airport)}</div></div>
      <div>${fuelBar(f.fuel)}</div></li>`;
  }).join("") || `<div class="empty">No aircraft holding</div>`;

  $("depCount").textContent = s.departureQueue.length + " waiting";
  $("depQueue").innerHTML = s.departureQueue.map((cs, i) => {
    const f = byCs[cs]; if (!f) return "";
    return `<li data-cs="${cs}" class="${selected === cs ? "sel" : ""}"><span class="pos">${i + 1}</span>
      <div><span class="cs">${esc(cs)}</span> ${priorityBadge(f.priority)}<div class="sub">${esc(f.model)} · to ${esc(f.airport)}</div></div>
      <div class="num muted">${Math.max(0, s.time - f.expectedAt)}m wait</div></li>`;
  }).join("") || `<div class="empty">No departures waiting</div>`;

  document.querySelectorAll(".queue li").forEach(li => li.onclick = () => { selected = li.dataset.cs; renderDetail(); });

  $("log").innerHTML = s.log.slice(0, 25).map(e =>
    `<li class="${e.level}"><span class="t">${clockText(e.time)}</span><span>${esc(e.message)}</span></li>`).join("");
  renderDetail();
}

function renderDetail() {
  const box = $("detail");
  const f = state && (state.flights.find(x => x.callsign === selected) || state.finished.find(x => x.callsign === selected));
  if (!f) { box.classList.add("hidden"); return; }
  box.classList.remove("hidden");
  const canMayday = (f.status === "APPROACHING" || f.status === "HOLDING" || f.status === "READY_FOR_DEPARTURE") && f.priority !== "EMERGENCY";
  box.innerHTML = `<div class="panel-head"><h2 class="mono" style="color:var(--red)">${esc(f.callsign)}</h2>${priorityBadge(f.priority)}</div>
    <div class="row"><span>Airline</span><span>${esc(f.airline)}</span></div>
    <div class="row"><span>Aircraft</span><span>${esc(f.model)} (${esc(f.category)}, ${esc(f.wake)} wake)</span></div>
    <div class="row"><span>${f.kind === "ARRIVAL" ? "From" : "To"}</span><span>${esc(f.airport)}</span></div>
    <div class="row"><span>Status</span><span><b>${esc(f.status.replaceAll("_", " "))}</b></span></div>
    ${f.fuel != null ? `<div class="row"><span>Fuel</span><span>${fuelBar(f.fuel)}</span></div>` : ""}
    ${f.runway ? `<div class="row"><span>Runway</span><span>${esc(f.runway)}</span></div>` : ""}
    ${f.gate ? `<div class="row"><span>Gate</span><span>${esc(f.gate)}</span></div>` : ""}
    <div class="actions" style="margin-top:10px">
      ${canMayday ? `<button id="maydayBtn">Declare MAYDAY</button>` : ""}
      <button class="ghost small" id="closeDetail">Close</button>
    </div>`;
  if ($("maydayBtn")) $("maydayBtn").onclick = () => post("events", { type: "MAYDAY", callsign: f.callsign }).catch(() => {});
  $("closeDetail").onclick = () => { selected = null; renderDetail(); };
}

// ------------------------------------------------------------------ interaction
canvas.addEventListener("click", (e) => {
  const r = canvas.getBoundingClientRect();
  const x = e.clientX - r.left, y = e.clientY - r.top;
  let best = null, bestD = 16;
  for (const h of hits) { const d = Math.hypot(h.x - x, h.y - y); if (d < bestD) { best = h; bestD = d; } }
  selected = best ? best.callsign : null;
  renderDetail();
});
$("pauseBtn").onclick = () => post("control", { action: state && state.paused ? "resume" : "pause" }).catch(() => {});
document.querySelectorAll("#speedBtns button").forEach(b => b.onclick = () => post("control", { speed: b.dataset.speed }).catch(() => {}));

connectLive(render);
requestAnimationFrame(draw);
