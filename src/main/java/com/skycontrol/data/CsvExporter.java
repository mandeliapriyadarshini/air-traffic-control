package com.skycontrol.data;

import com.skycontrol.model.Flight;
import com.skycontrol.sim.PolicyExperiment;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

/** FILE HANDLING (writing): exports flight reports and experiment results as .csv files. */
public class CsvExporter {

    private final Path folder;

    public CsvExporter(Path folder) {
        this.folder = folder;
    }

    public Path exportFlights(List<Flight> flights, long now) throws IOException {
        Path file = newFile("flights");
        try (BufferedWriter out = new BufferedWriter(new FileWriter(file.toFile()))) {
            out.write("Callsign,Airline,Aircraft,Category,Type,From/To,Status,Priority,Runway,Gate,Delay (min)");
            out.newLine();
            for (Flight f : flights) {
                out.write(String.join(",", f.getCallsign(), clean(f.getAirline()), f.getAircraft().getModel(),
                        f.getAircraft().getCategoryName(), f.getKind().name(), clean(f.getOtherAirport()),
                        f.getStatus().name(), f.getPriority().name(), orDash(f.getRunwayId()), orDash(f.getGateId()),
                        String.valueOf(f.getDelay(now))));
                out.newLine();
            }
        }
        return file;
    }

    /**
     * The "Export report" file: a summary of the run (statistics and score) followed by every flight.
     * Written to the exports folder and returned so it can also be downloaded.
     */
    public Path exportReport(List<Flight> flights, long now, com.skycontrol.engine.Statistics stats,
                             com.skycontrol.engine.Scoreboard score, String mode, String policy, int run) throws IOException {
        Path file = newFile("report_run" + run);
        try (BufferedWriter out = new BufferedWriter(new FileWriter(file.toFile()))) {
            out.write("SkyControl report,run " + run);
            out.newLine();
            String[][] summary = {
                    {"Simulated time", com.skycontrol.sim.SimTime.format(0) + " to " + com.skycontrol.sim.SimTime.format(now)},
                    {"Control mode", mode}, {"Policy", policy},
                    {"Landings", String.valueOf(stats.getLandings())}, {"Departures", String.valueOf(stats.getDepartures())},
                    {"Diversions", String.valueOf(stats.getDiversions())}, {"Emergencies", String.valueOf(stats.getEmergencies())},
                    {"Avg arrival delay (min)", String.valueOf(stats.getAverageArrivalDelay())},
                    {"Avg departure delay (min)", String.valueOf(stats.getAverageDepartureDelay())},
                    {"On time %", String.valueOf(stats.getOnTimePercent())},
                    {"Controller score", String.valueOf(score.getScore())},
                    {"Unsafe clearances", String.valueOf(score.getUnsafeClearances())},
            };
            for (String[] row : summary) {
                out.write(row[0] + "," + row[1]);
                out.newLine();
            }
            out.newLine();
            out.write("Callsign,Airline,Aircraft,Category,Type,From/To,Status,Priority,Runway,Gate,Delay (min)");
            out.newLine();
            for (Flight f : flights) {
                out.write(String.join(",", f.getCallsign(), clean(f.getAirline()), f.getAircraft().getModel(),
                        f.getAircraft().getCategoryName(), f.getKind().name(), clean(f.getOtherAirport()),
                        f.getStatus().name(), f.getPriority().name(), orDash(f.getRunwayId()), orDash(f.getGateId()),
                        String.valueOf(f.getDelay(now))));
                out.newLine();
            }
        }
        return file;
    }

    public Path exportExperiment(List<PolicyExperiment.Result> results) throws IOException {
        Path file = newFile("policy_experiment");
        try (BufferedWriter out = new BufferedWriter(new FileWriter(file.toFile()))) {
            out.write("Policy,Landings,Departures,Diversions,Avg arrival delay,Avg departure delay,"
                    + "Max delay,On-time %,Emergency wait (min)");
            out.newLine();
            for (PolicyExperiment.Result r : results) {
                out.write(r.policy() + "," + r.landings() + "," + r.departures() + "," + r.diversions() + ","
                        + r.avgArrivalDelay() + "," + r.avgDepartureDelay() + "," + r.maxDelay() + ","
                        + r.onTimePct() + "," + r.emergencyWait());
                out.newLine();
            }
        }
        return file;
    }

    private Path newFile(String prefix) throws IOException {
        Files.createDirectories(folder);
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        return folder.resolve(prefix + "_" + stamp + ".csv");
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(",", " ");
    }

    private static String orDash(String s) {
        return s == null ? "-" : s;
    }
}
