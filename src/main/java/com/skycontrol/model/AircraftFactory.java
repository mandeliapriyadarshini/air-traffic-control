package com.skycontrol.model;

import com.skycontrol.exceptions.InvalidFlightPlanException;

import java.util.List;
import java.util.Map;

/**
 * Creates the right Aircraft subclass from a model code like "A380".
 * The rest of the program never writes "new Widebody(...)" itself: it asks the factory.
 */
public final class AircraftFactory {

    private static final Map<String, String> MODELS = Map.ofEntries(
            Map.entry("A320", "NARROW"), Map.entry("A321", "NARROW"), Map.entry("B737", "NARROW"),
            Map.entry("B777", "WIDE"), Map.entry("B787", "WIDE"), Map.entry("A350", "WIDE"),
            Map.entry("A380", "WIDE"),
            Map.entry("B747F", "CARGO"), Map.entry("B777F", "CARGO"),
            Map.entry("G650", "BIZ"), Map.entry("CL350", "BIZ"));

    private AircraftFactory() { }

    public static Aircraft create(String model) throws InvalidFlightPlanException {
        String code = model == null ? "" : model.trim().toUpperCase();
        String kind = MODELS.get(code);
        if (kind == null) {
            throw new InvalidFlightPlanException("Unknown aircraft model '" + model + "'. Known models: " + knownModels());
        }
        return switch (kind) {
            case "NARROW" -> new Narrowbody(code);
            case "WIDE" -> new Widebody(code);
            case "CARGO" -> new Cargo(code);
            default -> new BusinessJet(code);
        };
    }

    public static List<String> knownModels() {
        return MODELS.keySet().stream().sorted().toList();
    }
}
