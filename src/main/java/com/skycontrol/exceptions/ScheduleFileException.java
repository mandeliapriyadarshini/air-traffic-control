package com.skycontrol.exceptions;

import java.util.List;

/** An opened schedule file has bad rows. Nothing is loaded and the current run keeps going. */
public class ScheduleFileException extends SkyControlException {

    private final List<String> problems;

    public ScheduleFileException(List<String> problems) {
        super("The schedule file was not opened: " + problems.size() + " problem"
                + (problems.size() == 1 ? "" : "s") + " found. " + problems.get(0)
                + (problems.size() > 1 ? " (and " + (problems.size() - 1) + " more)" : ""));
        this.problems = List.copyOf(problems);
    }

    public List<String> getProblems() {
        return problems;
    }
}
