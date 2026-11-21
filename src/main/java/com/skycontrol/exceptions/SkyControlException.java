package com.skycontrol.exceptions;

/**
 * Parent of every expected problem in the simulator. CHECKED (extends Exception), so Java
 * forces callers to handle it. The subclasses below form an exception hierarchy.
 */
public class SkyControlException extends Exception {
    public SkyControlException(String message) {
        super(message);
    }
}
