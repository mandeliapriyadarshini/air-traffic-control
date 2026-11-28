// Arrivals & Departures boards: what a real airport screen shows, plus search and filters.
// Double-click any row to open the flight details window.

const AIR = ["APPROACHING", "HOLDING", "LANDING", "TAKING_OFF"];
const GROUND = ["TAXIING_IN", "AT_GATE", "READY_FOR_DEPARTURE"];

/** Turns an engine status into the words and colour a real airport board would show. */
function arrivalStatus(f) {
  if (f.scheduled) return ["Scheduled", "grey"];
  switch (f.status) {
    case "APPROACHING": return ["Expected " + clockText(f.expectedAt), "grey"];
    case "HOLDING": return [f.priority === "EMERGENCY" ? "EMERGENCY" : SC.state.mode === "MANUAL" ? "Holding · needs clearance" : "Delayed · holding", f.priority === "NORMAL" ? "amber" : "red"];
    case "LANDING": return ["Landing", "blue"];
    case "TAXIING_IN": return ["Landed " + clockText(f.runwayStart), "blue"];
    case "AT_GATE": return [f.finishedAt >= 0 ? "Arrived" : "At gate", "blue"];
    case "DIVERTED": return ["Diverted", "red"];
    default: return [f.status, "grey"];
  }
}
function departureStatus(f) {
  if (f.scheduled) return ["Scheduled", "grey"];
  switch (f.status) {
    case "READY_FOR_DEPARTURE": return [f.priority === "EMERGENCY" ? "EMERGENCY" : SC.state.mode === "MANUAL" ? "Ready · needs clearance" : "Waiting for runway", f.priority === "EMERGENCY" ? "red" : "amber"];
    case "TAKING_OFF": return ["Taking off", "blue"];
    case "DEPARTED": return ["Departed " + clockText(f.runwayStart), "grey"];
    default: return [f.status, "grey"];
  }
}

const isFinished = (f) => !f.scheduled && (f.finishedAt >= 0 || f.status === "DEPARTED" || f.status === "DIVERTED");
const delayOf = (f, now) => f.scheduled ? 0 : Math.max(0, (f.runwayStart >= 0 ? f.runwayStart : now) - f.expectedAt);

/** The five filters from the drop-down. */
function passesFilter(f, filter, now) {
  switch (filter) {
    case "active": return !isFinished(f);
    case "air": return !f.scheduled && AIR.includes(f.status);
    case "ground": return !f.scheduled && GROUND.includes(f.status) && f.finishedAt < 0;
    case "finished": return isFinished(f);
    case "problems": return !f.scheduled && (f.status === "DIVERTED"
      || (!isFinished(f) && (f.priority !== "NORMAL" || delayOf(f, now) > 15)));
    default: return true;
  }
}

function matches(f, q) {
  if (!q) return true;
  return [f.callsign, f.airline, f.airport, f.model].some(v => String(v || "").toLowerCase().includes(q));
}

function highlight(text, q) {
  const t = esc(text);
  if (!q) return t;
  const i = String(text).toLowerCase().indexOf(q);
  if (i < 0) return t;
  return esc(text.slice(0, i)) + "<mark>" + esc(text.slice(i, i + q.length)) + "</mark>" + esc(text.slice(i + q.length));
}

function row(f, statusFn, q) {
  const [text, cls] = statusFn(f);
  const time = f.expectedAt;
  return `<tr data-cs="${esc(f.callsign)}" title="Double-click for details"><td class="num">${clockText(time)}</td>
    <td class="flt">${highlight(f.callsign, q)}${f.priority && f.priority !== "NORMAL" && !isFinished(f) ? " " + priorityBadge(f.priority) : ""}</td>
    <td>${highlight(f.airport, q)}<div class="muted" style="font-size:11px">${highlight(f.airline, q)}</div></td><td>${highlight(f.model, q)}</td>
    <td class="st ${cls}">${esc(text)}</td><td class="num">${esc(f.gate || "–")}</td></tr>`;
}

/** Filed flight plans appear on the boards as "Scheduled" before they reach the radar. */
function scheduledRows(s) {
  const arr = [], dep = [];
  for (const p of s.planned) {
    arr.push({ scheduled: true, callsign: p.callsign, airline: p.airline, airport: p.origin, model: p.model, kind: "ARRIVAL", expectedAt: p.arrivalAt, finishedAt: -1, runwayStart: -1 });
    dep.push({ scheduled: true, callsign: p.returnCallsign, airline: p.airline, airport: p.destination, model: p.model, kind: "DEPARTURE", expectedAt: p.departureAt, finishedAt: -1, runwayStart: -1 });
  }
  // the planned return of a filed flight that is already on radar
  for (const f of s.flights) {
    if (f.kind === "ARRIVAL" && f.returnCallsign && !s.flights.some(x => x.callsign === f.returnCallsign)) {
      dep.push({ scheduled: true, callsign: f.returnCallsign, airline: f.airline, airport: f.returnTo, model: f.model, kind: "DEPARTURE", expectedAt: f.plannedDeparture, finishedAt: -1, runwayStart: -1 });
    }
  }
  return { arr, dep };
}

const lastHtml = {};

function fill(tbodyId, countId, list, statusFn, q, filter, now, emptyText) {
  let shown = list.filter(f => matches(f, q) && passesFilter(f, filter, now));
  const total = shown.length;
  if (!q && filter === "all") {
    // default view: what matters now, recent history and everything still to come
    shown = shown.filter(f => !isFinished(f) || now - f.finishedAt < 40).slice(-18);
  } else {
    shown = shown.slice(-60);
  }
  $(countId).textContent = (q || filter !== "all") ? `${total} match${total === 1 ? "" : "es"}` : `${shown.length} shown`;
  const html = shown.map(f => row(f, statusFn, q)).join("")
    || `<tr><td colspan="6" class="empty">${q || filter !== "all" ? "No flights match" : emptyText}</td></tr>`;
  // only touch the table when something changed, so rows stay put under the mouse
  if (lastHtml[tbodyId] !== html) { $(tbodyId).innerHTML = html; lastHtml[tbodyId] = html; }
}

function render(s) {
  const all = s.flights.concat(s.finished);
  const sched = scheduledRows(s);
  const arrivals = all.filter(f => f.kind === "ARRIVAL").concat(sched.arr).sort((a, b) => a.expectedAt - b.expectedAt);
  const departures = all.filter(f => f.kind === "DEPARTURE").concat(sched.dep).sort((a, b) => a.expectedAt - b.expectedAt);
  fill("arrivals", "arrCount", arrivals, arrivalStatus, $("arrSearch").value.trim().toLowerCase(), $("arrFilter").value, s.time, "No arrivals yet");
  fill("departures", "depCount", departures, departureStatus, $("depSearch").value.trim().toLowerCase(), $("depFilter").value, s.time,
    "First departures appear after aircraft turn around (30-120 min)");
}

for (const id of ["arrSearch", "arrFilter", "depSearch", "depFilter"]) {
  $(id).addEventListener("input", () => SC.state && render(SC.state));
}
// Double-click opens the details window. Two quick presses on the same flight also count,
// in case the row was redrawn between the two clicks.
let lastPress = { cs: null, at: 0 };
for (const id of ["arrivals", "departures"]) {
  $(id).addEventListener("mousedown", (e) => {
    const tr = e.target.closest("tr[data-cs]");
    if (!tr) return;
    const now = performance.now();
    if (lastPress.cs === tr.dataset.cs && now - lastPress.at < 450) {
      e.preventDefault();
      openFlight(tr.dataset.cs);
      lastPress = { cs: null, at: 0 };
    } else {
      lastPress = { cs: tr.dataset.cs, at: now };
    }
  });
}
connectLive(render);
