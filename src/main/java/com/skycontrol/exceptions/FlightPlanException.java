package com.skycontrol.exceptions;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A filed flight plan has one or more mistakes. Holds a message per form field
 * (for example "arrivalTime" -> "Use 24-hour HH:MM, like 19:45."), so the form can
 * show each mistake in red next to the right box.
 */
public class FlightPlanException extends InvalidFlightPlanException {

    private final Map<String, String> fieldErrors;

    public FlightPlanException(Map<String, String> fieldErrors) {
        super(fieldErrors.size() == 1 ? fieldErrors.values().iterator().next()
                : "The flight plan has " + fieldErrors.size() + " mistakes.");
        this.fieldErrors = new LinkedHashMap<>(fieldErrors);
    }

    public Map<String, String> getFieldErrors() {
        return new LinkedHashMap<>(fieldErrors);
    }
}
