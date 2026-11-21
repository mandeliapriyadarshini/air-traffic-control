package com.skycontrol.model;

/** Size of parking stand an aircraft needs. A gate can take aircraft of its size or smaller. */
public enum GateSize {
    SMALL, MEDIUM, LARGE;

    public boolean fits(GateSize needed) {
        return this.ordinal() >= needed.ordinal();
    }
}
