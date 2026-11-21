package com.skycontrol.data;

import com.skycontrol.engine.LogEntry;
import com.skycontrol.exceptions.DataAccessException;
import com.skycontrol.model.Flight;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * DATABASE CONNECTIVITY (JDBC): stores finished flights, every runway movement and every
 * warning/emergency in an SQLite file (data/skycontrol.db).
 *
 * JDBC ideas used: DriverManager connection, CREATE TABLE, PreparedStatement with ?
 * placeholders (safe from SQL injection), ResultSet, try-with-resources.
 * Methods are synchronized because one connection is shared between threads.
 */
public class SqliteStorage implements Storage {

    private final Path dbFile;
    private Connection connection;

    public SqliteStorage(Path dbFile) {
        this.dbFile = dbFile;
    }

    public static boolean isDriverAvailable() {
        try {
            Class.forName("org.sqlite.JDBC");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    @Override
    public synchronized void init() {
        try {
            if (dbFile.getParent() != null) Files.createDirectories(dbFile.getParent());
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
            try (Statement st = connection.createStatement()) {
                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS flights (
                            id            INTEGER PRIMARY KEY AUTOINCREMENT,
                            callsign      TEXT NOT NULL,
                            airline       TEXT,
                            model         TEXT,
                            category      TEXT,
                            kind          TEXT,          -- ARRIVAL / DEPARTURE
                            other_airport TEXT,          -- origin or destination
                            outcome       TEXT,          -- LANDED / DEPARTED / DIVERTED
                            priority      TEXT,
                            runway        TEXT,
                            gate          TEXT,
                            delay_min     INTEGER,
                            sim_minute    INTEGER,
                            policy        TEXT,
                            saved_at      TEXT DEFAULT CURRENT_TIMESTAMP
                        )""");
                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS runway_log (
                            id         INTEGER PRIMARY KEY AUTOINCREMENT,
                            runway     TEXT,
                            callsign   TEXT,
                            movement   TEXT,             -- LANDING / TAKE-OFF
                            wake       TEXT,
                            sim_minute INTEGER
                        )""");
                st.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS events (
                            id         INTEGER PRIMARY KEY AUTOINCREMENT,
                            level      TEXT,
                            callsign   TEXT,
                            message    TEXT,
                            sim_minute INTEGER
                        )""");
            }
        } catch (Exception e) {
            throw new DataAccessException("Could not open database " + dbFile, e);
        }
    }

    @Override
    public synchronized void saveFlight(Flight f, long simMinute, String policy) {
        String outcome = switch (f.getStatus()) {
            case DIVERTED -> "DIVERTED";
            case DEPARTED -> "DEPARTED";
            default -> "LANDED";
        };
        String sql = "INSERT INTO flights (callsign, airline, model, category, kind, other_airport, outcome, "
                + "priority, runway, gate, delay_min, sim_minute, policy) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, f.getCallsign());
            ps.setString(2, f.getAirline());
            ps.setString(3, f.getAircraft().getModel());
            ps.setString(4, f.getAircraft().getCategoryName());
            ps.setString(5, f.getKind().name());
            ps.setString(6, f.getOtherAirport());
            ps.setString(7, outcome);
            ps.setString(8, f.getPriority().name());
            ps.setString(9, f.getRunwayId());
            ps.setString(10, f.getGateId());
            ps.setLong(11, f.getDelay(simMinute));
            ps.setLong(12, simMinute);
            ps.setString(13, policy);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not save flight " + f.getCallsign(), e);
        }
    }

    @Override
    public synchronized void saveRunwayMovement(Flight f, long simMinute) {
        String sql = "INSERT INTO runway_log (runway, callsign, movement, wake, sim_minute) VALUES (?,?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, f.getRunwayId());
            ps.setString(2, f.getCallsign());
            ps.setString(3, f.isArrival() ? "LANDING" : "TAKE-OFF");
            ps.setString(4, f.getAircraft().getWakeCategory().name());
            ps.setLong(5, simMinute);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not save runway movement", e);
        }
    }

    @Override
    public synchronized void saveEvent(LogEntry entry) {
        String sql = "INSERT INTO events (level, callsign, message, sim_minute) VALUES (?,?,?,?)";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, entry.level().name());
            ps.setString(2, entry.callsign());
            ps.setString(3, entry.message());
            ps.setLong(4, entry.time());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new DataAccessException("Could not save event", e);
        }
    }

    @Override
    public synchronized int countFlights() {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM flights")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new DataAccessException("Could not count flights", e);
        }
    }

    @Override
    public String describe() {
        return "SQLite database (" + dbFile + ")";
    }
}
