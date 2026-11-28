package com.skycontrol.model;

/** Who gives runway clearances. */
public enum ControlMode {
    AUTO,     // the scheduler clears flights by itself, using the chosen policy
    MANUAL    // nothing lands or takes off until the controller clears it
}
