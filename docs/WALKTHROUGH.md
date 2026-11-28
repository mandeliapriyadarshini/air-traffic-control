# SkyControl: viva walkthrough

Read this together as a team. Every member should be able to explain all of it.

## 1. The idea in one paragraph

An airport has limited runways and gates, but more planes want them than can use them at once. SkyControl is the control tower: every simulated minute it decides **who lands or takes off next**, keeps **safe gaps** between aircraft, sends landed aircraft to **gates**, and reacts to **problems** (an emergency, a plane running out of fuel, a storm closing a runway). Two ways of deciding the order (policies) can be swapped live and compared.

## 2. Key terms

- **Holding**: circling near the airport, waiting for the runway. Burns fuel.
- **Wake turbulence**: big jets leave spinning air behind them. The aircraft behind must wait longer, especially if it is small. An A380 followed by a business jet needs **5 minutes**; two A320s need only **2**.
- **Turnaround**: time on the ground between landing and leaving again (unload, clean, refuel, board). 30 minutes for a business jet, up to 120 for a freighter.
- **Diversion**: a plane that can no longer wait (fuel at its 5-minute reserve) flies to another airport.
- **Policy**: the rule for ordering the queue (FCFS or Priority).

## 3. The life of one flight (the most likely viva question)

Take **EK512**, an A380 from London, 30 minutes out with 45 minutes of fuel:

1. **On radar** (`APPROACHING`). `ScheduleLoader` read it from `schedule.csv`; the clock thread added it at minute 1 with `engine.addArrival()`. Every minute `burnFuel()` takes away one minute of fuel.
2. **Reaches the airport** after 30 minutes. If the runway is busy it joins the arrival `PriorityQueue` (`HOLDING`).
3. **Low fuel.** When fuel drops below 20 minutes, `burnFuel()` raises its priority to `LOW_FUEL`, and the engine calls `scheduler.reposition()` so it moves up the queue.
4. **Cleared to land.** `RunwayScheduler.assign()` checks the runway is open, empty, and that the **wake gap** behind the previous aircraft has passed (`runway.isFreeFor()`). The A380 occupies the runway for 3 minutes (`Widebody.getRunwayMinutes()`).
5. **Taxi** for 3 minutes, then `GateManager.assign()` finds the smallest free gate that fits: an A380 needs `LARGE`, so an A gate, or a remote R stand if all are full. If even those are full, it throws `GateUnavailableException` and the plane waits on the taxiway; the engine retries every minute.
6. **Turnaround**: 90 minutes for a widebody. Then `Flight.departureFrom()` creates **EK513** back to London, the gate is released, and EK513 joins the departure queue.
7. **Take-off** on the departures runway, and it's gone (`DEPARTED`).

**If fuel runs out first:** at 5 minutes, `burnFuel()` throws `InsufficientFuelException`. The engine catches it and **diverts** the flight, removing it from the queue and counting a diversion.

## 4. One tick of the clock (`SimulationEngine.tick()`)

Every simulated minute, in this order:

1. Reopen runways whose storm closure has ended.
2. Aircraft finished on a runway: arrivals start taxiing, departures are gone.
3. Taxiing arrivals that reached the apron get a gate.
4. Finished turnarounds become departures and join the queue.
5. Airborne arrivals burn fuel (raise priority, or divert).
6. Arrivals that reached the airport join the landing queue.
7. **Auto mode:** every free runway gets its next flight from the scheduler.
   **Manual mode:** nothing is cleared; the flights wait until the controller clears them.

(Step 0 runs first: filed flight plans whose aircraft is now 25 minutes away appear on radar.)

## 5. The scheduler and the two policies

`RunwayScheduler` keeps two `PriorityQueue<Flight>` objects, one for arrivals and one for departures. A `PriorityQueue` always keeps the "smallest" element at the front, and **the policy decides what smallest means** because the policy is the queue's `Comparator`:

```java
public interface SchedulingPolicy extends Comparator<Flight> { ... }
arrivals = new PriorityQueue<>(policy);
```

- **FcfsPolicy**: compares `queuedAt` (who joined first).
- **PriorityPolicy**: EMERGENCY first, then LOW_FUEL, then the least fuel, then `queuedAt`.

**Swapping policy live** (`setPolicy`) builds new queues with the new comparator and copies the flights in, so they are re-sorted immediately. The scheduler's code never changes: that's the **strategy pattern**.

**Runway roles:** with both runways open, 30L prefers arrivals and 30R prefers departures (each serves the other queue when its own is empty). With one runway closed, the remaining one serves arrivals first, because airborne planes are burning fuel. An EMERGENCY may use whichever runway frees first.

**Trap questions:**
- *"Does a PriorityQueue re-sort when an object inside it changes?"* No. It only places an element when it is added. That's why `reposition()` removes the flight and adds it back after its priority or fuel changes.
- *"Is a PriorityQueue sorted when you loop over it?"* No, only the head is guaranteed. The screens get a sorted copy from `arrivalOrder()`.

## 6. Wake turbulence separation

`WakeCategory` is an enum with a 4×4 table of minimum gaps:

| leader ↓ / follower → | LIGHT | MEDIUM | HEAVY | SUPER |
|---|---|---|---|---|
| LIGHT | 2 | 2 | 2 | 2 |
| MEDIUM | 3 | 2 | 2 | 2 |
| HEAVY | 4 | 3 | 2 | 2 |
| SUPER | 5 | 4 | 3 | 2 |

`Runway` remembers when the last aircraft started and its wake category. `earliestStartFor(follower)` returns the later of "runway is empty" and "last start + gap", so a small jet behind an A380 waits.

## 7. Where each OOP concept is (point to these in the demo)

| Concept | Class | One-line explanation |
|---|---|---|
| Abstract class + inheritance | `Aircraft` → `Narrowbody`, `Widebody`, `Cargo`, `BusinessJet` | shared field (model) in the parent, 5 abstract methods each child answers |
| Polymorphism | `aircraft.getRunwayMinutes()`, `getGateSize()`, `getWakeCategory()` | the scheduler and gate manager never ask "which type is this?" |
| Interface (strategy) | `SchedulingPolicy` | swap the ordering rule without touching the scheduler |
| Interface (observer) | `FlightListener` | the engine notifies `StorageListener` (database) without knowing it exists |
| Interface | `SimEvent` | each dashboard button is a different event class with `apply()` |
| Interface | `Storage` | `SqliteStorage` or `InMemoryStorage`, chosen in one line in `Main` |
| Factory | `AircraftFactory`, `PolicyFactory` | turns "A380" or "FCFS" into the right object |
| Custom exceptions | `InsufficientFuelException` | thrown by `burnFuel()`, caught by the engine, which diverts the flight |
| | `GateUnavailableException` | no gate, so the plane waits and we retry next minute |
| | `RunwayClosedException` | using a closed runway is refused |
| | `InvalidFlightPlanException` | bad CSV row, unknown aircraft, duplicate callsign, not enough fuel |
| Collections | `PriorityQueue`, `HashMap`, `LinkedHashMap`, `ArrayDeque` | queues, flights by callsign, the log |
| Multithreading | `SimulationClock`, `TrafficThread`, `LiveFeed` | three background threads; every engine method is `synchronized`; `volatile` flags for pause and speed |
| File handling | `ScheduleLoader` (read, `StringTokenizer`), `CsvExporter` (write) | |
| JDBC | `SqliteStorage` | tables `flights`, `runway_log`, `events`; `PreparedStatement` |
| Enums | `FlightStatus`, `Priority`, `WakeCategory`, `GateSize` | `WakeCategory` even holds the separation table |

## 8. Threads

1. **simulation-clock**: sleeps `1000 / speed` ms, then `engine.tick()`, and releases scheduled flights at their minute.
2. **traffic-generator**: each simulated minute, with probability `rate / 60`, adds a random arrival.
3. **live-feed**: twice a second sends the whole airport picture to every open browser.
4. **HTTP worker threads**: handle button clicks (MAYDAY, storm, policy change).

They all touch the same engine, so every public engine method is `synchronized`: only one thread changes the airport at a time. Without it, the clock could be moving a flight to a runway while a MAYDAY click re-sorts the same queue.

## 9. The experiment (for the report's results section)

`PolicyExperiment` runs the simulation **twice, as fast as possible, with no threads**: once with each policy. The same seed makes the same flights appear at the same minutes. Both runs get a one-hour storm on 30L from minute 60 and one MAYDAY at minute 75.

Result at 30 arrivals/hour for 4 hours (seed 7):

| | FCFS | PRIORITY |
|---|---|---|
| Diversions | 11 | **8** |
| Avg arrival delay | **13.6 min** | 15.5 min |
| MAYDAY waited | 7 min | **1 min** |

**Interpretation:** Priority saves aircraft that are short of fuel by letting them jump ahead, so fewer divert and the emergency lands almost at once. The planes that get overtaken wait a little longer, so average delay rises slightly. Safety improves at a small cost in punctuality, which is why real controllers prioritise this way.

## 9b. Stage 8: the user as the controller

**Manual mode.** `SimulationEngine` has a `ControlMode` (AUTO or MANUAL). In MANUAL, step 7 of the tick is skipped and the user calls `clearFlight(callsign, runway)`. It checks, in order:
1. the flight is actually waiting in a queue (not still approaching or already parked)
2. the runway is open (`RunwayClosedException`)
3. nobody is on the runway
4. the wake gap behind the last aircraft has passed. If not, it throws `WakeSeparationException`, which carries `safeAt`, so the message can say "safe at 18:26"

Checks 3 and 4 are *unsafe* clearances: the `Scoreboard` takes off 15 points. This is the same `Runway.earliestStartFor()` the automatic scheduler uses, so manual and auto follow the same safety rule.

**Score.** `Scoreboard` only counts in manual mode: +10 on-time landing (≤ 15 min late), +5 on-time take-off, −15 unsafe clearance, −40 diversion. It keeps the last 12 changes for the Operations page.

**Flight details window.** One window in `common.js`, used by all three pages. Each button is enabled only when the engine would allow it (for example, "Divert" only for arrivals still in the air), and the engine checks again anyway, so a stale button can never break the rules.
- *Send to back*: each queued flight has a **queue ticket**. Both policies sort by ticket after priority, so taking a new ticket moves the flight behind everyone of the same priority (a MAYDAY still goes first).
- *Move gate*: `Gate.moveOccupantTo()` moves the aircraft **and its turnaround timer**; the new gate must be free and big enough.

**Flight plans.** `FlightPlanValidator` reads the form and collects **every** mistake into a map (box name → message), then throws one `FlightPlanException`. So the user sees all the red boxes at once instead of fixing them one by one. It checks: flight-number format (regex), HH:MM format, time not in the past, enough fuel, return number different and unused, and departure after `landing + taxi + turnaround` for that aircraft. The plan is stored in the engine and released 25 minutes before its arrival; when the turnaround ends, the aircraft leaves under the **filed** return number and destination, and waits at the gate until its filed time.

**Open schedule.** `ScheduleLoader.parseStrict()` checks the whole file **before** touching the run. Any bad line → `ScheduleFileException` listing every bad line, and nothing changes. If the file is good: export the current run as a report, `engine.reset()`, and give the clock the new schedule.

## 10. Likely viva questions

- **Why does a refused clearance throw an exception instead of returning false?** The caller must deal with it (show the reason), and the exception carries extra data (`safeAt`). It is an expected problem, so it is a checked `SkyControlException`.
- **Why check the flight plan on the server if the browser already checks it?** Anyone can send a request without the form. The browser checks are for convenience; the Java validator is the real rule (and it also knows things the browser doesn't, like flight numbers already in use).
- **Why is a broken schedule file rejected completely?** Loading half a file would leave a run nobody planned. All-or-nothing keeps the airport in a known state.

- **Why is `Aircraft` abstract?** There is no "generic aircraft": every real one is a specific type with its own runway time, gate size and turnaround.
- **Abstract class or interface?** `Aircraft` shares a field (model), so it's abstract. `SchedulingPolicy` has no shared state, only behaviour, so it's an interface.
- **Why is `InsufficientFuelException` checked?** Running low on fuel is an expected situation the caller must handle (by diverting), not a programming error.
- **What if two threads change the queue at once?** They can't: `synchronized` lets one in at a time.
- **How do the screens update?** Server-Sent Events: the browser keeps `/api/stream` open and the server writes the state into it every 500 ms.
- **How would you add a new aircraft type?** Write one class extending `Aircraft` and add one line to `AircraftFactory`. Nothing else changes.
- **How would you add a new policy, like "biggest aircraft first"?** Write one class implementing `SchedulingPolicy`. Nothing else changes.

## 11. Future work (for the report)

- A third policy (e.g. minimise total passenger delay, weighting big aircraft)
- Taxiway routing and ground conflicts
- Realistic weather affecting separation
- Real flight data import from a public schedule
- Multi-airport network where diversions land at a second simulated airport
