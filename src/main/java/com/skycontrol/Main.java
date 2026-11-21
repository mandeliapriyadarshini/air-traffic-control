package com.skycontrol;

import com.skycontrol.data.CsvExporter;
import com.skycontrol.data.InMemoryStorage;
import com.skycontrol.data.ScheduleLoader;
import com.skycontrol.data.SqliteStorage;
import com.skycontrol.data.Storage;
import com.skycontrol.data.StorageListener;
import com.skycontrol.engine.SimulationEngine;
import com.skycontrol.policy.PriorityPolicy;
import com.skycontrol.sim.SimulationClock;
import com.skycontrol.sim.TrafficThread;
import com.skycontrol.web.ApiHandler;
import com.skycontrol.web.LiveFeed;
import com.skycontrol.web.StaticFileHandler;
import com.skycontrol.web.WebServer;

import java.nio.file.Path;
import java.util.List;

/**
 * Starts SkyControl and connects every module:
 *
 *   storage -> engine -> listeners -> schedule + clock thread -> traffic thread -> web server
 *
 * Then open http://localhost:8080 in a browser.
 */
public class Main {

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        Path dataDir = Path.of("data");

        // 1. storage: SQLite if the driver jar is present, otherwise memory
        Storage storage = SqliteStorage.isDriverAvailable()
                ? new SqliteStorage(dataDir.resolve("skycontrol.db"))
                : new InMemoryStorage();
        storage.init();

        // 2. the control tower, starting with the safety-first policy
        SimulationEngine engine = new SimulationEngine(new PriorityPolicy(), System.currentTimeMillis());
        StorageListener saver = new StorageListener(storage);
        saver.setEngine(engine);
        engine.addListener(saver);

        // 3. planned flights from the CSV file, released by the clock thread
        List<ScheduleLoader.ScheduledArrival> schedule = ScheduleLoader.load(dataDir.resolve("schedule.csv"));
        SimulationClock clock = new SimulationClock(engine, schedule);
        TrafficThread traffic = new TrafficThread(engine, clock, 18);

        Thread clockThread = new Thread(clock, "simulation-clock");
        Thread trafficThread = new Thread(traffic, "traffic-generator");
        clockThread.setDaemon(true);
        trafficThread.setDaemon(true);
        clockThread.start();
        trafficThread.start();

        // 4. website
        LiveFeed liveFeed = new LiveFeed(engine, clock, traffic);
        liveFeed.start();
        ApiHandler api = new ApiHandler(engine, clock, traffic, liveFeed, storage,
                new CsvExporter(dataDir.resolve("exports")));
        WebServer server = new WebServer(port, api, liveFeed, new StaticFileHandler());
        server.start();

        System.out.println("==================================================");
        System.out.println("  SkyControl tower is online");
        System.out.println("  Open  http://localhost:" + port + "  in your browser");
        System.out.println("  Storage : " + storage.describe());
        System.out.println("  Schedule: " + schedule.size() + " planned arrivals, plus random traffic");
        System.out.println("  Clock   : 1 second = 1 simulated minute");
        System.out.println("  Press Ctrl+C to stop");
        System.out.println("==================================================");
    }
}
