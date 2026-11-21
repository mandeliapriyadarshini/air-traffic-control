package com.skycontrol.model;

/**
 * How much turbulence an aircraft leaves behind it ("wake turbulence").
 * Bigger, heavier aircraft leave stronger wake, so the aircraft behind them must wait longer.
 * Order matters: LIGHT < MEDIUM < HEAVY < SUPER.
 */
public enum WakeCategory {
    LIGHT,    // business jets
    MEDIUM,   // A320, B737
    HEAVY,    // B777, B787, A350, freighters
    SUPER;    // A380

    /**
     * Minimum gap in minutes between a leading aircraft (this) and the one following it.
     * Simplified from the real ICAO table: the bigger the leader and the smaller the
     * follower, the longer the follower must wait.
     */
    private static final int[][] SEPARATION = {
            //            follower: LIGHT MEDIUM HEAVY SUPER
            /* LIGHT  */ {2, 2, 2, 2},
            /* MEDIUM */ {3, 2, 2, 2},
            /* HEAVY  */ {4, 3, 2, 2},
            /* SUPER  */ {5, 4, 3, 2},
    };

    public int separationBefore(WakeCategory follower) {
        return SEPARATION[this.ordinal()][follower.ordinal()];
    }
}
