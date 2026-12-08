package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.roads.Junction
import com.simoneluconi.betterauto.map.roads.LevelRule
import com.simoneluconi.betterauto.map.roads.RoadSegment
import com.simoneluconi.betterauto.map.roads.TravelDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/** Forks on bridges told as staying up or going down. Invented roads, laid out in metres. */
class BridgeGuideTest {
    private val words = object : BridgeWords {
        override fun stay(side: Int) = when {
            side < 0 -> "Keep left to stay on the bridge"
            side > 0 -> "Keep right to stay on the bridge"
            else -> "Stay on the bridge"
        }

        override fun down(side: Int) = if (side < 0) "Keep left for the ramp down" else "Keep right for the ramp down"
    }

    private val lat0 = 30.0
    private val lon0 = 31.0
    private fun lat(northM: Double) = lat0 + northM / 111_195.0
    private fun lon(eastM: Double) = lon0 + eastM / (111_195.0 * cos(Math.toRadians(lat0)))

    /** A line north from [fromM] to [toM], every 10 m, as latitude, longitude pairs. */
    private fun north(fromM: Double, toM: Double, eastM: Double = 0.0) =
        generateSequence(fromM) { it + 10 }.takeWhile { it <= toM }.flatMap { sequenceOf(lat(it), lon(eastM)) }.toList().toDoubleArray()

    /** A ramp from the junction (500 m north), [deg] to the right, [lengthM] long. */
    private fun ramp(deg: Double, lengthM: Double) =
        generateSequence(0.0) { it + 10 }.takeWhile { it <= lengthM }.flatMap {
            sequenceOf(lat(500 + it * cos(Math.toRadians(deg))), lon(it * sin(Math.toRadians(deg))))
        }.toList().toDoubleArray()

    private val fork = Junction("j", lat(500.0), lon(0.0))
    private val start = Junction("a", lat(0.0), lon(0.0))
    private val end = Junction("b", lat(1000.0), lon(0.0))

    /** The bridge up at level 1 on both sides of the fork. */
    private val bridgeBefore = RoadSegment("bridge1", "Bridge", emptyList(), "motorway", north(0.0, 500.0), emptyList(), junctions = listOf(start, fork), levels = listOf(LevelRule(1)))
    private val bridgeAfter = RoadSegment("bridge2", "Bridge", emptyList(), "motorway", north(500.0, 1000.0), emptyList(), junctions = listOf(fork, end), levels = listOf(LevelRule(1)))

    /** A one-way slip road 30° to the right, up for its first 30%, then on the ground. */
    private val slip = RoadSegment(
        "ramp", null, emptyList(), "motorway", ramp(30.0, 300.0), emptyList(), junctions = listOf(fork),
        levels = listOf(LevelRule(1, 0.0, 0.3)), subclass = "link", oneWay = TravelDirection.FORWARD,
    )
    private val roads = listOf(bridgeBefore, bridgeAfter, slip)

    private fun route(points: DoubleArray, maneuvers: List<Maneuver>) = NavRoute(points, maneuvers, 1000.0, 100.0)
    private fun step(kind: ManeuverKind, index: Int, street: String? = null) = Maneuver(kind, "", street, "", "", index)

    @Test
    fun aForkWithNoStepOnTheBridgeIsAdded() {
        val points = north(0.0, 1000.0)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        val out = BridgeGuide.apply(r, 0.0, 1000.0, roads, words)
        assertEquals(listOf(ManeuverKind.STRAIGHT, ManeuverKind.KEEP_LEFT, ManeuverKind.ARRIVE), out.maneuvers.map { it.kind })
        val keep = out.maneuvers[1]
        // At the fork, 500 m on (a point every 10 m)
        assertEquals(50, keep.beginIndex)
        assertEquals(BridgeMove.STAY, keep.bridge)
        assertEquals("Keep left to stay on the bridge", keep.spokenNow)
        assertEquals("keep left to stay on the bridge", keep.spokenSoon)
    }

    @Test
    fun theRampTakenGoesDown() {
        // Up the bridge to the fork, then down the slip road
        val points = north(0.0, 490.0) + ramp(30.0, 300.0)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), step(ManeuverKind.SLIGHT_RIGHT, 50), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        val out = BridgeGuide.apply(r, 0.0, 800.0, roads, words)
        val exit = out.maneuvers[1]
        assertEquals(ManeuverKind.RAMP_RIGHT, exit.kind)
        assertEquals(BridgeMove.DOWN, exit.bridge)
        assertEquals("Keep right for the ramp down", exit.instruction)
        // Its own step there: nothing added
        assertEquals(3, out.maneuvers.size)
    }

    @Test
    fun theLevelsCorrectANameGuess() {
        // Said "stay on" by the names (the ramp still called the bridge), but the route goes down there
        val points = north(0.0, 490.0) + ramp(30.0, 300.0)
        val guessed = BridgeGuide.withMove(step(ManeuverKind.KEEP_RIGHT, 50), BridgeMove.STAY, words)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), guessed, step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        val exit = BridgeGuide.apply(r, 0.0, 800.0, roads, words).maneuvers[1]
        assertEquals(ManeuverKind.RAMP_RIGHT, exit.kind)
        assertEquals(BridgeMove.DOWN, exit.bridge)
        assertEquals("Keep right for the ramp down", exit.spokenNow)
    }

    @Test
    fun aKeepThatStaysUpStaysOnTheBridge() {
        val points = north(0.0, 1000.0)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), step(ManeuverKind.KEEP_LEFT, 50), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        val out = BridgeGuide.apply(r, 0.0, 1000.0, roads, words)
        assertEquals(BridgeMove.STAY, out.maneuvers[1].bridge)
        assertEquals(3, out.maneuvers.size)
    }

    @Test
    fun onTheGroundNothingChanges() {
        val ground = listOf(
            RoadSegment("s1", "Street", emptyList(), "primary", north(0.0, 500.0), emptyList(), junctions = listOf(start, fork)),
            RoadSegment("s2", "Street", emptyList(), "primary", north(500.0, 1000.0), emptyList(), junctions = listOf(fork, end)),
            RoadSegment("side", null, emptyList(), "primary", ramp(30.0, 300.0), emptyList(), junctions = listOf(fork), subclass = "link"),
        )
        val points = north(0.0, 1000.0)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        assertSame(r, BridgeGuide.apply(r, 0.0, 1000.0, ground, words))
    }

    @Test
    fun aRoadMergingInIsNoFork() {
        // The slip road drawn the other way and one-way toward the bridge: an on-ramp joining it
        val onRamp = RoadSegment(
            "on", null, emptyList(), "motorway", ramp(150.0, 300.0), emptyList(), junctions = listOf(fork),
            levels = listOf(LevelRule(1, 0.0, 0.3)), subclass = "link",
        )
        val points = north(0.0, 1000.0)
        val r = route(points, listOf(step(ManeuverKind.STRAIGHT, 0), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        assertEquals(2, BridgeGuide.apply(r, 0.0, 1000.0, listOf(bridgeBefore, bridgeAfter, onRamp), words).maneuvers.size)
    }

    @Test
    fun byTheNamesAlone() {
        // As Valhalla gives the 6th October Bridge: stay left on it, then the exit off it
        val points = north(0.0, 1000.0)
        val r = route(
            points,
            listOf(
                step(ManeuverKind.STRAIGHT, 0, "كوبري 6 أكتوبر"),
                step(ManeuverKind.KEEP_LEFT, 20, "كوبري 6 أكتوبر"),
                step(ManeuverKind.RAMP_RIGHT, 40, "ميدان عبد المنعم رياض"),
                step(ManeuverKind.SLIGHT_RIGHT, 60, "شارع مريت باشا"),
                step(ManeuverKind.ARRIVE, points.size / 2 - 1),
            ),
        )
        val out = BridgeGuide.byNames(r, words)
        assertEquals(listOf(null, BridgeMove.STAY, BridgeMove.DOWN, null, null), out.maneuvers.map { it.bridge })
        assertEquals("Keep left to stay on the bridge", out.maneuvers[1].spokenNow)
        assertEquals("Keep right for the ramp down", out.maneuvers[2].spokenNow)
        // A keep on a road with no bridge in its name: left as it was
        val plain = route(points, listOf(step(ManeuverKind.KEEP_LEFT, 20, "Via Roma"), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        assertSame(plain, BridgeGuide.byNames(plain, words))
        // A keep from the street onto a bridge: not "stay on" it
        val onto = route(points, listOf(step(ManeuverKind.STRAIGHT, 0, "Via Roma"), step(ManeuverKind.KEEP_RIGHT, 20, "Ponte Vecchio"), step(ManeuverKind.ARRIVE, points.size / 2 - 1)))
        assertSame(onto, BridgeGuide.byNames(onto, words))
    }

    @Test
    fun bridgeNames() {
        assertEquals(true, BridgeGuide.isBridgeName("كوبري 6 أكتوبر"))
        assertEquals(true, BridgeGuide.isBridgeName("6th October Bridge"))
        assertEquals(true, BridgeGuide.isBridgeName("Ponte Vecchio"))
        assertEquals(false, BridgeGuide.isBridgeName("Bridgewater Road"))
        assertEquals(false, BridgeGuide.isBridgeName(null))
        assertNull(BridgeGuide.side(ManeuverKind.LEFT))
    }
}
