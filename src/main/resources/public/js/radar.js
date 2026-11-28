// Radar screen: draws the airport and every aircraft on a canvas, 60 times a second.
// Positions are worked out from each flight's status and times sent by the Java engine.

const canvas = $("radar");
const ctx = canvas.getContext("2d");
let state = null;            // latest picture from the server
let stateAt = 0;             // when it arrived (to animate smoothly between updates)
let selected = null;         // callsign whose details window is open (ringed on the radar)
const drawn = {};            // callsign -> {x, y} last drawn position (for smoothing)
const hits = [];             // clickable aircraft positions for this frame
const gateHits = [];         // clickable gate positions for this frame

const RED = "#d6182c", BLUE = "#1d4ed8", NAVY = "#0b2559", AMBER = "#c96a00", RING = "#c9d7fb", MUTED = "#8b91a5";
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
    ctx.fillStyle = BLUE; ctx.fillText(m + " min", L.cx + 4, L.cy - r + 13);
  }
  // holding ring
  ctx.setLineDash([4, 5]); ctx.strokeStyle = RING;
  ctx.beginPath(); ctx.arc(L.cx, L.cy, L.holdR, 0, Math.PI * 2); ctx.stroke();
  ctx.setLineDash([]);

  // approach centreline from the east
  ctx.setLineDash([6, 6]); ctx.strokeStyle = "#dfe5f5";
  ctx.beginPath(); ctx.moveTo(L.runway["30L"].x1, L.runway["30L"].y); ctx.lineTo(L.cx + L.holdR, L.runway["30L"].y); ctx.stroke();
  ctx.setLineDash([]);

  if (!state) { requestAnimationFrame(draw); return; }

  // runways
  for (const r of state.runways) {
    const g = L.runway[r.id];
    ctx.fillStyle = r.open ? NAVY : "#f9d3d8";
    ctx.fillRect(g.x2, g.y - 5, g.x1 - g.x2, 10);
    if (!r.open) {
      ctx.strokeStyle = RED; ctx.lineWidth = 2;
      for (let x = g.x2; x < g.x1; x += 14) { ctx.beginPath(); ctx.moveTo(x, g.y - 5); ctx.lineTo(x + 10, g.y + 5); ctx.stroke(); }
    } else {
      ctx.strokeStyle = "#fff"; ctx.setLineDash([8, 8]); ctx.lineWidth = 1;
      ctx.beginPath(); ctx.moveTo(g.x2 + 6, g.y); ctx.lineTo(g.x1 - 6, g.y); ctx.stroke(); ctx.setLineDash([]);
    }
    ctx.fillStyle = r.open ? NAVY : RED;
    ctx.font = "bold 12px Inter, sans-serif";
    ctx.fillText(r.id + (r.open ? "" : "  CLOSED"), g.x1 + 8, g.y + 4);
  }

  // terminal and gates
  const span = L.rwLen * 1.1;
  ctx.fillStyle = "#eaf0ff"; ctx.strokeStyle = RING;
  ctx.fillRect(L.cx - span / 2 - 12, L.terminalY + 2, span + 24, 18);
  ctx.strokeRect(L.cx - span / 2 - 12, L.terminalY + 2, span + 24, 18);
  gateHits.length = 0;
  for (const g of state.gates) {
    const p = gatePos(L, g.id);
    const sel = g.occupant && g.occupant === selected;
    ctx.fillStyle = sel ? RED : g.occupant ? BLUE : "#fff";
    ctx.strokeStyle = sel ? RED : g.remote ? MUTED : BLUE;
    ctx.beginPath(); ctx.rect(p.x - 3.5, p.y - 3.5, 7, 7); ctx.fill(); ctx.stroke();
    if (g.occupant) gateHits.push({ callsign: g.occupant, x: p.x, y: p.y });
  }
  ctx.fillStyle = NAVY; ctx.font = "11px Inter, sans-serif";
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
  const color = emergency ? RED : low ? AMBER : f.kind === "DEPARTURE" ? NAVY : BLUE;
  const size = onGround ? 3 : f.wake === "SUPER" ? 6 : f.wake === "HEAVY" ? 5 : f.wake === "LIGHT" ? 3.5 : 4.5;

  if (emergency) {   // pulsing ring
    const pulse = 10 + (performance.now() / 60) % 14;
    ctx.strokeStyle = "rgba(214,24,44," + (1 - (pulse - 10) / 14) + ")"; ctx.lineWidth = 2;
    ctx.strokeRect(p.x - pulse, p.y - pulse, pulse * 2, pulse * 2);
  }
  if (selected === f.callsign) {
    ctx.strokeStyle = RED; ctx.lineWidth = 2;
    ctx.strokeRect(p.x - size - 6, p.y - size - 6, (size + 6) * 2, (size + 6) * 2);
  }
  ctx.beginPath(); ctx.rect(p.x - size, p.y - size, size * 2, size * 2);   // square blips, like an old radar screen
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
const lastHtml = {};
function setHtml(id, html) {        // only redraw a list when it changed, so buttons stay clickable
  if (lastHtml[id] !== html) { $(id).innerHTML = html; lastHtml[id] = html; wireClearButtons($(id)); }
}

function render(s) {
  state = s; stateAt = performance.now();
  if (!$("flightModal")) selected = null;
  $("pauseBtn").textContent = s.paused ? "Resume" : "Pause";
  document.querySelectorAll("#speedBtns button").forEach(b => b.classList.toggle("on", Number(b.dataset.speed) === s.speed));
  $("summary").textContent = `${s.flights.length} active · ${s.stats.holding} holding · ${s.stats.landings} landed · ${s.stats.diversions} diverted`;
  $("manualBanner").classList.toggle("hidden", s.mode !== "MANUAL");

  const byCs = Object.fromEntries(s.flights.map(f => [f.callsign, f]));
  $("arrCount").textContent = s.arrivalQueue.length + " waiting";
  setHtml("arrQueue", s.arrivalQueue.map((cs, i) => {
    const f = byCs[cs]; if (!f) return "";
    return `<li data-cs="${cs}"><span class="pos">${i + 1}</span>
      <div><span class="cs">${esc(cs)}</span> ${priorityBadge(f.priority)}<div class="sub">${esc(f.model)} · ${esc(f.wake.toLowerCase())} · from ${esc(f.airport)}</div></div>
      <div class="right">${fuelBar(f.fuel)}${quickClearButtons(s, f)}</div></li>`;
  }).join("") || `<div class="empty">No aircraft holding</div>`);

  $("depCount").textContent = s.departureQueue.length + " waiting";
  setHtml("depQueue", s.departureQueue.map((cs, i) => {
    const f = byCs[cs]; if (!f) return "";
    return `<li data-cs="${cs}"><span class="pos">${i + 1}</span>
      <div><span class="cs">${esc(cs)}</span> ${priorityBadge(f.priority)}<div class="sub">${esc(f.model)} · ${esc(f.wake.toLowerCase())} · to ${esc(f.airport)}</div></div>
      <div class="right"><span class="num muted">${Math.max(0, s.time - f.expectedAt)}m wait</span>${quickClearButtons(s, f)}</div></li>`;
  }).join("") || `<div class="empty">No departures waiting</div>`);

  setHtml("log", s.log.slice(0, 25).map(e =>
    `<li class="${e.level}"><span class="t">${clockText(e.time)}</span><span>${esc(e.message)}</span></li>`).join(""));
}

// ------------------------------------------------------------------ interaction
for (const id of ["arrQueue", "depQueue"]) {
  $(id).addEventListener("click", (e) => {
    if (e.target.closest("button")) return;
    const li = e.target.closest("li[data-cs]");
    if (li) { selected = li.dataset.cs; openFlight(li.dataset.cs); }
  });
}
canvas.addEventListener("click", (e) => {
  const r = canvas.getBoundingClientRect();
  const x = e.clientX - r.left, y = e.clientY - r.top;
  let best = null, bestD = 16;
  for (const h of hits) { const d = Math.hypot(h.x - x, h.y - y); if (d < bestD) { best = h; bestD = d; } }
  if (!best) for (const g of gateHits) { const d = Math.hypot(g.x - x, g.y - y); if (d < 9 && d < bestD) { best = g; bestD = d; } }
  if (best) { selected = best.callsign; openFlight(best.callsign); }
});
$("pauseBtn").onclick = () => post("control", { action: state && state.paused ? "resume" : "pause" }).catch(() => {});
document.querySelectorAll("#speedBtns button").forEach(b => b.onclick = () => post("control", { speed: b.dataset.speed }).catch(() => {}));

connectLive(render);
requestAnimationFrame(draw);
