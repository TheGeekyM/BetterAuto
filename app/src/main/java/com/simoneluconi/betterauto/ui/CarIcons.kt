package com.simoneluconi.betterauto.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Line icons on a 24x24 grid (same set as the design mockup). */
object CarIcons {
    val Home = icon("M3 11l9-8 9 8", "M5 10v10h14V10")
    val Music = icon("M9 18V5l12-2v13", circle(6f, 18f, 3f), circle(18f, 16f, 3f))
    val Radio = icon(
        "M4.9 19.1C1 15.2 1 8.8 4.9 4.9", "M7.8 16.2c-2.3-2.3-2.3-6.1 0-8.5", circle(12f, 12f, 2f),
        "M16.2 7.8c2.3 2.3 2.3 6.1 0 8.5", "M19.1 4.9C23 8.8 23 15.1 19.1 19",
    )
    val Map = icon("M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11z", circle(12f, 10f, 2.5f))
    val Phone = icon("M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2z")
    val Share = icon("M8.6 13.5l6.8 4", "M15.4 6.5l-6.8 4", circle(18f, 5f, 3f), circle(6f, 12f, 3f), circle(18f, 19f, 3f))
    val Cast = icon("M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6", "M2 12a9 9 0 0 1 8 8", "M2 16a5 5 0 0 1 4 4", "M2 20h.01")
    val Menu = icon("M4 7h16", "M4 12h16", "M4 17h16")
    val Bell = icon("M6 8a6 6 0 0 1 12 0c0 7 3 9 3 9H3s3-2 3-9", "M10.3 21a1.94 1.94 0 0 0 3.4 0")
    val Settings = icon(
        "M4 6h10M18 6h2M4 12h4M12 12h8M4 18h12",
        circle(16f, 6f, 2f), circle(10f, 12f, 2f), circle(18f, 18f, 2f),
    )
    val Layout = icon(
        "M5 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
        "M17 3h2a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
        "M17 13h2a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-2a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2z",
    )
    val Moon = icon("M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z")
    val Sun = icon(
        circle(12f, 12f, 4f),
        "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
    )
    val Previous = icon("M5 19V5", filled = listOf("M19 20L9 12l10-8v16z"))
    val Next = icon("M19 5v14", filled = listOf("M5 4l10 8-10 8V4z"))
    val Play = icon(filled = listOf("M7 4l13 8-13 8V4z"))
    val FastForward = icon(filled = listOf("M2 5l10 7-10 7V5z", "M12 5l10 7-10 7V5z"))
    val FastRewind = icon(filled = listOf("M22 5l-10 7 10 7V5z", "M12 5L2 12l10 7V5z"))
    val Pause = icon(
        filled = listOf(
            "M6.7 4h2.1a1.2 1.2 0 0 1 1.2 1.2v13.6a1.2 1.2 0 0 1-1.2 1.2H6.7a1.2 1.2 0 0 1-1.2-1.2V5.2A1.2 1.2 0 0 1 6.7 4z",
            "M15.2 4h2.1a1.2 1.2 0 0 1 1.2 1.2v13.6a1.2 1.2 0 0 1-1.2 1.2h-2.1a1.2 1.2 0 0 1-1.2-1.2V5.2A1.2 1.2 0 0 1 15.2 4z",
        )
    )
    val Artist = icon("M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2", circle(12f, 7f, 4f))
    val Album = icon(circle(12f, 12f, 10f), circle(12f, 12f, 3f))
    val Chevron = icon("M9 6l6 6-6 6")
    /** A handle to drag a row up or down. */
    val Grip = icon("M5 9h14", "M5 15h14")
    val Back = icon("M15 6l-6 6 6 6")
    val Expand = icon("M8 3H5a2 2 0 0 0-2 2v3", "M21 8V5a2 2 0 0 0-2-2h-3", "M3 16v3a2 2 0 0 0 2 2h3", "M16 21h3a2 2 0 0 0 2-2v-3")
    val UpNext = icon("M3 6h12M3 12h12M3 18h7", "M15 15l6 3-6 3z")
    /** The music page's sections: its home (a grid of tiles), the library (books on a shelf), the lyrics (words in a bubble). */
    val Tiles = icon(
        "M5 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M15 4h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z",
        "M5 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z",
        "M15 14h4a1 1 0 0 1 1 1v4a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-4a1 1 0 0 1 1-1z",
    )
    val Library = icon("M5 4v16", "M9.5 4v16", "M14 4.6l4.6 15")
    val Lyrics = icon("M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M7.5 8.5h9", "M7.5 12.5h5")
    // A hand-held microphone: its round head and the handle
    val Karaoke = icon(circle(15f, 9f, 5f), "M11.5 12.5l-7.1 7.2a1.4 1.4 0 0 0 2 2l7.1-7.2", "M11.5 5.5l7 7")
    val Check = icon("M5 12.5l4.5 4.5L19 7.5")
    val Wireless = icon("M2 9a15 15 0 0 1 20 0", "M5.5 12.5a10 10 0 0 1 13 0", "M9 16a5 5 0 0 1 6 0", circle(12f, 19.5f, 0.6f))
    val Speaker = icon("M11 5L6 9H3v6h3l5 4V5z", "M15.5 8.5a5 5 0 0 1 0 7", "M18.5 5.5a9.5 9.5 0 0 1 0 13")
    /** A sports car from the side, low roof and long hood: the app bar's Vehicle section. */
    val SportsCar = icon("M4.5 16H2v-3l2.5-1.5L8 8h6l3.5 3.5 4 1V16h-2", "M8.5 16h7", "M11.5 8v3.5", "M6 11.5h11", circle(6.5f, 16f, 2f), circle(17.5f, 16f, 2f))
    val Car = icon("M5 16V11l2-5h10l2 5v5", "M3 16h18v2H3z", "M5 11h14", circle(7.5f, 14f, 0.6f), circle(16.5f, 14f, 0.6f))
    val CallEnd = icon(filled = listOf(
        "M12 9.5c-2.6 0-5.1.5-7.3 1.6-.7.3-1.1 1-1.1 1.8v2.3c0 .8.8 1.3 1.5 1.1l2.9-.9c.6-.2 1-.7 1-1.4v-1.6c1-.3 2-.4 3-.4s2 .1 3 .4V14c0 .6.4 1.2 1 1.4l2.9.9c.7.2 1.5-.3 1.5-1.1v-2.3c0-.8-.4-1.5-1.1-1.8-2.2-1.1-4.7-1.6-7.3-1.6z"
    ))
    val CallAnswer = icon(filled = listOf(
        "M20 15.5c-1.2 0-2.4-.2-3.6-.6-.3-.1-.7 0-1 .2l-2.2 2.2c-2.8-1.4-5.1-3.8-6.6-6.6l2.2-2.2c.3-.3.4-.7.2-1-.3-1.1-.5-2.3-.5-3.5 0-.6-.4-1-1-1H4c-.6 0-1 .4-1 1 0 9.4 7.6 17 17 17 .6 0 1-.4 1-1v-3.5c0-.6-.4-1-1-1z"
    ))
    /** The voice assistant can go online (Gemini and Claude) / only the phone. */
    val Cloud = icon("M7 18h10a4 4 0 0 0 .6-7.95A6 6 0 0 0 6.2 9.1 4.5 4.5 0 0 0 7 18z")
    val CloudOff = icon("M7 18h10a4 4 0 0 0 .6-7.95A6 6 0 0 0 6.2 9.1 4.5 4.5 0 0 0 7 18z", "M4 4l16 16")
    val Mic = icon("M12 3a3 3 0 0 0-3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0-3-3z", "M19 11a7 7 0 0 1-14 0", "M12 18v3")
    val MicOff = icon("M9 9v3a3 3 0 0 0 5.1 2.1", "M15 9.3V6a3 3 0 0 0-5.9-.8", "M19 11a7 7 0 0 1-1.1 3.8", "M5 11a7 7 0 0 0 11.6 5.3", "M12 18v3", "M3 3l18 18")
    val Dialpad = icon(
        circle(6f, 4.5f, 1.3f), circle(12f, 4.5f, 1.3f), circle(18f, 4.5f, 1.3f),
        circle(6f, 10f, 1.3f), circle(12f, 10f, 1.3f), circle(18f, 10f, 1.3f),
        circle(6f, 15.5f, 1.3f), circle(12f, 15.5f, 1.3f), circle(18f, 15.5f, 1.3f),
        circle(12f, 21f, 1.3f),
    )
    val Backspace = icon("M21 5H8l-6 7 6 7h13z", "M11 9l6 6", "M17 9l-6 6")
    val Star = icon("M12 3l2.8 5.7 6.2.9-4.5 4.4 1.1 6.2L12 17.3 6.4 20.2l1.1-6.2L3 9.6l6.2-.9z")
    val Clock = icon(circle(12f, 12f, 9f), "M12 7v5l3 2")
    /** A domed mosque with its spire and door: the prayer times. */
    val Mosque = icon("M5 21v-8a7 7 0 0 1 14 0v8", "M3 21h18", "M12 6V3", "M10 21v-3a2 2 0 0 1 4 0v3")
    val Calendar = icon("M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z", "M3 10h18M8 3v4M16 3v4")
    val Weather = icon("M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z")
    val Contacts = icon("M17 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2", circle(10f, 8f, 4f), "M21 21v-2a4 4 0 0 0-3-3.9", "M16 4.1a4 4 0 0 1 0 7.8")
    val Incoming = icon("M17 7L7 17", "M7 9v8h8")
    val Outgoing = icon("M7 17L17 7", "M9 7h8v8")
    val Missed = icon("M4 8l8 8 8-8", "M15 8h5v5")
    val BellOff = icon("M8.7 3.9A6 6 0 0 1 18 8c0 3.2.6 5.3 1.4 6.7", "M17 17H3s3-2 3-9c0-.6.1-1.2.3-1.7", "M10.3 21a1.94 1.94 0 0 0 3.4 0", "M3 3l18 18")
    val Close = icon("M6 6l12 12", "M18 6L6 18")
    val Waveform = icon("M4 10v4", "M8 7v10", "M12 4v16", "M16 7v10", "M20 10v4")
    val Check2 = icon("M4 12.5l5 5L20 6.5")
    /** The check-engine symbol of instrument clusters. */
    val Engine = icon(
        "M8 7h6", "M11 7v2",
        "M5 11h1.5V9H16l2 2h1.5v-1H21v6h-1.5v-1H18v2h-2.5L14 18.5H8.5L6.5 16.5V15H5v1.5H3v-5h2z",
    )
    val Fuel = icon("M4 20V5a1 1 0 0 1 1-1h7a1 1 0 0 1 1 1v15", "M3 20h11", "M4 10h9", "M13 8h2l2 2v7a1.5 1.5 0 0 0 3 0V9l-2.5-2.5")
    val Gauge = icon("M4.5 17a8 8 0 1 1 15 0", "M12 13l3.5-4", circle(12f, 13f, 1.2f))
    val Tire = icon(circle(12f, 12f, 8.5f), circle(12f, 12f, 4f), "M12 3.5v4", "M12 16.5v4", "M3.5 12h4", "M16.5 12h4")
    val Thermometer = icon("M14 14.8V5a2 2 0 0 0-4 0v9.8a4 4 0 1 0 4 0z", "M12 10v7")
    val Door = icon("M5 20V6l9-3v17", "M5 20h14", "M14 6h4v14", "M11 12h.01")
    val Light = icon("M9 18h6", "M10 21h4", "M12 3a6 6 0 0 0-3.5 10.9c.6.5 1 1.2 1 2.1h5c0-.9.4-1.6 1-2.1A6 6 0 0 0 12 3z")
    val List = icon("M9 6h12M9 12h12M9 18h12", circle(4f, 6f, 1.2f), circle(4f, 12f, 1.2f), circle(4f, 18f, 1.2f))
    val Shuffle = icon("M16 3h5v5", "M4 20L21 3", "M21 16v5h-5", "M15 15l6 6", "M4 4l5 5")
    val Repeat = icon("M17 2l4 4-4 4", "M3 11v-1a4 4 0 0 1 4-4h14", "M7 22l-4-4 4-4", "M21 13v1a4 4 0 0 1-4 4H3")
    /** Smart home: a house with three linked nodes inside. */
    val SmartHome = icon(
        "M3 11l9-8 9 8", "M5 10v10h14V10",
        circle(9f, 16f, 1.4f), circle(15f, 16f, 1.4f), circle(12f, 11.5f, 1.4f), "M10.2 14.8l1-2M13.8 14.8l-1-2M10.4 16h3.2",
    )
    val Gate = icon("M3 21V5", "M21 21V5", "M3 8h18", "M3 18h18", "M7.5 8v10M12 8v10M16.5 8v10")
    val Garage = icon("M3 21V9l9-6 9 6v12", "M6 21v-9h12v9", "M6 15h12", "M6 18h12")
    val Lock = icon("M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V7a4 4 0 0 1 8 0v4", "M12 15v2")
    val LockOpen = icon("M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z", "M8 11V7a4 4 0 0 1 7.7-1.5", "M12 15v2")
    val Power = icon("M12 3v8", "M7.1 6.3a7.5 7.5 0 1 0 9.8 0")
    /** A scene: a sparkle. */
    val Scene = icon("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z", "M19 16v4M17 18h4")
    val Up = icon("M6 15l6-6 6 6")
    val Down = icon("M6 9l6 6 6-6")
    val Stop = icon("M7 6h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1z")
    /** Back to the car on the map: a crosshair. */
    val Recenter = icon(circle(12f, 12f, 7f), circle(12f, 12f, 2.5f), "M12 2v3M12 19v3M2 12h3M19 12h3")
    // Maneuvers, as on a road sign: the road coming from below in a bold line, a solid head showing where it goes,
    // the other way at a fork faint
    val TurnStraight = maneuver("M12 21V5", head = "M6 10l6-6 6 6")
    val TurnRight = maneuver("M7 21v-7a5 5 0 0 1 5-5h4", head = "M15 4l5 5-5 5")
    val TurnLeft = maneuver("M17 21v-7a5 5 0 0 0-5-5H8", head = "M9 4L4 9l5 5")
    val TurnSlightRight = maneuver("M9 21v-7l6-6", head = "M10 6h7v7")
    val TurnSlightLeft = maneuver("M15 21v-7L9 8", head = "M14 6H7v7")
    val TurnSharpRight = maneuver("M7 21V6a3 3 0 0 1 5-2l5 6.5", head = "M19 7v6h-6")
    val TurnSharpLeft = maneuver("M17 21V6a3 3 0 0 0-5-2l-5 6.5", head = "M5 7v6h6")
    val UTurn = maneuver("M16 21V9a5 5 0 0 0-10 0v4", head = "M2 12l4 4 4-4")
    val Roundabout = maneuver("M12 13.5V21", "M16.5 4.5L18.5 2.5", head = "M15 1h5v5", faint = listOf(circle(12f, 9f, 4.5f)))
    val KeepLeft = maneuver("M15 21v-7L9 8", head = "M14 6H7v7", faint = listOf("M15 14l4-5"))
    val KeepRight = maneuver("M9 21v-7l6-6", head = "M10 6h7v7", faint = listOf("M9 14L5 9"))
    val KeepStraight = maneuver("M12 21V5", head = "M7 9l5-5 5 5", faint = listOf("M12 16l5-4", "M12 16l-5-4"))
    val RampLeft = maneuver("M16 21V3", "M16 16l-6-6", head = "M13.5 8H8v5.5")
    val RampRight = maneuver("M8 21V3", "M8 16l6-6", head = "M10.5 8H16v5.5")
    val Merge = maneuver("M14 21V5", "M6 21c0-5 8-6 8-10", head = "M9 9l5-5 5 5")
    val Arrive = maneuver("M6 21V4", head = "M6 4h11l-2.5 4 2.5 4H6")
    val Search = icon(circle(10.5f, 10.5f, 6.5f), "M15.5 15.5L21 21")
    /** A parking sign: a P in a rounded square. */
    val Parking = icon("M6 3h12a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3H6a3 3 0 0 1-3-3V6a3 3 0 0 1 3-3z", "M10 17V7h3a3 3 0 0 1 0 6h-3")
    /** The handle a row is dragged by. */
    val DragHandle = icon("M5 9h14", "M5 15h14")
    /** A row picked up with the knob: it moves up or down. */
    val MoveVertical = icon("M12 4v16", "M8 8l4-4 4 4", "M8 16l4 4 4-4")
    /** Voice guidance: only the alerts (the speaker with an exclamation mark), or muted (crossed out). */
    val SpeakerAlert = icon("M11 5L6 9H3v6h3l5 4V5z", "M18 7v6", circle(18f, 17f, 0.6f))
    val SpeakerMute = icon("M11 5L6 9H3v6h3l5 4V5z", "M16 9.5l5 5", "M21 9.5l-5 5")
    val Plus = icon("M12 5v14M5 12h14")
    val Minus = icon("M5 12h14")
    /** A road hazard: a warning triangle with a bump in the road. */
    val RoadHazard = icon("M10.3 4.2a2 2 0 0 1 3.4 0l7.9 13.6a2 2 0 0 1-1.7 3H4.1a2 2 0 0 1-1.7-3z", "M6.5 17.5h2c1-3 6-3 7 0h2")
    /** A speed bump: a hump on the road. */
    val Bump = icon("M2 18h4c2-6.5 10-6.5 12 0h4", "M9 11.5l-1-2M15 11.5l1-2M12 10.5v-2.5")
    /** A pothole: a broken hole in the road's surface. */
    val Pothole = icon("M3 19h18", "M6 14l2-2.5 2 1.5 2-2 2 1.5 2-1.5 2 3", "M6 14c2 2 10 2 12 0")

    /** The AI settings: a big four-point sparkle with curved sides, a small one and a dot. */
    val Sparkle = icon(
        "M10 3c.7 4.2 2.8 6.3 7 7-4.2.7-6.3 2.8-7 7-.7-4.2-2.8-6.3-7-7 4.2-.7 6.3-2.8 7-7z",
        "M18 14.5c.3 1.7 1 2.4 2.5 2.5-1.5.1-2.2.8-2.5 2.5-.3-1.7-1-2.4-2.5-2.5 1.5-.1 2.2-.8 2.5-2.5z",
        circle(18.5f, 4.5f, 0.6f),
    )

    /** The guide: a question mark in a circle. */
    val Help = icon(circle(12f, 12f, 9f), "M9.5 9.5a2.5 2.5 0 1 1 3.5 2.3c-.7.3-1 .9-1 1.7", "M12 17h.01")
    /** Copy: two sheets, one over the other. */
    val Copy = icon("M9 9h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1z", "M5 15H4.5A1.5 1.5 0 0 1 3 13.5v-9A1.5 1.5 0 0 1 4.5 3h9A1.5 1.5 0 0 1 15 4.5V5")

    // The route strip's marks: bolder, simpler shapes that read at 20 dp on a moving map
    /** A speed camera: a modern camera, rounded body and a big lens, its centre filled to read at 15 dp. */
    val SpeedCamera = icon(
        "M3 9a2 2 0 0 1 2-2h2.5l1.5-2.5h6L16.5 7H19a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z", circle(12f, 13.5f, 4f),
        filled = listOf(circle(12f, 13.5f, 1.6f), circle(18f, 10f, 0.9f)),
    )
    /** A fuel pump with its nozzle on the side. */
    val FuelPump = icon(
        "M5 21V5a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v16", "M3 21h13", "M14 10h1.5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 0 3 0V8.5L17 5.5",
        filled = listOf("M7.5 6h4v4h-4z"),
    )
    /** A mosque: the dome with its crescent, a minaret. */
    val MosqueDome = icon(
        "M3 21h18", "M5 21v-6a5 5 0 0 1 10 0v6", "M10 10V7.5", "M18.5 21V9", "M17 9h3", "M18.5 9V6",
        filled = listOf("M10 3.5a2 2 0 1 0 1.6 3.2 1.6 1.6 0 1 1 0-2.4A2 2 0 0 0 10 3.5z"),
    )
    /** The destination: a chequered flag. */
    val FlagFinish = icon(
        "M5 21V4", "M5 4h13v9H5",
        filled = listOf("M5 4h4.33v3H5z", "M13.67 4H18v3h-4.33z", "M9.33 7h4.34v3H9.33z", "M5 10h4.33v3H5z", "M13.67 10H18v3h-4.33z"),
    )
    /** Work: a briefcase. */
    val Work = icon("M4 8h16a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z", "M9 8V6a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2v2", "M3 13h18")
    /** Restaurants: a fork and a knife. */
    val Restaurant = icon("M7 3v18", "M4 3v5a3 3 0 0 0 6 0V3", "M17 21V3c-2 1-3 4-3 8h3")
    /** Directions: a turn arrow in a road sign's diamond. */
    /** The way to go, a navigation arrow pointing up (the GO tile). */
    val NavArrow = icon("M12 3l7 18-7-4-7 4z")
    val Directions = icon("M12 2.5l9.5 9.5-9.5 9.5L2.5 12z", "M9 15v-3a2 2 0 0 1 2-2h4", "M13 8l2 2-2 2")
    /** The map's layers: two sheets stacked. */
    val Layers = icon("M12 3l9 5-9 5-9-5z", "M3 13l9 5 9-5")
    /** The compass: a needle in a ring, north filled. */
    // The climate's: a three-bladed fan, air turning back on itself, the windscreen with heat rising from it
    val Fan = icon(circle(12f, 12f, 1.6f), "M12 10.4C11 7 11.5 4 14 3.5c2.5-.5 3 2.5.5 5.5", "M13.4 12.8c3.4.9 5.8 2.9 5 5.3-.8 2.4-3.7 1.4-4.8-2.4", "M10.6 12.8c-2.5 2.5-5.4 3.5-7 1.6-1.6-1.9.8-3.9 4.5-3.2")
    val Recirculate = icon("M4 15h12a4 4 0 0 0 0-8H7", "M10 4L7 7l3 3", "M3 19h18")
    val Defrost = icon("M3 18c3-2 6-3 9-3s6 1 9 3", "M3 18l1-12h16l1 12", "M8 12c-1-1.5 1-2.5 0-4", "M12 12c-1-1.5 1-2.5 0-4", "M16 12c-1-1.5 1-2.5 0-4")
    val Compass = icon(circle(12f, 12f, 9.5f), "M12 12l-3 5.5L12 16l3 1.5z", filled = listOf("M12 4.5L15 12H9z"))

    /**
     * A roundabout as driven where traffic keeps right (counter-clockwise; mirrored for the other side): the way in
     * from below, the ring, the part driven around it bold, and the exit arrow at [turnDeg] from the way in
     * (0 straight on, 90 right, -90 left, 180 back). One drawing per 15°, kept.
     */
    fun roundabout(turnDeg: Int): ImageVector {
        val step = (Math.round(turnDeg / 15.0) * 15).toInt().let { if (it <= -180) 180 else it }
        return roundabouts.getOrPut(step) {
            val cx = 12f
            val cy = 10f
            val r = 4.6f
            val a = Math.toRadians(step.toDouble())
            val dx = kotlin.math.sin(a).toFloat()
            val dy = -kotlin.math.cos(a).toFloat()
            val ex = cx + r * dx
            val ey = cy + r * dy
            val tx = cx + (r + 5.6f) * dx
            val ty = cy + (r + 5.6f) * dy
            // Around from the bottom, counter-clockwise on screen: through the right side first
            val sweep = ((step - 180) % 360 + 360) % 360
            val driven = if (sweep == 0) 360 else 360 - sweep
            val large = if (driven > 180) 1 else 0
            val arc = if (driven >= 360) "M$cx ${cy + r}a$r $r 0 1 0 0.01 0" else "M$cx ${cy + r}A$r $r 0 $large 0 $ex $ey"
            // The head: a solid triangle at the tip, its corners 40° either side of the way out
            fun wing(side: Double): String {
                val b = a + Math.PI + side
                return "${(tx + 3.2 * kotlin.math.sin(b)).toFloat()} ${(ty - 3.2 * kotlin.math.cos(b)).toFloat()}"
            }
            // The way out stops short of the tip, under the head
            val sx = cx + (r + 3f) * dx
            val sy = cy + (r + 3f) * dy
            maneuver("M$cx 22V${cy + r}", arc, "M$ex ${ey}L$sx $sy", head = "M${wing(0.7)}L$tx ${ty}L${wing(-0.7)}z", faint = listOf(circle(cx, cy, r)))
        }
    }
    private val roundabouts = HashMap<Int, ImageVector>()

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    /**
     * A maneuver: [shafts] in a bold line, the [head] closed and filled (a solid arrowhead, its corners rounded by
     * the same line), [faint] what is not taken (the ring of a roundabout, the other way at a fork).
     */
    private fun maneuver(vararg shafts: String, head: String, faint: List<String> = emptyList()): ImageVector {
        val builder = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (d in faint) {
            builder.addPath(
                pathData = PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black), strokeAlpha = 0.4f,
                strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        for (d in shafts) {
            builder.addPath(
                pathData = PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black),
                strokeLineWidth = MANEUVER_LINE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        val closed = if (head.trimEnd().endsWith("z", ignoreCase = true)) head else "${head}z"
        builder.addPath(
            pathData = PathParser().parsePathString(closed).toNodes(), fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black),
            strokeLineWidth = MANEUVER_LINE * 0.6f, strokeLineJoin = StrokeJoin.Round,
        )
        return builder.build()
    }

    private const val MANEUVER_LINE = 3.2f

    private fun icon(vararg strokes: String, filled: List<String> = emptyList(), thin: List<String> = emptyList()): ImageVector {
        val builder = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        // Faint, under the rest (the roundabout's ring)
        for (d in thin) {
            builder.addPath(pathData = PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black), strokeAlpha = 0.45f, strokeLineWidth = 1.4f)
        }
        for (d in strokes) {
            builder.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        for (d in filled) {
            builder.addPath(pathData = PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black))
        }
        return builder.build()
    }
}

@Composable
fun CarIcon(icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Image(imageVector = icon, contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier)
}
