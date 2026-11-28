# SkyControl ✈ Air Traffic Control & Airport Operations Simulator

An Object Oriented Programming course project in Java.

SkyControl simulates a busy two-runway hub airport on a sped-up clock (**1 second = 1 simulated minute**). Flights appear on radar, wait their turn, land, park at gates, turn around and take off again. The program is the **control tower**: it decides who uses each runway next, keeps safe gaps between aircraft, assigns gates, and reacts live to emergencies, low fuel and runway closures.

![Radar](docs/screenshots/radar.png)

## Stage 8: you run the airport

- **Manual control mode**: switch **Mode → Manual** in the top bar. Nothing lands or takes off until you select a flight and press **Clear on 30L** or **Clear on 30R** (in the queues on the Radar, under each runway on Operations, or in the flight details window). Clearing a plane too soon behind a heavy jet is **refused** with a message saying when it becomes safe.
- **Score** in the top bar: **+10** on-time landing, **+5** on-time take-off, **−15** unsafe clearance, **−40** diversion.
- **Flight details window**: double-click a flight on a board, click a plane on the radar, or click a parked aircraft on a gate. From there: clear it, send it to the back of the queue, declare MAYDAY, divert it, or move it to another gate. Buttons only work when the action makes sense for that flight.
- **File a flight plan** (**+ Flight plan**): add your own flight and its return flight. Mistakes show in red: wrong time format, bad flight number, a time in the past, not enough fuel, or a departure before the turnaround is done.
- **Open schedule / Export report** with normal file pickers. Opening a schedule saves the current run as a report and starts a new one. A broken file shows every bad line and the current run keeps going.
- **Search and filter** on each board (flight, airline, airport, aircraft) with filters: Active, In the air, On the ground, Finished, Problems.
- New **red, blue and white** look.

| Manual control | Flight details | File a flight plan |
|---|---|---|
| ![Manual](docs/screenshots/manual.png) | ![Details](docs/screenshots/flight-details.png) | ![Plan](docs/screenshots/flight-plan.png) |

## Features

- **Live radar**: aircraft approaching, circling in holding stacks, landing, taxiing and departing; emergencies pulse red, low fuel shows amber
- **Arrivals & departures board** like a real airport display (works on phones)
- **Operations dashboard**: delays, on-time %, diversions, runway usage, gate map, and buttons to trigger events
- **Runway scheduler** built on a priority queue, with **real wake-turbulence separation** (a light jet must wait 5 minutes behind an A380)
- **Two scheduling policies, swappable live**: first-come-first-served, or priority (emergency → low fuel → queue order)
- **Fuel model**: aircraft burn fuel while holding, are raised to LOW FUEL below 20 minutes, and are **diverted** at their 5-minute reserve
- **Gates**: smallest suitable terminal gate first, remote stands when full; turnaround of 30–120 minutes depending on aircraft type, after which the aircraft becomes a new departure (EK512 → EK513)
- **Events**: MAYDAY, storm closing a runway, traffic surge, adding your own flight
- **Policy experiment**: runs both policies on identical traffic and compares delays and diversions
- Everything saved to **SQLite**; flight reports and experiment results export to **CSV**

## How to run

**Requirements:** JDK 17 or newer and Maven (IntelliJ includes it; in VS Code install the *Extension Pack for Java*).

```bash
mvn package
java -jar target/skycontrol.jar
```

Then open **http://localhost:8080**.

Or in **VS Code / IntelliJ**: open the folder, open `src/main/java/com/skycontrol/Main.java`, and press **Run** (Ctrl+F5 in VS Code).

| Command | What it does |
|---|---|
| `mvn test` | runs the 57 unit tests |
| `java -cp target/classes com.skycontrol.sim.PolicyExperiment` | prints the policy comparison in the terminal |
| `PORT=9090 java -jar target/skycontrol.jar` | runs on another port |

**Manual-mode demo:** press **Manual**, then clear the first plane in the landing queue on 30L. Immediately try to clear a business jet on 30L too: the tower refuses ("too close behind the SUPER aircraft… safe at 18:26") and the score drops by 15. Wait for the time shown and clear it again.

**Demo tip:** open the radar on the laptop and the arrivals board on a phone (same Wi-Fi, `http://<laptop-IP>:8080/board.html`). On the Operations page, close runway 30L with a storm, press *+10 arrivals*, then declare a MAYDAY and watch that flight jump the queue on the radar.

## Policy experiment result (seed 7, 30 arrivals/hour, 4 hours, storm + MAYDAY)

| Policy | Landed | Diverted | Avg arrival delay | MAYDAY waited |
|---|---|---|---|---|
| FCFS | 86 | **11** | 13.6 min | 7 min |
| PRIORITY | 86 | **8** | 15.5 min | 1 min |

Priority scheduling **prevented 3 diversions** and landed the emergency **6 minutes sooner**, at the cost of about 2 extra minutes of average delay. It trades a little speed for safety, which is exactly the trade-off real air traffic control makes.

## Project structure

```
src/main/java/com/skycontrol/
├── Main.java              starts and wires every module
├── model/                 Aircraft (abstract) → Narrowbody, Widebody, Cargo, BusinessJet;
│                          AircraftFactory, Flight, Runway, Gate; enums WakeCategory,
│                          FlightStatus, FlightKind, Priority, GateSize
├── policy/                SchedulingPolicy (interface) → FcfsPolicy, PriorityPolicy; PolicyFactory
├── engine/                SimulationEngine (the tower), RunwayScheduler, GateManager,
│                          FlightListener (interface), Statistics, LogEntry,
│                          Scoreboard, FlightPlan (record), FlightPlanValidator
├── event/                 SimEvent (interface) → MaydayEvent, RunwayClosureEvent,
│                          RunwayReopenEvent, TrafficSurgeEvent
├── exceptions/            SkyControlException → RunwayClosed, GateUnavailable,
│                          InsufficientFuel, InvalidFlightPlan → FlightPlanException,
│                          WakeSeparation, ScheduleFile; DataAccessException
├── sim/                   SimulationClock + TrafficThread (threads), TrafficGenerator,
│                          PolicyExperiment, SimTime (clock times)
├── data/                  Storage (interface) → SqliteStorage, InMemoryStorage;
│                          StorageListener, ScheduleLoader, CsvExporter
├── web/                   WebServer, ApiHandler, LiveFeed (Server-Sent Events), static files
└── util/                  Json, JsonSerializable
src/main/resources/public/ index.html (radar), board.html, dashboard.html, css/, js/
                           (common.js holds the top bar and the three windows)
src/test/java/             SkyControlTest (23 tests), ControllerFeaturesTest (34 tests)
data/schedule.csv          planned arrivals (edit to change the evening's traffic)
docs/WALKTHROUGH.md        plain-English explanation for the viva
```

## OOP concepts used

| Concept | Where |
|---|---|
| Classes, objects, encapsulation | every model class: private fields, public getters |
| Inheritance | `Aircraft` → 4 types; exception hierarchy under `SkyControlException` |
| Abstract classes | `Aircraft` (5 abstract methods) |
| Polymorphism | each aircraft type gives its own runway time, gate size, turnaround and wake category, so the scheduler never checks types |
| Interfaces | `SchedulingPolicy`, `FlightListener` (observer), `SimEvent`, `Storage`, `JsonSerializable` |
| Design patterns | strategy (policies), observer (listeners), factory (aircraft, policies) |
| Custom exceptions | `RunwayClosedException`, `GateUnavailableException`, `InsufficientFuelException` (forces a diversion), `InvalidFlightPlanException` → `FlightPlanException` (one message per form box), `WakeSeparationException` (carries the safe time), `ScheduleFileException` (lists bad lines) |
| Collections | `PriorityQueue` (runway queues), `HashMap`, `LinkedHashMap`, `ArrayDeque`, `ArrayList` |
| Multithreading | simulation clock thread, traffic generator thread, live-feed thread; `synchronized` engine; `volatile` flags |
| File handling | `ScheduleLoader` reads CSV with `BufferedReader` + `StringTokenizer`; `CsvExporter` writes reports |
| JDBC | `SqliteStorage`: `flights`, `runway_log` and `events` tables, `PreparedStatement` |
| Enums, records, lambdas | `FlightStatus`, `Priority`, `WakeCategory` (with a separation table), `ControlMode`; `LogEntry`, `FlightPlan`, `Scoreboard.Change` records; `Predicate` lambda in the validator |
| Validation | `FlightPlanValidator` collects every mistake at once; the browser repeats the same rules so errors show in red while typing |

## Tech

Java 17 · Java's built-in HTTP server (no frameworks) · Server-Sent Events · SQLite via JDBC · HTML, CSS and JavaScript (canvas radar) · Maven · JUnit 4
