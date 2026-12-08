package com.simoneluconi.betterauto.map.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class LanesTest {
    // Valhalla's OSRM-shaped answer, cut down: a right turn at 48.001,11.0 with three lanes, the two right ones lead
    // that way; a lane-less arrival; lanes at a junction driven through (not the step's maneuver) are not read
    private val osrm = """
        {"code":"Ok","routes":[{"legs":[{"steps":[
          {"maneuver":{"type":"depart","location":[11.0,48.0],"bearing_after":0},
           "intersections":[{"location":[11.0,48.0]},
             {"location":[11.0,48.0005],"lanes":[{"indications":["left"],"valid":false,"active":false}]}]},
          {"maneuver":{"type":"turn","modifier":"right","location":[11.0,48.001],"bearing_after":90},
           "intersections":[{"location":[11.0,48.001],"lanes":[
             {"indications":["straight"],"valid":false,"active":false},
             {"indications":["straight","right"],"valid_indication":"right","valid":true,"active":false},
             {"indications":["right"],"valid_indication":"right","valid":true,"active":true}]}]},
          {"maneuver":{"type":"arrive","location":[11.002,48.001]},"intersections":[{"location":[11.002,48.001]}]}
        ]}]}]}
    """.trimIndent()

    /** North 111 m, then right (east) 149 m. */
    private fun route(kind: ManeuverKind = ManeuverKind.RIGHT) = NavRoute(
        doubleArrayOf(48.0, 11.0, 48.001, 11.0, 48.001, 11.002),
        listOf(
            Maneuver(ManeuverKind.STRAIGHT, "Head north", null, "", "", 0),
            Maneuver(kind, "Turn right", null, "", "", 1),
            Maneuver(ManeuverKind.ARRIVE, "", null, "", "", 2),
        ),
        260.0, 30.0,
    )

    @Test
    fun readsTheLanesAtEachManeuver() {
        val turns = Lanes.parseOsrm(osrm)
        assertEquals(1, turns.size)
        val lanes = turns[0].lanes
        assertEquals(3, lanes.size)
        assertEquals(listOf(LaneDirection.STRAIGHT, LaneDirection.RIGHT), lanes[1].directions)
        assertEquals(listOf(false, true, true), lanes.map { it.valid })
        assertEquals(listOf(false, false, true), lanes.map { it.active })
        assertEquals(90.0, turns[0].bearingAfter, 0.0)
    }

    @Test
    fun attachedToTheSameTurn() {
        val laned = Lanes.attach(route(), Lanes.parseOsrm(osrm))
        assertNull(laned.maneuvers[0].lanes)
        assertEquals(3, laned.maneuvers[1].lanes!!.size)
        assertNull(laned.maneuvers[2].lanes)
    }

    @Test
    fun notOnATurnTheOtherWay() {
        // Valhalla turns left where we turn right: not our lanes
        val left = osrm.replace("\"bearing_after\":90", "\"bearing_after\":270")
        val plain = route()
        assertSame(plain, Lanes.attach(plain, Lanes.parseOsrm(left)))
    }

    @Test
    fun noLanesNoChange() {
        val plain = route()
        assertSame(plain, Lanes.attach(plain, Lanes.parseOsrm("""{"routes":[]}""")))
    }

    @Test
    fun keptOnTheSameRoadsRoute() {
        val laned = Lanes.attach(route(), Lanes.parseOsrm(osrm))
        val fresh = Lanes.carryOver(route(), laned)
        assertEquals(laned.maneuvers[1].lanes, fresh.maneuvers[1].lanes)
        // Another kind of maneuver there is another junction's lanes
        assertNull(Lanes.carryOver(route(ManeuverKind.LEFT), laned).maneuvers[1].lanes)
    }

    private fun lanes(vararg valid: Boolean) = valid.map { Lane(listOf(LaneDirection.STRAIGHT), it, it) }

    @Test
    fun hintSaysWhichLanes() {
        assertEquals(LaneHint(LaneHint.Side.LEFT, 2), Lanes.hint(lanes(true, true, false)))
        assertEquals(LaneHint(LaneHint.Side.RIGHT, 1), Lanes.hint(lanes(false, false, true)))
        assertEquals(LaneHint(LaneHint.Side.MIDDLE, 2), Lanes.hint(lanes(false, true, true, false)))
        assertEquals("lanes_left_2", Lanes.hint(lanes(true, true, false))!!.clip)
        // Every lane, or none: nothing to say
        assertNull(Lanes.hint(lanes(true, true)))
        assertNull(Lanes.hint(lanes(false, false)))
        assertNull(Lanes.hint(null))
    }

    @Test
    fun directions() {
        assertEquals(LaneDirection.SLIGHT_LEFT, Lanes.directionOf("slight left"))
        assertEquals(LaneDirection.U_TURN, Lanes.directionOf("uturn"))
        assertEquals(LaneDirection.NONE, Lanes.directionOf("none"))
    }
}
