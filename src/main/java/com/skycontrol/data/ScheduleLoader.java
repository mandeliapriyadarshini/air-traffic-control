package com.skycontrol.data;

import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.exceptions.ScheduleFileException;
import com.skycontrol.model.AircraftFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.StringTokenizer;

/**
 * FILE HANDLING (reading): loads the planned arrivals from data/schedule.csv.
 *
 *   appear_minute,callsign,airline,model,origin,fuel_minutes,minutes_out
 *
 * Bad rows (unknown aircraft, missing values, impossible fuel) raise InvalidFlightPlanException,
 * which is caught here: the row is skipped and reported, and loading continues.
 * If the file does not exist, a default one is created so it can be edited.
 */
public final class ScheduleLoader {

    /** One planned arrival from the file. */
    public record ScheduledArrival(int appearMinute, String callsign, String airline, String model,
                                   String origin, int fuel, int minutesOut) { }

    private static final String DEFAULT_FILE = """
            # SkyControl planned arrivals. Edit freely; random traffic is added on top.
            # appear_minute,callsign,airline,model,origin,fuel_minutes,minutes_out
            1,EK512,Emirates,A380,London,45,30
            2,6E1402,IndiGo,A320,Mumbai,50,20
            3,QR1018,Qatar Airways,B787,Doha,55,18
            4,BA106,British Airways,B777,London,60,25
            5,LH630,Lufthansa,A350,Frankfurt,58,22
            6,FZ8,flydubai,B737,Kochi,40,16
            8,EK9880,Emirates SkyCargo,B777F,Hong Kong,70,28
            9,VJT12,VistaJet,G650,Geneva,50,15
            10,AI995,Air India,B787,Delhi,52,20
            12,SQ494,Singapore Airlines,A380,Singapore,48,26
            14,TK760,Turkish Airlines,A321,Istanbul,46,19
            15,EY300,Etihad,B787,Abu Dhabi,40,12
            """;

    private ScheduleLoader() { }

    public static List<ScheduledArrival> load(Path file) throws IOException {
        if (!Files.exists(file)) writeDefault(file);
        List<ScheduledArrival> list = new ArrayList<>();
        int lineNo = 0;
        try (BufferedReader in = new BufferedReader(new FileReader(file.toFile()))) {
            String line;
            while ((line = in.readLine()) != null) {
                lineNo++;
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                try {
                    list.add(parse(line));
                } catch (InvalidFlightPlanException e) {
                    System.err.println("schedule.csv line " + lineNo + " skipped: " + e.getMessage());
                }
            }
        }
        list.sort((a, b) -> Integer.compare(a.appearMinute(), b.appearMinute()));
        return list;
    }

    /**
     * Reads a schedule file the user opened in the browser. Unlike load(), this is STRICT:
     * one bad row and nothing is loaded, so a broken file can never half-replace a run.
     * @throws ScheduleFileException listing every bad line
     */
    public static List<ScheduledArrival> parseStrict(String text) throws ScheduleFileException {
        List<ScheduledArrival> list = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        String[] lines = (text == null ? "" : text).split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#") || line.toLowerCase().startsWith("appear_minute")) continue;
            try {
                ScheduledArrival a = parse(line);
                if (!seen.add(a.callsign().toUpperCase())) throw new InvalidFlightPlanException(a.callsign() + " appears twice");
                list.add(a);
            } catch (InvalidFlightPlanException e) {
                problems.add("Line " + (i + 1) + ": " + e.getMessage() + ".");
            }
        }
        if (list.isEmpty() && problems.isEmpty()) problems.add("The file has no flights in it.");
        if (!problems.isEmpty()) throw new ScheduleFileException(problems);
        list.sort((a, b) -> Integer.compare(a.appearMinute(), b.appearMinute()));
        return list;
    }

    /** Splits one CSV row with StringTokenizer and checks every value. */
    static ScheduledArrival parse(String line) throws InvalidFlightPlanException {
        StringTokenizer t = new StringTokenizer(line, ",");
        if (t.countTokens() != 7) {
            throw new InvalidFlightPlanException("expected 7 values but found " + t.countTokens());
        }
        try {
            int minute = Integer.parseInt(t.nextToken().trim());
            String callsign = t.nextToken().trim();
            String airline = t.nextToken().trim();
            String model = t.nextToken().trim();
            String origin = t.nextToken().trim();
            int fuel = Integer.parseInt(t.nextToken().trim());
            int out = Integer.parseInt(t.nextToken().trim());
            AircraftFactory.create(model);   // throws if the model is unknown
            if (minute < 0 || out <= 0) throw new InvalidFlightPlanException("minutes must be positive");
            if (fuel <= out) throw new InvalidFlightPlanException(callsign + " has less fuel than flying time");
            return new ScheduledArrival(minute, callsign, airline, model, origin, fuel, out);
        } catch (NumberFormatException e) {
            throw new InvalidFlightPlanException("a number could not be read (" + e.getMessage() + ")");
        }
    }

    private static void writeDefault(Path file) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        try (BufferedWriter out = new BufferedWriter(new FileWriter(file.toFile()))) {
            out.write(DEFAULT_FILE);
        }
    }
}
