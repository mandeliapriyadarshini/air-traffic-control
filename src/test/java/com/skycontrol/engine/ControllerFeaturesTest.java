package com.skycontrol.engine;

import com.skycontrol.data.CsvExporter;
import com.skycontrol.data.ScheduleLoader;
import com.skycontrol.exceptions.FlightPlanException;
import com.skycontrol.exceptions.RunwayClosedException;
import com.skycontrol.exceptions.ScheduleFileException;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.exceptions.WakeSeparationException;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.ControlMode;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;
import com.skycontrol.model.Gate;
import com.skycontrol.policy.FcfsPolicy;
import com.skycontrol.policy.PriorityPolicy;
import com.skycontrol.sim.SimTime;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Tests for Stage 8: manual control, the score, flight actions, flight plans and schedule files. */
public class ControllerFeaturesTest {

    private static Flight arrival(String callsign, String model, int fuel, long now, int minutesOut) throws Exception {
        return Flight.arrival(callsign, "Test Air", AircraftFactory.create(model), "London", fuel, now, minutesOut);
    }

    /** An engine in MANUAL mode with the given arrivals already holding at minute 1. */
    private static SimulationEngine manualWithHolding(String... callsignAndModel) throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.setMode(ControlMode.MANUAL);
        for (int i = 0; i < callsignAndModel.length; i += 2) {
            e.addArrival(arrival(callsignAndModel[i], callsignAndModel[i + 1], 60, 0, 1));
        }
        e.tick();
        return e;
    }

    private static void ticks(SimulationEngine e, int n) {
        for (int i = 0; i < n; i++) e.tick();
    }

    // ------------------------------------------------------------ manual control

    @Test
    public void manualModeLandsNothingUntilCleared() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        ticks(e, 10);
        assertEquals(FlightStatus.HOLDING, e.getFlight("EK1").getStatus());
        assertEquals(0, e.getStats().getLandings());
    }

    @Test
    public void clearedFlightLandsAndTaxis() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.clearFlight("ek1", "30r");
        assertEquals(FlightStatus.LANDING, e.getFlight("EK1").getStatus());
        assertEquals("30R", e.getFlight("EK1").getRunwayId());
        ticks(e, 2);
        assertEquals(FlightStatus.TAXIING_IN, e.getFlight("EK1").getStatus());
        assertEquals(1, e.getStats().getLandings());
    }

    @Test(expected = SkyControlException.class)
    public void clearingIsRefusedInAutoMode() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK1", "A320", 60, 0, 5));
        e.clearFlight("EK1", "30L");
    }

    @Test
    public void clearingTooSoonBehindA380IsRefusedWithSafeTime() throws Exception {
        SimulationEngine e = manualWithHolding("EK380", "A380", "VJT1", "G650");
        e.clearFlight("EK380", "30L");             // minute 1, A380 uses the runway for 3 minutes
        ticks(e, 3);                                // minute 4: runway empty again
        try {
            e.clearFlight("VJT1", "30L");
            fail("a light jet 3 minutes behind an A380 must be refused");
        } catch (WakeSeparationException ex) {
            assertEquals(6, ex.getSafeAt());        // SUPER -> LIGHT needs 5 minutes after minute 1
            assertTrue(ex.getMessage().contains(SimTime.format(6)));
        }
        assertEquals(FlightStatus.HOLDING, e.getFlight("VJT1").getStatus());
        ticks(e, 2);                                // minute 6: now it is safe
        e.clearFlight("VJT1", "30L");
        assertEquals(FlightStatus.LANDING, e.getFlight("VJT1").getStatus());
    }

    @Test
    public void unsafeClearanceCostsPoints() throws Exception {
        SimulationEngine e = manualWithHolding("EK380", "A380", "VJT1", "G650");
        e.clearFlight("EK380", "30L");
        try {
            e.clearFlight("VJT1", "30L");           // runway still busy
        } catch (SkyControlException expected) { }
        assertEquals(Scoreboard.UNSAFE_CLEARANCE, e.getScore().getScore());
        assertEquals(1, e.getScore().getUnsafeClearances());
    }

    @Test(expected = RunwayClosedException.class)
    public void clearingOntoClosedRunwayIsRefused() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.closeRunway("30L", -1);
        e.clearFlight("EK1", "30L");
    }

    @Test(expected = SkyControlException.class)
    public void flightStillApproachingCannotBeCleared() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.setMode(ControlMode.MANUAL);
        e.addArrival(arrival("EK1", "A320", 60, 0, 20));
        e.clearFlight("EK1", "30L");
    }

    @Test
    public void onTimeLandingAndTakeOffEarnPoints() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.clearFlight("EK1", "30L");
        ticks(e, 2);
        assertEquals(Scoreboard.ON_TIME_LANDING, e.getScore().getScore());
    }

    @Test
    public void diversionCostsPointsInManualMode() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.setMode(ControlMode.MANUAL);
        e.addArrival(arrival("EK1", "A320", 12, 0, 1));
        ticks(e, 10);                               // nobody clears it: fuel runs out
        assertEquals(1, e.getStats().getDiversions());
        assertEquals(Scoreboard.DIVERSION, e.getScore().getScore());
    }

    @Test
    public void autoModeDoesNotChangeTheScore() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK1", "A320", 60, 0, 1));
        ticks(e, 6);
        assertEquals(1, e.getStats().getLandings());
        assertEquals(0, e.getScore().getScore());
    }

    @Test
    public void switchingBackToAutoClearsWaitingFlights() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.setMode(ControlMode.AUTO);
        e.tick();
        assertEquals(FlightStatus.LANDING, e.getFlight("EK1").getStatus());
    }

    // ------------------------------------------------------------ flight details actions

    @Test
    public void sendToBackPutsFlightBehindTheOthers() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320", "EK2", "A320", "EK3", "A320");
        assertEquals("EK1", e.getArrivalQueue().get(0));
        e.sendToBack("EK1");
        assertEquals(List.of("EK2", "EK3", "EK1"), e.getArrivalQueue());
    }

    @Test
    public void sendToBackKeepsEmergenciesFirstUnderPriorityPolicy() throws Exception {
        SimulationEngine e = new SimulationEngine(new PriorityPolicy(), 1);
        e.setMode(ControlMode.MANUAL);
        e.addArrival(arrival("EK1", "A320", 60, 0, 1));
        e.addArrival(arrival("EK2", "A320", 60, 0, 1));
        e.tick();
        e.declareMayday("EK1");
        e.sendToBack("EK1");
        assertEquals("EK1", e.getArrivalQueue().get(0));   // MAYDAY still goes first
    }

    @Test(expected = SkyControlException.class)
    public void sendToBackRefusedForApproachingFlight() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK1", "A320", 60, 0, 20));
        e.sendToBack("EK1");
    }

    @Test
    public void controllerCanDivertAnAirborneArrival() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.divertByController("EK1");
        assertNull(e.getFlight("EK1"));
        assertEquals(FlightStatus.DIVERTED, e.getFinishedFlights().get(0).getStatus());
        assertEquals(1, e.getStats().getDiversions());
        assertTrue(e.getArrivalQueue().isEmpty());
    }

    @Test(expected = SkyControlException.class)
    public void parkedAircraftCannotBeDiverted() throws Exception {
        SimulationEngine e = parkedA320();
        e.divertByController("EK1");
    }

    /** EK1 (A320) landed and parked: returns the engine. */
    private static SimulationEngine parkedA320() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK1", "A320", 60, 0, 1));
        ticks(e, 1 + 2 + SimulationEngine.TAXI_MINUTES);
        assertEquals(FlightStatus.AT_GATE, e.getFlight("EK1").getStatus());
        return e;
    }

    private static Gate gate(SimulationEngine e, String id) {
        for (Gate g : e.getGates()) if (g.getId().equals(id)) return g;
        throw new AssertionError("no gate " + id);
    }

    @Test
    public void parkedAircraftCanBeMovedAndKeepsItsTurnaround() throws Exception {
        SimulationEngine e = parkedA320();
        String from = e.getFlight("EK1").getGateId();
        long readyAt = gate(e, from).getReadyAt();
        e.moveGate("EK1", "A3");
        assertEquals("A3", e.getFlight("EK1").getGateId());
        assertTrue(gate(e, from).isFree());
        assertEquals(readyAt, gate(e, "A3").getReadyAt());
    }

    @Test
    public void gateTooSmallIsRefused() throws Exception {
        SimulationEngine e = parkedA320();
        try {
            e.moveGate("EK1", "C1");                // small gate, A320 needs medium
            fail("C1 is too small");
        } catch (SkyControlException ex) {
            assertTrue(ex.getMessage().contains("too small"));
        }
    }

    @Test(expected = SkyControlException.class)
    public void takenGateIsRefused() throws Exception {
        SimulationEngine e = parkedA320();
        e.addArrival(arrival("EK7", "A320", 60, e.getNow(), 1));
        ticks(e, 1 + 2 + SimulationEngine.TAXI_MINUTES);
        e.moveGate("EK1", e.getFlight("EK7").getGateId());
    }

    // ------------------------------------------------------------ flight plans

    private static Map<String, String> plan() {
        Map<String, String> f = new HashMap<>();
        f.put("callsign", "EK998");
        f.put("airline", "Emirates");
        f.put("model", "A320");
        f.put("origin", "Paris");
        f.put("arrivalTime", "18:30");     // engine starts at 18:00
        f.put("fuel", "60");
        f.put("returnCallsign", "EK999");
        f.put("destination", "Paris");
        f.put("departureTime", "19:30");   // A320 earliest is 18:30 + 2 + 3 + 45 = 19:20
        return f;
    }

    private static Map<String, String> errorsFor(Map<String, String> form) {
        try {
            new SimulationEngine(new FcfsPolicy(), 1).fileFlightPlan(form);
            fail("expected mistakes in the flight plan");
            return null;
        } catch (FlightPlanException e) {
            return e.getFieldErrors();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void filedFlightArrivesAndLeavesAsItsReturnFlight() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        FlightPlan p = e.fileFlightPlan(plan());
        assertEquals(30, p.arrivalAt());
        assertEquals(90, p.departureAt());
        assertEquals(1, e.getPlanned().size());
        ticks(e, 5);                                     // appears 25 min before arrival
        assertNotNull(e.getFlight("EK998"));
        assertTrue(e.getPlanned().isEmpty());
        ticks(e, 84);                                    // minute 89: turnaround done but still before 19:30
        assertEquals(FlightStatus.AT_GATE, e.getFlight("EK998").getStatus());
        assertNull(e.getFlight("EK999"));
        ticks(e, 6);
        boolean departed = e.getFinishedFlights().stream()
                .anyMatch(f -> f.getCallsign().equals("EK999") && f.getStatus() == FlightStatus.DEPARTED
                        && f.getOtherAirport().equals("Paris"));
        assertTrue("EK999 should have departed to Paris", departed);
    }

    @Test
    public void wrongTimeFormatIsReported() {
        Map<String, String> f = plan();
        f.put("arrivalTime", "6.30pm");
        assertTrue(errorsFor(f).get("arrivalTime").contains("HH:MM"));
    }

    @Test
    public void badFlightNumberIsReported() {
        Map<String, String> f = plan();
        f.put("callsign", "E-512!");
        assertTrue(errorsFor(f).containsKey("callsign"));
    }

    @Test
    public void timeInThePastIsReported() {
        Map<String, String> f = plan();
        f.put("arrivalTime", "17:45");
        assertTrue(errorsFor(f).get("arrivalTime").contains("past"));
    }

    @Test
    public void departureBeforeTurnaroundIsReported() {
        Map<String, String> f = plan();
        f.put("departureTime", "19:00");
        String msg = errorsFor(f).get("departureTime");
        assertTrue(msg.contains("turnaround"));
        assertTrue(msg.contains("19:20"));
    }

    @Test
    public void allMistakesAreReportedTogether() {
        Map<String, String> f = plan();
        f.put("callsign", "??");
        f.put("arrivalTime", "25:99");
        f.put("fuel", "lots");
        f.put("destination", "");
        Map<String, String> errors = errorsFor(f);
        assertTrue(errors.keySet().containsAll(List.of("callsign", "arrivalTime", "fuel", "destination")));
    }

    @Test
    public void returnNumberMustDiffer() {
        Map<String, String> f = plan();
        f.put("returnCallsign", "EK998");
        assertTrue(errorsFor(f).containsKey("returnCallsign"));
    }

    @Test
    public void notEnoughFuelIsReported() {
        Map<String, String> f = plan();
        f.put("fuel", "20");
        assertTrue(errorsFor(f).get("fuel").contains("Not enough fuel"));
    }

    @Test
    public void flightNumberAlreadyFiledIsRejected() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.fileFlightPlan(plan());
        Map<String, String> again = plan();
        again.put("returnCallsign", "EK997");
        try {
            e.fileFlightPlan(again);
            fail("EK998 is already filed");
        } catch (FlightPlanException ex) {
            assertTrue(ex.getFieldErrors().get("callsign").contains("already"));
        }
    }

    // ------------------------------------------------------------ schedule files, reset, report

    @Test
    public void brokenScheduleFileListsEveryBadLine() {
        String text = "# header\n1,EK1,Emirates,A320,London,50,20\n2,EK2,Emirates,A999,Paris,50,20\n3,EK3,oops\n";
        try {
            ScheduleLoader.parseStrict(text);
            fail("file has bad rows");
        } catch (ScheduleFileException e) {
            assertEquals(2, e.getProblems().size());
            assertTrue(e.getProblems().get(0).startsWith("Line 3"));
            assertTrue(e.getProblems().get(1).startsWith("Line 4"));
        }
    }

    @Test(expected = ScheduleFileException.class)
    public void emptyScheduleFileIsRejected() throws Exception {
        ScheduleLoader.parseStrict("# nothing here\n");
    }

    @Test
    public void goodScheduleFileIsReadInOrder() throws Exception {
        List<ScheduleLoader.ScheduledArrival> list = ScheduleLoader.parseStrict(
                "appear_minute,callsign,airline,model,origin,fuel_minutes,minutes_out\r\n5,BA1,BA,B777,London,60,20\r\n2,EK1,Emirates,A320,Paris,50,20\r\n");
        assertEquals(2, list.size());
        assertEquals("EK1", list.get(0).callsign());
    }

    @Test
    public void resetStartsAFreshRun() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.clearFlight("EK1", "30L");
        ticks(e, 5);
        e.reset();
        assertEquals(0, e.getNow());
        assertTrue(e.getActiveFlights().isEmpty());
        assertEquals(0, e.getStats().getLandings());
        assertEquals(0, e.getScore().getScore());
        assertEquals(2, e.getRunNumber());
        assertEquals(ControlMode.MANUAL, e.getMode());   // the controller's choice is kept
        for (Gate g : e.getGates()) assertTrue(g.isFree());
    }

    @Test
    public void reportHasSummaryAndFlights() throws Exception {
        SimulationEngine e = manualWithHolding("EK1", "A320");
        e.clearFlight("EK1", "30L");
        ticks(e, 3);
        Path dir = Files.createTempDirectory("skyreport");
        Path file = new CsvExporter(dir).exportReport(e.getActiveFlights(), e.getNow(), e.getStats(),
                e.getScore(), e.getMode().name(), e.getPolicy().getName(), e.getRunNumber());
        String text = Files.readString(file);
        assertTrue(text.contains("Controller score," + Scoreboard.ON_TIME_LANDING));
        assertTrue(text.contains("Control mode,MANUAL"));
        assertTrue(text.contains("EK1,Test Air,A320"));
    }

    @Test
    public void clockTimesConvert() {
        assertEquals("18:00", SimTime.format(0));
        assertEquals("00:15", SimTime.format(375));
        assertEquals(19 * 60 + 5, SimTime.parseClock("19:05"));
        assertEquals(-1, SimTime.parseClock("9:5"));
        assertEquals(-1, SimTime.parseClock("24:00"));
        assertEquals(30, SimTime.minutesUntil(23 * 60 + 45, 15));   // across midnight
        assertFalse(SimTime.parseClock("ab:cd") >= 0);
    }
}
