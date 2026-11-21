package com.skycontrol.sim;

import com.skycontrol.engine.SimulationEngine;

/**
 * MULTITHREADING: a second background thread that keeps new random flights arriving,
 * at a rate the dashboard can change (arrivals per hour).
 * It runs at the same pace as the clock, so at 5x speed traffic also arrives 5x faster.
 */
public class TrafficThread implements Runnable {

    private final SimulationEngine engine;
    private final SimulationClock clock;
    private volatile int arrivalsPerHour;
    private volatile boolean running = true;

    public TrafficThread(SimulationEngine engine, SimulationClock clock, int arrivalsPerHour) {
        this.engine = engine;
        this.clock = clock;
        this.arrivalsPerHour = arrivalsPerHour;
    }

    @Override
    public void run() {
        while (running) {
            try {
                Thread.sleep(1000L / clock.getSpeed());   // check once per simulated minute
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (clock.isPaused()) continue;
            if (engine.getTraffic().chance(arrivalsPerHour / 60.0)) {
                engine.spawnRandomArrival();
            }
        }
    }

    public void setArrivalsPerHour(int rate) {
        if (rate < 0 || rate > 60) throw new IllegalArgumentException("Traffic must be 0-60 arrivals per hour.");
        this.arrivalsPerHour = rate;
    }

    public int getArrivalsPerHour() { return arrivalsPerHour; }

    public void stop() { running = false; }
}
