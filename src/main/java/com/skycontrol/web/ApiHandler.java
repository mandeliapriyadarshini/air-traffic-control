package com.skycontrol.web;

import com.skycontrol.data.CsvExporter;
import com.skycontrol.data.Storage;
import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.event.MaydayEvent;
import com.skycontrol.event.RunwayClosureEvent;
import com.skycontrol.event.RunwayReopenEvent;
import com.skycontrol.event.SimEvent;
import com.skycontrol.event.TrafficSurgeEvent;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.Flight;
import com.skycontrol.policy.PolicyFactory;
import com.skycontrol.sim.PolicyExperiment;
import com.skycontrol.sim.SimulationClock;
import com.skycontrol.sim.TrafficThread;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The JSON API used by the three screens. Every URL starting with /api/ arrives here.
 *
 *   GET  /api/state                         whole airport picture (same as the live feed)
 *   POST /api/control    action=pause|resume  /  speed=1|2|5|10  /  traffic=0-60
 *   POST /api/policy     name=FCFS|PRIORITY
 *   POST /api/events     type=MAYDAY&callsign=..  |  STORM&runway=..&minutes=..
 *                        |  REOPEN&runway=..  |  SURGE&count=..
 *   POST /api/flights    callsign, airline, model, origin, fuel, minutesOut   (add an arrival)
 *   GET  /api/models                        aircraft models the form can offer
 *   GET  /api/experiment?seed=7&minutes=240&rate=30
 *   GET  /api/export/flights   GET /api/export/experiment   (CSV downloads)
 */
public class ApiHandler implements HttpHandler {

    private final SimulationEngine engine;
    private final SimulationClock clock;
    private final TrafficThread traffic;
    private final LiveFeed liveFeed;
    private final Storage storage;
    private final CsvExporter exporter;
    private List<PolicyExperiment.Result> lastExperiment = List.of();

    public ApiHandler(SimulationEngine engine, SimulationClock clock, TrafficThread traffic,
                      LiveFeed liveFeed, Storage storage, CsvExporter exporter) {
        this.engine = engine;
        this.clock = clock;
        this.traffic = traffic;
        this.liveFeed = liveFeed;
        this.storage = storage;
        this.exporter = exporter;
    }

    @Override
    public void handle(HttpExchange ex) throws IOException {
        String route = ex.getRequestMethod() + " " + ex.getRequestURI().getPath();
        try {
            Map<String, String> p = HttpUtil.readParams(ex);
            switch (route) {
                case "GET /api/state" -> HttpUtil.send(ex, 200, "application/json; charset=utf-8",
                        liveFeed.buildMessage().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                case "POST /api/control" -> HttpUtil.sendJson(ex, 200, Map.of("message", control(p)));
                case "POST /api/policy" -> {
                    engine.setPolicy(PolicyFactory.byName(p.get("name")));
                    HttpUtil.sendJson(ex, 200, Map.of("message", "Policy set to " + engine.getPolicy().getName()));
                }
                case "POST /api/events" -> {
                    SimEvent event = buildEvent(p);
                    event.apply(engine);
                    HttpUtil.sendJson(ex, 200, Map.of("message", event.getName()));
                }
                case "POST /api/flights" -> HttpUtil.sendJson(ex, 200, Map.of("message", addFlight(p)));
                case "GET /api/models" -> HttpUtil.sendJson(ex, 200, AircraftFactory.knownModels());
                case "GET /api/experiment" -> HttpUtil.sendJson(ex, 200, experiment(p));
                case "GET /api/export/flights" -> {
                    List<Flight> all = new ArrayList<>(engine.getFinishedFlights());
                    all.addAll(engine.getActiveFlights());
                    download(ex, exporter.exportFlights(all, engine.getNow()));
                }
                case "GET /api/export/experiment" -> {
                    if (lastExperiment.isEmpty()) throw new SkyControlException("Run the experiment first.");
                    download(ex, exporter.exportExperiment(lastExperiment));
                }
                default -> HttpUtil.sendJson(ex, 404, Map.of("error", "No such API route: " + route));
            }
        } catch (SkyControlException | HttpUtil.BadRequestException | IllegalArgumentException e) {
            HttpUtil.sendJson(ex, 400, Map.of("error", e.getMessage()));
        } catch (Exception e) {
            e.printStackTrace();
            HttpUtil.sendJson(ex, 500, Map.of("error", "Server error: " + e.getMessage()));
        }
    }

    private String control(Map<String, String> p) throws HttpUtil.BadRequestException {
        if ("pause".equals(p.get("action"))) {
            clock.setPaused(true);
            return "Simulation paused";
        }
        if ("resume".equals(p.get("action"))) {
            clock.setPaused(false);
            return "Simulation running";
        }
        if (p.containsKey("speed")) {
            clock.setSpeed(HttpUtil.requireInt(p, "speed"));
            return "Speed " + clock.getSpeed() + "x";
        }
        if (p.containsKey("traffic")) {
            traffic.setArrivalsPerHour(HttpUtil.requireInt(p, "traffic"));
            return "Traffic set to " + traffic.getArrivalsPerHour() + " arrivals per hour";
        }
        throw new HttpUtil.BadRequestException("Nothing to change.");
    }

    /** Chooses which SimEvent class to create: each button becomes a different object. */
    private SimEvent buildEvent(Map<String, String> p) throws HttpUtil.BadRequestException {
        String type = HttpUtil.require(p, "type").toUpperCase();
        return switch (type) {
            case "MAYDAY" -> new MaydayEvent(HttpUtil.require(p, "callsign"));
            case "STORM" -> new RunwayClosureEvent(HttpUtil.require(p, "runway"), HttpUtil.requireInt(p, "minutes"));
            case "REOPEN" -> new RunwayReopenEvent(HttpUtil.require(p, "runway"));
            case "SURGE" -> new TrafficSurgeEvent(HttpUtil.requireInt(p, "count"));
            default -> throw new HttpUtil.BadRequestException("Unknown event type " + type);
        };
    }

    private String addFlight(Map<String, String> p) throws SkyControlException, HttpUtil.BadRequestException {
        String callsign = HttpUtil.require(p, "callsign").trim().toUpperCase();
        if (!callsign.matches("[A-Z0-9]{3,8}")) {
            throw new InvalidFlightPlanException("Callsign must be 3-8 letters or digits, like EK512.");
        }
        Flight f = Flight.arrival(callsign, p.getOrDefault("airline", "Private").trim(),
                AircraftFactory.create(HttpUtil.require(p, "model")), HttpUtil.require(p, "origin").trim(),
                HttpUtil.requireInt(p, "fuel"), engine.getNow(), HttpUtil.requireInt(p, "minutesOut"));
        engine.addArrival(f);
        return f.getCallsign() + " added to radar";
    }

    private Map<String, Object> experiment(Map<String, String> p) throws HttpUtil.BadRequestException {
        long seed = p.containsKey("seed") ? HttpUtil.requireInt(p, "seed") : 7;
        int minutes = p.containsKey("minutes") ? HttpUtil.requireInt(p, "minutes") : 240;
        int rate = p.containsKey("rate") ? HttpUtil.requireInt(p, "rate") : 30;
        if (minutes < 60 || minutes > 1440) throw new HttpUtil.BadRequestException("Minutes must be 60-1440.");
        if (rate < 5 || rate > 60) throw new HttpUtil.BadRequestException("Rate must be 5-60 arrivals per hour.");
        lastExperiment = new PolicyExperiment(seed, minutes, rate).runBoth();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("seed", seed);
        m.put("minutes", minutes);
        m.put("rate", rate);
        m.put("results", lastExperiment);
        m.put("storedFlights", storage.countFlights());
        return m;
    }

    private static void download(HttpExchange ex, Path file) throws IOException {
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + file.getFileName() + "\"");
        HttpUtil.send(ex, 200, "text/csv; charset=utf-8", Files.readAllBytes(file));
    }
}
