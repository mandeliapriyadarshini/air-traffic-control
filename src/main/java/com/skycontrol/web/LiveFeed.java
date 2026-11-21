package com.skycontrol.web;

import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.sim.SimulationClock;
import com.skycontrol.sim.TrafficThread;
import com.skycontrol.util.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * LIVE UPDATES with Server-Sent Events. Every open screen keeps one connection to
 * /api/stream; a background thread sends each of them the whole airport picture twice a
 * second. In JavaScript the page receives it with `new EventSource("/api/stream")`.
 */
public class LiveFeed implements HttpHandler {

    private final SimulationEngine engine;
    private final SimulationClock clock;
    private final TrafficThread traffic;
    private final List<Client> clients = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "live-feed");
        t.setDaemon(true);
        return t;
    });

    private static class Client {
        final OutputStream out;
        final CountDownLatch closed = new CountDownLatch(1);
        Client(OutputStream out) { this.out = out; }
    }

    public LiveFeed(SimulationEngine engine, SimulationClock clock, TrafficThread traffic) {
        this.engine = engine;
        this.clock = clock;
        this.traffic = traffic;
    }

    public void start() {
        scheduler.scheduleAtFixedRate(this::broadcast, 500, 500, TimeUnit.MILLISECONDS);
    }

    /** Builds the full picture: the engine snapshot plus the clock settings. */
    public String buildMessage() {
        Map<String, Object> state = engine.snapshot();
        state.put("paused", clock.isPaused());
        state.put("speed", clock.getSpeed());
        state.put("trafficRate", traffic.getArrivalsPerHour());
        return Json.stringify(state);
    }

    @Override
    public void handle(HttpExchange ex) throws IOException {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, 0);
        Client client = new Client(ex.getResponseBody());
        clients.add(client);
        try {
            sendTo(client, buildMessage());
            client.closed.await();   // keep this request open until the browser leaves
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            clients.remove(client);
            ex.close();
        }
    }

    private void broadcast() {
        if (clients.isEmpty()) return;
        try {
            String message = buildMessage();
            for (Client c : clients) sendTo(c, message);
        } catch (RuntimeException e) {
            System.err.println("Live feed error: " + e.getMessage());
        }
    }

    private void sendTo(Client c, String json) {
        try {
            c.out.write(("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8));
            c.out.flush();
        } catch (IOException e) {
            c.closed.countDown();
        }
    }
}
