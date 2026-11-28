package com.skycontrol.sim;

/** Converts between simulation minutes and the clock times the screens show (minute 0 = 18:00). */
public final class SimTime {

    public static final int START_MINUTE_OF_DAY = 18 * 60;
    private static final int DAY = 24 * 60;

    private SimTime() { }

    /** 42 -> "18:42". */
    public static String format(long minute) {
        long total = (START_MINUTE_OF_DAY + minute) % DAY;
        return String.format("%02d:%02d", total / 60, total % 60);
    }

    /** Minute of the day for a simulation minute (0-1439). */
    public static int minuteOfDay(long minute) {
        return (int) ((START_MINUTE_OF_DAY + minute) % DAY);
    }

    /**
     * Reads "HH:MM" (24-hour). Returns the minute of the day, or -1 if the text is not a valid time.
     */
    public static int parseClock(String text) {
        if (text == null || !text.trim().matches("([01]\\d|2[0-3]):[0-5]\\d")) return -1;
        String t = text.trim();
        return Integer.parseInt(t.substring(0, 2)) * 60 + Integer.parseInt(t.substring(3));
    }

    /** Minutes from 'fromMinuteOfDay' forward to 'toMinuteOfDay', wrapping past midnight (0-1439). */
    public static int minutesUntil(int fromMinuteOfDay, int toMinuteOfDay) {
        return ((toMinuteOfDay - fromMinuteOfDay) % DAY + DAY) % DAY;
    }
}
