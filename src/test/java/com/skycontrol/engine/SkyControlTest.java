package com.skycontrol.engine;

import com.skycontrol.exceptions.GateUnavailableException;
import com.skycontrol.exceptions.InsufficientFuelException;
import com.skycontrol.exceptions.InvalidFlightPlanException;
import com.skycontrol.exceptions.RunwayClosedException;
import com.skycontrol.exceptions.SkyControlException;
import com.skycontrol.model.AircraftFactory;
import com.skycontrol.model.BusinessJet;
import com.skycontrol.model.Cargo;
import com.skycontrol.model.Flight;
import com.skycontrol.model.FlightStatus;
import com.skycontrol.model.Gate;
import com.skycontrol.model.GateSize;
import com.skycontrol.model.Narrowbody;
import com.skycontrol.model.Priority;
import com.skycontrol.model.Runway;
import com.skycontrol.model.WakeCategory;
import com.skycontrol.model.Widebody;
import com.skycontrol.policy.FcfsPolicy;
import com.skycontrol.policy.PriorityPolicy;
import com.skycontrol.sim.PolicyExperiment;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Proves the control-tower rules work. Run with: mvn test */
public class SkyControlTest {

    private static Flight arrival(String callsign, String model, int fuel, long now, int minutesOut) throws Exception {
        return Flight.arrival(callsign, "Test Air", AircraftFactory.create(model), "London", fuel, now, minutesOut);
    }

    // ------------------------------------------------------------ aircraft (polymorphism)

    @Test
    public void factoryCreatesTheRightSubclass() throws Exception {
        assertTrue(AircraftFactory.create("A320") instanceof Narrowbody);
        assertTrue(AircraftFactory.create("a380") instanceof Widebody);
        assertTrue(AircraftFactory.create("B747F") instanceof Cargo);
        assertTrue(AircraftFactory.create("G650") instanceof BusinessJet);
    }

    @Test(expected = InvalidFlightPlanException.class)
    public void unknownAircraftIsRejected() throws Exception {
        AircraftFactory.create("CONCORDE");
    }

    @Test
    public void eachTypeAnswersDifferently() throws Exception {
        assertEquals(WakeCategory.SUPER, AircraftFactory.create("A380").getWakeCategory());
        assertEquals(WakeCategory.HEAVY, AircraftFactory.create("B777").getWakeCategory());
        assertEquals(WakeCategory.MEDIUM, AircraftFactory.create("B737").getWakeCategory());
        assertEquals(WakeCategory.LIGHT, AircraftFactory.create("G650").getWakeCategory());
        assertEquals(120, AircraftFactory.create("B777F").getTurnaroundMinutes());
        assertEquals(GateSize.SMALL, AircraftFactory.create("CL350").getGateSize());
    }

    // ------------------------------------------------------------ wake turbulence separation

    @Test
    public void heavyLeaderNeedsBiggerGapForLightFollower() {
        assertEquals(5, WakeCategory.SUPER.separationBefore(WakeCategory.LIGHT));
        assertEquals(2, WakeCategory.LIGHT.separationBefore(WakeCategory.SUPER));
        assertTrue(WakeCategory.HEAVY.separationBefore(WakeCategory.MEDIUM)
                > WakeCategory.MEDIUM.separationBefore(WakeCategory.MEDIUM));
    }

    @Test
    public void runwayEnforcesSeparationAfterA380() throws Exception {
        Runway r = new Runway("30L");
        r.beginUse(arrival("EK1", "A380", 60, 0, 0), 10);       // A380 lands at minute 10, on runway for 3 min
        r.releaseIfDone(13);
        // a light jet behind an A380 must wait 5 minutes from minute 10, i.e. until minute 15
        assertFalse(r.isFreeFor(WakeCategory.LIGHT, 14));
        assertTrue(r.isFreeFor(WakeCategory.LIGHT, 15));
        // another heavy only needs 3 minutes, and the runway is clear at 13
        assertTrue(r.isFreeFor(WakeCategory.HEAVY, 13));
    }

    @Test(expected = RunwayClosedException.class)
    public void closedRunwayCannotBeUsed() throws Exception {
        Runway r = new Runway("30R");
        r.close(0, 30);
        r.beginUse(arrival("EK2", "A320", 60, 0, 0), 1);
    }

    @Test
    public void timedClosureReopensByItself() {
        Runway r = new Runway("30L");
        r.close(10, 20);
        assertFalse(r.checkReopen(29));
        assertTrue(r.checkReopen(30));
        assertTrue(r.isOpen());
    }

    // ------------------------------------------------------------ policies

    @Test
    public void fcfsServesInQueueOrderEvenWithEmergency() throws Exception {
        RunwayScheduler s = new RunwayScheduler(new FcfsPolicy());
        Flight first = arrival("AA100", "A320", 60, 0, 0);
        Flight second = arrival("AA102", "A320", 60, 0, 0);
        s.addArrival(first, 1);
        s.addArrival(second, 2);
        second.declareEmergency();
        s.reposition(second);
        assertEquals("AA100", s.arrivalOrder().get(0).getCallsign());
    }

    @Test
    public void priorityPolicyPutsEmergencyThenLowFuelFirst() throws Exception {
        RunwayScheduler s = new RunwayScheduler(new PriorityPolicy());
        Flight normal = arrival("AA100", "A320", 60, 0, 0);
        Flight lowFuel = arrival("AA102", "A320", 22, 0, 0);
        Flight mayday = arrival("AA104", "A320", 60, 0, 0);
        s.addArrival(normal, 1);
        s.addArrival(lowFuel, 2);
        s.addArrival(mayday, 3);
        lowFuel.burnFuel();   // 21 left
        lowFuel.burnFuel();   // 20 left
        lowFuel.burnFuel();   // 19 left -> LOW_FUEL
        s.reposition(lowFuel);
        mayday.declareEmergency();
        s.reposition(mayday);

        List<Flight> order = s.arrivalOrder();
        assertEquals("AA104", order.get(0).getCallsign());
        assertEquals("AA102", order.get(1).getCallsign());
        assertEquals("AA100", order.get(2).getCallsign());
    }

    @Test
    public void swappingPolicyReordersTheQueue() throws Exception {
        RunwayScheduler s = new RunwayScheduler(new FcfsPolicy());
        Flight a = arrival("AA100", "A320", 60, 0, 0);
        Flight b = arrival("AA102", "A320", 60, 0, 0);
        s.addArrival(a, 1);
        s.addArrival(b, 2);
        b.declareEmergency();
        assertEquals("AA100", s.arrivalOrder().get(0).getCallsign());
        s.setPolicy(new PriorityPolicy());
        assertEquals("AA102", s.arrivalOrder().get(0).getCallsign());
    }

    @Test
    public void bothRunwaysGetUsed() throws Exception {
        RunwayScheduler s = new RunwayScheduler(new FcfsPolicy());
        List<Runway> runways = List.of(new Runway("30L"), new Runway("30R"));
        s.addArrival(arrival("AA100", "A320", 60, 0, 0), 1);
        s.addArrival(arrival("AA102", "A320", 60, 0, 0), 1);
        assertEquals(2, s.assign(runways, 1).size());
    }

    // ------------------------------------------------------------ fuel

    @Test
    public void lowFuelRaisesPriorityOnce() throws Exception {
        Flight f = arrival("EK10", "B777", 21, 0, 10);
        assertFalse(f.burnFuel());   // 20 left: not yet below 20
        assertTrue(f.burnFuel());    // 19 left: raised now
        assertEquals(Priority.LOW_FUEL, f.getPriority());
        assertFalse(f.burnFuel());   // already raised
    }

    @Test(expected = InsufficientFuelException.class)
    public void reachingReserveFuelForcesDiversion() throws Exception {
        Flight f = arrival("EK12", "B777", 7, 0, 10);
        f.burnFuel();   // 6
        f.burnFuel();   // 5 -> reserve reached
    }

    // ------------------------------------------------------------ gates

    @Test
    public void smallestFittingGateIsChosen() throws Exception {
        GateManager gm = new GateManager();
        gm.add(new Gate("A1", GateSize.LARGE, false));
        gm.add(new Gate("C1", GateSize.SMALL, false));
        Gate g = gm.assign(arrival("VJ2", "G650", 60, 0, 0), 0);
        assertEquals("C1", g.getId());
    }

    @Test
    public void remoteStandUsedWhenTerminalFull() throws Exception {
        GateManager gm = new GateManager();
        gm.add(new Gate("A1", GateSize.LARGE, false));
        gm.add(new Gate("R1", GateSize.LARGE, true));
        gm.assign(arrival("EK20", "A380", 60, 0, 0), 0);
        assertEquals("R1", gm.assign(arrival("EK22", "A380", 60, 0, 0), 0).getId());
    }

    @Test(expected = GateUnavailableException.class)
    public void noGateThrows() throws Exception {
        GateManager gm = new GateManager();
        gm.add(new Gate("C1", GateSize.SMALL, false));
        gm.assign(arrival("EK30", "A380", 60, 0, 0), 0);
    }

    // ------------------------------------------------------------ the whole engine

    @Test
    public void arrivalLandsParksTurnsAroundAndDeparts() throws Exception {
        SimulationEngine e = new SimulationEngine(new PriorityPolicy(), 1);
        e.addArrival(arrival("EK512", "A320", 60, 0, 2));
        e.tick();                                   // minute 1: approaching
        e.tick();                                   // minute 2: reaches airport, cleared to land
        assertEquals(FlightStatus.LANDING, e.getFlight("EK512").getStatus());
        for (int i = 0; i < 2 + SimulationEngine.TAXI_MINUTES; i++) e.tick();
        assertEquals(FlightStatus.AT_GATE, e.getFlight("EK512").getStatus());
        for (int i = 0; i < 45; i++) e.tick();      // A320 turnaround is 45 min
        Flight dep = e.getFlight("EK513");
        assertNotNull("departure EK513 should exist", dep);
        assertNull(e.getFlight("EK512"));
        for (int i = 0; i < 5; i++) e.tick();
        assertEquals(1, e.getStats().getLandings());
        assertEquals(1, e.getStats().getDepartures());
        assertNull("a departed flight is no longer active", e.getFlight("EK513"));
        assertEquals(2, e.getFinishedFlights().size());   // the arrival and its departure
    }

    @Test
    public void flightThatCannotLandInTimeIsDiverted() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.closeRunway("30L", -1);
        e.closeRunway("30R", -1);
        e.addArrival(arrival("EK40", "A320", 15, 0, 2));
        for (int i = 0; i < 12; i++) e.tick();
        assertEquals(1, e.getStats().getDiversions());
        assertNull(e.getFlight("EK40"));
    }

    @Test(expected = InvalidFlightPlanException.class)
    public void duplicateCallsignRejected() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK50", "A320", 60, 0, 10));
        e.addArrival(arrival("EK50", "B777", 60, 0, 10));
    }

    @Test(expected = InvalidFlightPlanException.class)
    public void notEnoughFuelToArriveRejected() throws Exception {
        SimulationEngine e = new SimulationEngine(new FcfsPolicy(), 1);
        e.addArrival(arrival("EK52", "A320", 12, 0, 10));
    }

    @Test(expected = SkyControlException.class)
    public void maydayForUnknownFlightRejected() throws Exception {
        new SimulationEngine(new FcfsPolicy(), 1).declareMayday("XX999");
    }

    @Test
    public void departureCallsignIsNextNumber() throws Exception {
        Flight a = arrival("6E0498", "A320", 60, 0, 0);
        assertEquals("6E0499", Flight.departureFrom(a, "Mumbai", 50).getCallsign());
    }

    @Test
    public void priorityPolicyDivertsFewerFlightsInExperiment() {
        List<PolicyExperiment.Result> r = new PolicyExperiment(7, 240, 30).runBoth();
        assertTrue(r.get(1).diversions() <= r.get(0).diversions());
    }
}
