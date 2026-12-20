package com.simoneluconi.betterauto.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.R

/**
 * The launcher's palette: glass, after the "Square" player the driver likes. A page ([bg], with the cover blurred
 * behind it, see `Backdrop`), panes of frosted glass on it with a hairline edge, floating pills of more opaque glass
 * over content that moves (the map, lists, the cover), and one baby blue for the focus, what is selected and what
 * plays. By night dark glass on a near-black page; by day white glass on a light page. The map follows.
 */
@Immutable
data class CarColors(
    /** The page under everything: opaque. */
    val bg: Color,
    /** Glass: the cards on the page. Translucent, so the page (and the blurred cover) shows through. */
    val surface: Color,
    /** Stronger glass: chips, buttons and cards that sit on [surface]. */
    val surface2: Color,
    /** Hairlines between rows. */
    val line: Color,
    /** Floating glass over content that moves or is busy (the map, lists, the cover): nearly opaque. */
    val glass: Color,
    /** The 1 dp edge every pane of glass has: light by night, a soft grey by day. */
    val glassEdge: Color,
    val text: Color,
    /** Labels and secondary text. */
    val text2: Color,
    /** The knob's ring. */
    val focus: Color,
    /** What is selected or plays: the current section, the progress, the play button. */
    val accent: Color,
    /** Readable on [accent] (and on a [text] fill). */
    val onAccent: Color,
    /** A filled button (the main action, the choice made): the accent by night, light glass by day, never a dark slab. */
    val fill: Color,
    /** Readable on [fill]. */
    val onFill: Color,
    /** Faded behind what is chosen or lit (a chip, a row): the accent by night, a deeper baby blue by day. */
    val highlight: Color,
    /** The map's own colors, fading with the rest. */
    val map: MapColors,
    /** A neon cyan for what glows (the app bar's current section): bright by night, a deeper teal by day to stay readable. */
    val neon: Color = Color(0xFF4FDCEB),
)

/** The driver's main colour: black and white, as the "Square" player's current tab. By night white, black ink on it. */
private val Gold = Color(0xFFF5F5F7)
private val GoldInk = Color(0xFF0A0A0C)

/**
 * The map's colours by night, after Android Auto's immersive view: dusk indigo land, lavender 3D
 * buildings, slate-blue roads with lane lines, teal parks, a glowing blue route.
 */
private val DuskMap = MapColors(
    land = Color(0xFF3B3D68),
    landuse = Color(0xFF41436F),
    park = Color(0xFF2A6A5C),
    tree = Color(0xFF43A882),
    // A deep teal that glows a little along the banks
    water = Color(0xFF12466E),
    waterShallow = Color(0xFF2C86A8),
    waterFoam = Color(0xFF8FD8EE),
    building = Color(0xFF54537F),
    // The same glass as by day, deeper under the dusk sky
    buildings = listOf(
        Color(0xFF4E7FB0), Color(0xFF2FA3B5), Color(0xFF3F86D6), Color(0xFF35A88C), Color(0xFF7A6BD8), Color(0xFFB89A4A),
    ),
    rail = Color(0xFF5A5C88),
    lane = Color(0xFFC4C8F0),
    roadMinor = Color(0xFF5D6295),
    roadMinorCasing = Color(0xFF3B3D68),
    roadMajor = Color(0xFF6C72A8),
    roadMajorCasing = Color(0xFF494C7D),
    motorway = Color(0xFF777EB4),
    motorwayCasing = Color(0xFF52568A),
    boundary = Color(0xFF8A8CC0),
    labelRoad = Color(0xFFE4E6FF),
    labelPlace = Color(0xFFFFFFFF),
    labelMinor = Color(0xFFB7BADF),
    labelMotorway = Color(0xFFFFFFFF),
    halo = Color(0xFF2C2E55),
    route = Color(0xFF4D9BFF),
    routeCasing = Color(0xFF1A56C4),
    routeGlow = Color(0xFF6FB1FF),
    routeShine = Color(0xFFBFE2FF),
    routeDone = Color(0xFF5A5D8C),
    shield = Color(0xFF2E3A73),
    shieldEdge = Color(0xFF8FA3E6),
    puck = Color(0xFFB7BADF),
    turnArrow = Color(0xFFFFFFFF),
    turnArrowEdge = Color(0xFF1A56C4),
    car = Gold,
)

/** The ink on an ambient accent (a colour that follows the sun): dark on all of them, by day and by night. */
internal val AmbientInk = Color(0xFF0A1A24)

val NightColors = CarColors(
    // Grey rather than black, as the driver asked: the ambient accents keep 7:1 on the page, 4.5:1 on the glass (AmbientTest)
    bg = Color(0xFF1E1E22),
    surface = Color(0x14FFFFFF),
    surface2 = Color(0x1FFFFFFF),
    line = Color(0x1AFFFFFF),
    glass = Color(0xC23A3A40),
    glassEdge = Color(0x24FFFFFF),
    text = Color(0xFFF5F5F7),
    text2 = Color(0xFFB9B9BE),
    focus = Gold,
    accent = Gold,
    onAccent = GoldInk,
    fill = Gold,
    onFill = GoldInk,
    highlight = Gold,
    map = DuskMap,
)

/**
 * By day white glass on a light page, Square's look turned light: frosted white panes, dark text, a deeper baby blue so it
 * still reads on white (3.8:1, large text and fills; dark ink on it 4.9:1). The map light.
 */
val DayColors = CarColors(
    bg = Color(0xFFEEF0F4),
    surface = Color(0xB8FFFFFF),
    // Baby blue rather than grey by day, as the driver asked: chips, buttons and cards on a card
    surface2 = Color(0x2689CFF0),
    line = Color(0x1F14161B),
    glass = Color(0xC8FFFFFF),
    glassEdge = Color(0x1F14161B),
    text = Color(0xFF14161B),
    text2 = Color(0xFF5E6470),
    // Black by day, white ink on it
    focus = Color(0xFF1C1C1E),
    accent = Color(0xFF1C1C1E),
    onAccent = Color(0xFFFFFFFF),
    // Filled buttons baby blue by day, dark text on it (11:1)
    fill = Color(0xFF89CFF0),
    onFill = Color(0xFF14161B),
    // Deeper than the chips' baby blue, so the chosen one stands apart (the black accent faded read grey)
    highlight = Color(0xFF4FA8E6),
    neon = Color(0xFF0A8C9E),
    // Clean and light, like the white glass over it: white roads on a pale grey, soft water and parks, the motorways
    // a pale warm tone (a blue one would be taken for the route)
    // Light by day, in full color as Google Maps: warm land, green parks, clear blue water, cream buildings, white
    // streets and highways; the route the same glowing blue (the driver asked for a map app's blue line), deeper so it holds on the white streets
    map = MapColors(
        land = Color(0xFFF5F3EE),
        landuse = Color(0xFFEEEDE6),
        // A game's lawn (the driver asked): a fresh clear green, the trees a deeper one so each stands out on it
        park = Color(0xFFA4E18B),
        tree = Color(0xFF3F9F52),
        // A game's water (the driver asked): turquoise, lighter where it is shallow, a white line of foam at the bank
        water = Color(0xFF4DBDEB),
        waterShallow = Color(0xFFA6ECF7),
        waterFoam = Color(0xFFFFFFFF),
        building = Color(0xFFE9E4DC),
        // Glass towers (the driver asked): ice blue, aqua, sky, mint, lilac and a warm gold one, see-through
        buildings = listOf(
            Color(0xFFA9DDF2), Color(0xFF86E0E6), Color(0xFF86C3FA), Color(0xFF97E6CB), Color(0xFFB7B1F7), Color(0xFFF1D386),
        ),
        rail = Color(0xFFC9CDD2),
        lane = Color(0xFFFFFFFF),
        roadMinor = Color(0xFFC6CCD4),
        roadMinorCasing = Color(0xFFFFFFFF),
        roadMajor = Color(0xFFB0B7C1),
        roadMajorCasing = Color(0xFFFFFFFF),
        // White like the streets, under a darker edge: yellow read as a marked or wrong road (the driver said so)
        motorway = Color(0xFFA2AAB5),
        motorwayCasing = Color(0xFFFFFFFF),
        boundary = Color(0xFF9AA3AF),
        labelRoad = Color(0xFF3E4957),
        labelPlace = Color(0xFF0F1318),
        labelMinor = Color(0xFF6B7584),
        labelMotorway = Color(0xFF14161B),
        halo = Color(0xFFFFFFFF),
        route = Color(0xFF2B7BFF),
        routeCasing = Color(0xFF1557D6),
        routeGlow = Color(0xFF5CB8FF),
        routeShine = Color(0xFF9AD4FF),
        routeDone = Color(0xFF7F8A99),
        shield = Color(0xFFFFFFFF),
        shieldEdge = Color(0xFF9AA6B4),
        puck = Color(0xFF4A5462),
        turnArrow = Color(0xFFFFFFFF),
        turnArrowEdge = Color(0xFF0B3FA8),
        // A deeper baby blue, so it holds on the white streets with its white edge
        car = Color(0xFF4FA8E6),
    ),
)

/**
 * A pane of glass, as the "Square" player draws it: [fill] (a glass token: [CarColors.surface] for cards,
 * [CarColors.glass] for what floats over content) in [shape], a faint sheen fading down from the top and a hairline
 * rim lit from above. Not clipped, so a knob ring drawn outside stays visible.
 */
fun Modifier.glass(shape: Shape, fill: (CarColors) -> Color = { it.surface }): Modifier = composed {
    val colors = LocalCarColors.current
    background(fill(colors), shape)
        .background(PaneSheen, shape)
        .background(PaneRefraction, shape)
        .border(1.dp, Brush.verticalGradient(listOf(PaneRimLight, colors.glassEdge, colors.glassEdge, PaneRimLow)), shape)
}

// Liquid glass, after iOS: light falling on the top of the pane, caught again along its bottom edge, a rim lit on both
private val PaneSheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.16f),
    0.4f to Color.White.copy(alpha = 0.03f),
    1f to Color.Transparent,
)
private val PaneRefraction = Brush.verticalGradient(
    0.7f to Color.Transparent,
    1f to Color.White.copy(alpha = 0.07f),
)
private val PaneRimLight = Color.White.copy(alpha = 0.55f)
private val PaneRimLow = Color.White.copy(alpha = 0.2f)

/**
 * A media key (play, pause, previous, next) as clear glass: what is behind shows through, under a sheen that fades
 * down from the top and a rim lit from above; [tint] (the accent for play) colours the glass lightly. No shadow:
 * under clear glass it would show through as a dark blot. Not clipped, like [glass]: put it after `carClickable`.
 * The sheen and the rim are light falling on the glass, white by day and by night alike; the icon on it takes `text`.
 */
fun Modifier.glassKey(shape: Shape, tint: Color? = null): Modifier = composed {
    val colors = LocalCarColors.current
    val tinted = if (tint != null) background(tint.copy(alpha = KEY_TINT_ALPHA), shape) else this
    tinted
        .background(KeySheen, shape)
        .border(1.dp, Brush.verticalGradient(listOf(KeyRimLight, colors.glassEdge)), shape)
}

private const val KEY_TINT_ALPHA = 0.28f
private val KeySheen = Brush.verticalGradient(
    0f to Color.White.copy(alpha = 0.22f),
    0.5f to Color.White.copy(alpha = 0.04f),
    1f to Color.Transparent,
)
private val KeyRimLight = Color.White.copy(alpha = 0.55f)

/** A road sign on the map (the speed limit): the same by day and by night, like the real ones. */
val SignRed = Color(0xFFD7262E)
val SignWhite = Color(0xFFFFFFFF)
val SignInk = Color(0xFF15181D)

/** Road-number signs, in the colours each country uses (motorway green, state road blue...). */
val ShieldGreen = Color(0xFF00804A)
val ShieldBlue = Color(0xFF1C4BA0)
val ShieldRed = Color(0xFFC8102E)
val ShieldYellow = Color(0xFFF7C600)
val ShieldUkYellow = Color(0xFFFFD200)

/**
 * The map's palette. Each name is a placeholder in `res/raw/map_style.json` ("@water"), so the style
 * file says where a color goes and this says which one; day and night fade like the rest of the UI.
 */
@Immutable
data class MapColors(
    val land: Color,
    val landuse: Color,
    val park: Color,
    /**
     * The trees scattered over parks and woods (a picture drawn by code, laid as a pattern) and the parks' edge: a
     * deeper green than the ground under them. A picture cannot fade: it flips mid-fade, with the text.
     */
    val tree: Color,
    val water: Color,
    /** The band of shallow water along every bank, and the thin line of foam where the water meets the land. */
    val waterShallow: Color,
    val waterFoam: Color,
    val building: Color,
    /**
     * The buildings standing up (3D, from zoom 15) as glass (the driver asked), see-through: one of these picked by
     * each building, low or tall ("@buildingA" to "@buildingF" in the style). Their shade comes from the light.
     */
    val buildings: List<Color>,
    val rail: Color,
    /** The lane lines painted on the bigger roads. */
    val lane: Color,
    val roadMinor: Color,
    val roadMinorCasing: Color,
    val roadMajor: Color,
    val roadMajorCasing: Color,
    val motorway: Color,
    val motorwayCasing: Color,
    val boundary: Color,
    val labelRoad: Color,
    val labelPlace: Color,
    val labelMinor: Color,
    val labelMotorway: Color,
    val halo: Color,
    /**
     * The route line and the maneuver arrow: drawn by code, not in the style file. The driver's baby blue, glowing
     * ([routeGlow], soft and wide under it), edged in [routeCasing]; the part already driven in [routeDone].
     */
    val route: Color,
    val routeCasing: Color,
    val routeGlow: Color,
    /** The light along the route's middle, soft at its edges: the line reads as a lit tube, as map apps draw it. */
    val routeShine: Color,
    val routeDone: Color,
    /** The road-number shield (drawn by code): its fill and edge; the number in [labelMotorway]. */
    val shield: Color,
    val shieldEdge: Color,
    /** The car on the map, its last known place and the other routes offered (greys). */
    val puck: Color,
    /**
     * The next turn's arrow drawn on the road, and its edge: white under a bold deep blue edge, as map apps draw it
     * on their blue route (the driver asked); the edge is what holds it on the light map's white streets.
     */
    val turnArrow: Color,
    val turnArrowEdge: Color,
    /** The car's arrow on the map: the accent by night (the ambient one too), baby blue by day. */
    val car: Color,
) {
    /** The colors by their placeholder names. */
    fun byName(): Map<String, Color> = mapOf(
        "land" to land, "landuse" to landuse, "park" to park, "tree" to tree, "water" to water, "waterShallow" to waterShallow, "waterFoam" to waterFoam, "building" to building,
        "rail" to rail, "lane" to lane, "roadMinor" to roadMinor, "roadMinorCasing" to roadMinorCasing, "roadMajor" to roadMajor,
        "roadMajorCasing" to roadMajorCasing, "motorway" to motorway, "motorwayCasing" to motorwayCasing,
        "boundary" to boundary, "labelRoad" to labelRoad, "labelPlace" to labelPlace, "labelMinor" to labelMinor,
        "labelMotorway" to labelMotorway, "halo" to halo,
    ) + buildings.mapIndexed { i, c -> "building${'A' + i}" to c }

    companion object {
        fun lerp(a: MapColors, b: MapColors, t: Float) = MapColors(
            land = lerp(a.land, b.land, t),
            landuse = lerp(a.landuse, b.landuse, t),
            park = lerp(a.park, b.park, t),
            tree = if (t < 0.5f) a.tree else b.tree,
            water = lerp(a.water, b.water, t),
            waterShallow = lerp(a.waterShallow, b.waterShallow, t),
            waterFoam = lerp(a.waterFoam, b.waterFoam, t),
            building = lerp(a.building, b.building, t),
            buildings = a.buildings.zip(b.buildings) { x, y -> lerp(x, y, t) },
            rail = lerp(a.rail, b.rail, t),
            lane = lerp(a.lane, b.lane, t),
            roadMinor = lerp(a.roadMinor, b.roadMinor, t),
            roadMinorCasing = lerp(a.roadMinorCasing, b.roadMinorCasing, t),
            roadMajor = lerp(a.roadMajor, b.roadMajor, t),
            roadMajorCasing = lerp(a.roadMajorCasing, b.roadMajorCasing, t),
            motorway = lerp(a.motorway, b.motorway, t),
            motorwayCasing = lerp(a.motorwayCasing, b.motorwayCasing, t),
            boundary = lerp(a.boundary, b.boundary, t),
            labelRoad = lerp(a.labelRoad, b.labelRoad, t),
            labelPlace = lerp(a.labelPlace, b.labelPlace, t),
            labelMinor = lerp(a.labelMinor, b.labelMinor, t),
            labelMotorway = lerp(a.labelMotorway, b.labelMotorway, t),
            halo = lerp(a.halo, b.halo, t),
            route = lerp(a.route, b.route, t),
            routeCasing = lerp(a.routeCasing, b.routeCasing, t),
            routeGlow = lerp(a.routeGlow, b.routeGlow, t),
            routeShine = lerp(a.routeShine, b.routeShine, t),
            routeDone = lerp(a.routeDone, b.routeDone, t),
            shield = lerp(a.shield, b.shield, t),
            shieldEdge = lerp(a.shieldEdge, b.shieldEdge, t),
            puck = lerp(a.puck, b.puck, t),
            turnArrow = lerp(a.turnArrow, b.turnArrow, t),
            turnArrowEdge = lerp(a.turnArrowEdge, b.turnArrowEdge, t),
            car = lerp(a.car, b.car, t),
        )
    }
}

private fun manrope(weight: Int) = Font(
    R.font.manrope,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Manrope = FontFamily(manrope(500), manrope(600), manrope(700), manrope(800))

// The palette changes on every frame of a theme fade: a tracked local
// recomposes only what reads it, a static one would recompose the whole launcher each frame
val LocalCarColors = compositionLocalOf { NightColors }

/** Base text style; sizes are in design units (1 unit = 1 px on a 1280x720 screen). */
val CarText = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)

private const val THEME_FADE_MS = 1400

/** The ambient accent's glide to its next colour: once, every few minutes at most. */
private const val AMBIENT_FADE_MS = 2000

/**
 * The ambient look as it is now, not mid-glide: for what is drawn as a picture once per colour (the car's arrow on
 * the map), the Backdrop's Ramadan motif and the iftar countdown. Tracked: only those readers recompose.
 */
val LocalAmbient = compositionLocalOf { AmbientLook.Off }

/** The day's or the night's palette with the ambient accent settled (no fade): for pictures drawn once per colour. */
fun AmbientLook.settled(night: Boolean): CarColors {
    val base = if (night) NightColors else DayColors
    val accent = accent?.let { Color(if (night) it.night else it.day) } ?: return base
    // By day the car on the map keeps its baby blue; by night it follows the accent, as before
    return base.copy(accent = accent, focus = accent, onAccent = AmbientInk, map = if (night) base.map.copy(car = accent) else base.map)
}

/**
 * Day/night palette (the map's too) with a slow fade instead of a flash. Surfaces fade over the whole duration while
 * text flips quickly around the point where the background crosses mid-luminance, so text never fades into it.
 * [ambient]: the accent (and focus) of the "Ambient theme" setting, in its day and night variants, gliding to a new
 * colour over [AMBIENT_FADE_MS]; during Ramadan the page tinted toward teal. The route on the map stays blue.
 */
@Composable
fun CarTheme(night: Boolean, ambient: AmbientLook = AmbientLook.Off, content: @Composable () -> Unit) {
    val progress by animateFloatAsState(
        targetValue = if (night) 1f else 0f,
        animationSpec = tween(THEME_FADE_MS, easing = FastOutSlowInEasing),
        label = "theme",
    )
    val textProgress = smoothStep((progress - TEXT_FLIP_START) / (TEXT_FLIP_END - TEXT_FLIP_START))
    val ambientFade = tween<Color>(AMBIENT_FADE_MS, easing = FastOutSlowInEasing)
    val dayAccent by animateColorAsState(ambient.accent?.let { Color(it.day) } ?: DayColors.accent, ambientFade, label = "ambientDay")
    val nightAccent by animateColorAsState(ambient.accent?.let { Color(it.night) } ?: NightColors.accent, ambientFade, label = "ambientNight")
    val dayBg by animateColorAsState(if (ambient.ramadan) Color(RamadanTint.PAGE_DAY) else DayColors.bg, ambientFade, label = "ambientDayBg")
    val nightBg by animateColorAsState(if (ambient.ramadan) Color(RamadanTint.PAGE_NIGHT) else NightColors.bg, ambientFade, label = "ambientNightBg")
    val ink = if (ambient.accent != null) AmbientInk else null
    val day = DayColors.copy(bg = dayBg, accent = dayAccent, focus = dayAccent, onAccent = ink ?: DayColors.onAccent)
    val dark = NightColors.copy(bg = nightBg, accent = nightAccent, focus = nightAccent, onAccent = ink ?: NightColors.onAccent)

    CompositionLocalProvider(
        LocalAmbient provides ambient,
        LocalCarColors provides CarColors(
            bg = lerp(day.bg, dark.bg, progress),
            surface = lerp(day.surface, dark.surface, progress),
            surface2 = lerp(day.surface2, dark.surface2, progress),
            line = lerp(day.line, dark.line, progress),
            glass = lerp(day.glass, dark.glass, progress),
            glassEdge = lerp(day.glassEdge, dark.glassEdge, progress),
            text = lerp(day.text, dark.text, textProgress),
            text2 = lerp(day.text2, dark.text2, textProgress),
            focus = lerp(day.focus, dark.focus, progress),
            accent = lerp(day.accent, dark.accent, progress),
            // Flips with the text: by day white on the black accent, by night dark ink on the white one
            onAccent = lerp(day.onAccent, dark.onAccent, textProgress),
            fill = lerp(day.fill, dark.accent, progress),
            onFill = lerp(day.onFill, dark.onAccent, textProgress),
            highlight = lerp(day.highlight, dark.accent, progress),
            neon = lerp(day.neon, dark.neon, progress),
            // Labels (and the car drawn on the map) flip with the text, so they never fade into the land
            map = MapColors.lerp(day.map, dark.map, progress).copy(
                labelRoad = lerp(day.map.labelRoad, dark.map.labelRoad, textProgress),
                labelPlace = lerp(day.map.labelPlace, dark.map.labelPlace, textProgress),
                labelMinor = lerp(day.map.labelMinor, dark.map.labelMinor, textProgress),
                labelMotorway = lerp(day.map.labelMotorway, dark.map.labelMotorway, textProgress),
                halo = lerp(day.map.halo, dark.map.halo, textProgress),
                puck = lerp(day.map.puck, dark.map.puck, textProgress),
                // The shield is drawn as a picture: flipped with its number, redrawn a few times rather than every frame
                shield = lerp(day.map.shield, dark.map.shield, textProgress),
                shieldEdge = lerp(day.map.shieldEdge, dark.map.shieldEdge, textProgress),
            ),
        ),
        content = content,
    )
}

private const val TEXT_FLIP_START = 0.42f
private const val TEXT_FLIP_END = 0.58f

private fun smoothStep(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
