package com.skycontrol.model;

/**
 * How urgently a flight needs the runway. Declared from lowest to highest, so
 * comparing ordinals tells us which is more urgent.
 */
public enum Priority {
    NORMAL,
    LOW_FUEL,    // set automatically when fuel drops below the safe level
    EMERGENCY    // MAYDAY: goes to the front of the queue
}
