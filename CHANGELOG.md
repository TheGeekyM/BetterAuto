# Changelog

Every release has its notes in English. `scripts\release.cmd` publishes the English ones on
GitHub, after `docs/release-intro.md`. New entries go under "Unreleased"; a release moves them under its
version and date.

## Unreleased

### English
- Voice: after «play …» found a song, pausing it no longer makes the assistant say it found nothing; in Arabic, a song not found is no longer announced as a place not found.
- Voice: tapping one of the suggestions under the assistant («شغل …», «اتصل بـ …») does it, instead of closing the assistant.
- Voice: the assistant is friendly without pet names («يا قمر», «يا حبيبي»), in its online answers and in the recorded replies.
- Voice online: a connection to Claude that doesn't open within 3 seconds is tried again (up to twice), for networks that drop many of them, instead of waiting 15 seconds and giving up.
- Voice online: Claude also gets what the phone's own recognizer heard when Gemini heard it differently, and the screen keeps the phone's words; when Claude doesn't answer, it says so instead of "I didn't get that".
- Voice: "hi batata" or the voice button answers with one short word ("aha?", "mmm?"), as Siri does, instead of a whole greeting.
- "Play" with no player open starts the one you listened to last (it asked the first pinned app), through the phone's own media key, which Android lets start from the background; on Xiaomi phones that player needs Autostart allowed.
- The phone's screen on the car works with the phone locked in its holder: Android 14 and later refused to turn the screen on, so the car got no picture and the connection dropped.
- Home: the music and radio cards' previous, play and next buttons are bigger, with room between them (also on the radio page), and never pushed out by a long title; the song's title on the home card is smaller.
- Voice, Auto: a fixed command (play, pause, next, the A/C…) heard online runs as soon as Gemini has the words, without waiting about 2 s for Claude.
- "Batata" said on its own wakes the assistant in a car with road or A/C noise too: the steady background no longer counts as other speech around the word.
- Map: the N button (north up or the way the car goes) now also turns a map moved by hand: to north where it is, or back to the car with heading up.

- Map: a fourth 3D car, a white SUV (Settings > Map > Your car on the map, or a long press on the car); with your own photos of the car in the build, the black and white SUVs are those photos, on the map and on the Vehicle page. With your own 3D models in the build (`scripts/render_model.py`), three more cars on the map, a sports coupé, a muscle car and a race car, standing on the map as seen from its camera, the side that faces it as the car turns (72 views); and on the Vehicle page one of your own 3D cars (Settings > Vehicle > Car on the Vehicle page: sports coupé, muscle car or race car) all the way round and from level to above: drag it sideways to turn it, up and down to look from higher or lower.
- Vehicle page: three columns of cards, the car from above (a photo of your own car when the build has one, black or white as the car chosen for the map, else a 3D render) with the tyre pressures beside it, its status (ready, last known, or the faults, a tap away), speed and fuel and "All data"; position and navigation (coordinates, accuracy, heading, satellites) and the last trip; and from "My car" where it is parked and for how long, today's score on a ring, the next service, with "My car" for the lists. Shown also before any car has connected.
- Music page: the cover in a glass frame with a "NOW PLAYING" tab, the progress as a sound wave lit up to where the song is (a shape of its own, not the song's audio), elapsed, left and total times, and a round glowing play button; the cover is round, with rays of dots around it while a song plays, violet to cyan-blue, each as long as its band of the sound, band by band (Android's visualizer on the player's audio session; on their own when the phone gives no levels).
- The phone app follows the Theme setting too (Night is dark, Auto dark from sunset to sunrise), not only the phone's dark mode; Auto starts dark at night from the first moment instead of fading in from light, and (Android 12+) the app's very first frame is dark too.
- Map: the buttons at the right in one tall glass pill split by thin lines, the way up a compass's N under a red tip; the chips Home, Work, Gas, Restaurants, Parking, Mosques then "Ask AI"; the search says "Where to?"; the places around have a blue GO tile; the search, chips and buttons are clear glass like the app bar, the map showing through (the buttons darker while driving, over a busy map).
- Phone page: redesigned. No panel of its own, on the same blue background as music and radio; the tabs on a line, the open one a glowing glass pill; calls and contacts as rows split by thin lines, each with a round green call button (outgoing calls marked green). On a wide screen the keypad puts the number big on the left, the contacts whose number holds it under it, and the keys on the right with the call button between "+" and delete.
- Music page: the full player fills the whole screen with a still background: a glowing wave, on dark blue by night and on pale grey-blue by day; the radio and phone pages have the same.
- The app bar is clear glass, the page showing through it, instead of dark glass; the current section is its icon alone, glowing baby blue; the Vehicle section's icon is a sports car from the side.
- Voice assistant: a new look: "Listening…" and "How can I help you?" over the ring, a glowing globe of light ribbons and orbits in a target, turning slowly, its heart pulsing and swelling with the voice, sparks round it, what to say as pills, and a Close button; by day on a light screen with a pale globe and dark words.
- Radio page: redesigned after the music page: the picture round in a round glass frame, rays of dots around it following the sound while it plays, a star for favourite stations, the frequency (when the name says it) and place, a wave lit while it plays, a glowing play button; filters over the list (All, Favorites, Quran, Music, Sports), the stations as glass cards, the one on air ringed in blue; the same background over the whole screen as the music page.
- Climate: "Keep the cabin at" (Smart by default: the temperature picked from the weather outside, 22° when mild, up to 25° in a heatwave and 24° in the cold, followed as it changes; Settings > Vehicle, and a tile on Home): with Open Headunit, every drive turns the climate on at that temperature in the car's AUTO, and puts AUTO back on if the cabin stays more than 2° off for 5 minutes with it off. The "cool it down?" offer is not made while it is on.
- Home: the radio sits under the music player, and with our head unit (Open Headunit) two climate tiles beside it and a strip along the bottom: temperature, A/C, Auto, fan, recirculation, front defrost and the volume (a tap along its bar sets it there); without the car the strip stays, dimmed, saying "Connect to the car".
- Home: always the map with the music player and the radio beside it, a little narrower; the layout button, holding a widget and the home settings no longer rearrange it. A finger now moves and pinches the home's map, which comes back to the car when left alone.
- Theme "Auto": without the car's night signal (the preview on the phone) it now turns dark from sunset to sunrise, instead of following the phone's dark mode.
- Wake word: just "batata" now starts the assistant, said on its own after a moment of quiet; "hi batata" and "hey batata" work as before (the one to say with music or talk on).
- Light mode: buttons, chips and the car's arrow on the map are baby blue instead of grey.
- Along a trip the map comes a little closer instead of moving out.
- Bridges stand out on the map: drawn over the roads under them, with their edges and a shadow, and the
  map leans back a little more along a trip, after Android Auto's immersive view.
- The next turn's arrow redesigned, like a road sign: a bold line with a solid head, white on the route's deep
  blue (black, or white by night, as the turn comes), clear in light mode.
- Along a trip on the map the app bar slides away after 5 seconds; a touch or the knob brings it back.
- Places on the map as modern pins: a coloured badge per kind (food, shops, fuel, health…) with a white symbol.
- Towers drawn at most 40 m tall, so on the tilted map they no longer hide the road beside them.
- Buildings in toy colours, like a city-building game: each one coral, butter, mint, sky, lilac or peach (deeper
  jewel tones by night), under a white light so the colours come out true.
- The route a bold glowing blue line, lighter along its middle with white arrowheads moving forward, as map apps draw it; places as teardrop pins;;
  the map's names a little smaller, roads and places in a lighter face.
- Water as in a game: turquoise, lighter in the shallows along the banks, a line of foam at the shore, swells and
  sparkles that shimmer as two sheets drift past each other.
- Parks and woods clearer: a fresh green lawn with a darker edge and single round trees scattered over it, in place
  of one flat green block.
- Speed cameras on the map as a modern pin: dark with an orange edge and a white camera, in place of the square sign.
- Where the route is slow or jammed the whole line is orange or red, with a darker edge and a glow of the same
  colour, no longer a stripe inside the blue.
- Voice: "شغل عمرو دياب" now plays on YouTube Music, which ignored the request: the song is looked up on YouTube and
  opened in the app (which comes up on the phone).
- Voice: "شغل الأغاني" (no song named) through the online assistant resumes the player instead of searching for "songs".
- Buildings as glass towers: see-through aqua, blue, mint and lilac walls with a bright roof edge.
- Roads by day are grey asphalt between white kerbs, with white lane lines, also down the middle of the
  secondary roads; highways a little darker than streets.
- Re-center on the map at the bottom centre, where the road's name is, instead of beside the zoom buttons.
- The turn's arrow drawn on the road: white under a bold blue edge, half as wide as before (it covered the whole
  road), its line edged like its head.
- The route now starts right under the car as it glides along; a short piece no longer trails behind it.
- A more 3D map, after Apple Maps: woods and parks stand up as green tree canopy beside the 3D buildings (both
  under the 3D buildings switch), and the buildings stand up from a little further out.
- Glassier, after iOS's liquid glass: the floating panes (app bar, players, map buttons and panels) more see-through,
  with light on their top and caught again along the bottom edge. By day the map's filled buttons (route choices,
  search, the chosen stop, lane, hazard choice, Done) are light glass with dark text instead of black slabs; the text
  on the accent no longer stays dark by day (it was black on black).
- Calls through the car with Open Headunit: when the head unit leaves its Bluetooth channel out (it does when it
  cannot read its own Bluetooth address), a wireless session keeps the phone connected to the car for calls all the
  same, through the Bluetooth link the session came by, or over USB the head unit saved for wireless (connected by
  the phone itself with Shizuku; without it a
  notification, "Calls won't reach the car", opens Bluetooth to connect the car with one tap).
- Music > Car audio: Auto, Bluetooth or Through BetterAuto. By Bluetooth (Auto's choice whenever the phone has a
  Bluetooth audio link) the music is left on the phone's Bluetooth to the car, nothing copied and the phone not
  muted: the car plays it as its own Bluetooth music, shows the song in front of the driver and its wheel keys skip
  songs; no more sound on the phone and the car together.
- The home screen as the latest Android Auto: the map fills the whole screen and the app bar, the status bar and the
  widgets float over it (the top bar only its icons, no box); the map widget is a borderless window onto it, with
  the car framed inside. A swipe right tucks a widget away to the right edge, a strip of it left to swipe it back. The
  theme is night unless you choose day or Auto, its glass grey instead of black (the top buttons too). A trip zooms
  out a little less (0.6 of a zoom level instead of 1).
- The Map screen the same way: the map fills the whole screen, edge to edge with no border or rounded card, the app
  bar and the top bar's icons floating over it (no time or date there), and the car framed beside the app bar.
- The route choices' "Keep" button is grey like the choices beside it, no longer black by day.
- The map looks like Android Auto's new immersive view by night (by day it stays light, in full color): dusk indigo land, lavender 3D buildings lit
  from above, slate-blue roads with dashed lane lines on main roads and motorways, teal parks, and the route as a
  glowing cyan line one lane wide; the camera leans further back along a trip (55°).
- A new look after the "Square" player: black and white in place of the baby blue (white by night, black by day:
  progress, the play button, what is selected), every glass pane with a rim lit from above and a faint sheen, darker
  glass by night, and the app bar like Square's tab bar (the current section bright on a lit blob of glass). The map's
  route stays blue; the Ambient theme keeps its colours.
- The cast button asks first: a card over the dimmed screen, "Show the phone screen on the car?", with Cancel and
  Show on the car (the knob starts there; Back or a tap outside cancels).
- More of the assistant in its own recorded voice (Autonoe), with no Gemini request: the greeting (صباح الخير /
  مساء الخير), speed cameras (رادار + the distance + the limit), the rest, drowsiness and low-fuel reminders and their
  questions. They were spoken by the phone's voice once the free Gemini key's few daily voice requests were spent.
- The music player follows whichever app starts playing (Square, YouTube Music, YouTube...), as a car's Bluetooth
  does: switching apps on the phone no longer leaves the player on the old one.
- The phone's screen on the car comes back by itself after the head unit starts the link over, and the car goes
  back to the launcher (not a frozen picture) when the screen sharing is stopped on the phone.
- Fixed: asking for the phone's screen on the car more than 5 minutes after the car audio consent stopped the
  capture, and the car's sound with it (Android's limit on a consent that made no display yet).
- A head unit that starts the link over about once a minute no longer drops the car after 5 times: only quick
  restarts in a row count.
- Trip start, as in Google Maps: the route card shows the route taken first, its time big in green with the
  distance ("32 min (21 km)") and why it is the best one, then the other routes. The destination has a red marker
  on the map that drops in and pulses.
- The route line and the turn arrows on the map are as wide as the road they follow at every zoom, as in Google
  Maps.
- Along a trip the map stays a step farther out, to see more of the way: it no longer zooms in as the trip starts.
- Places on the map (cafés, shops, mosques…) show their icon alone, without the circle around it; restaurants and
  shops in colour (orange fork and knife, purple cart).
- The junction close-up shows the whole way in: the car on it is where the real one is from the moment it appears,
  the view follows it up the road and stops at the junction, framed closer; the turn and distance stay on the turn
  card instead of being shown twice.
- Your car on the map can be a 3D car instead of the arrow: a red sedan, a black SUV or a white sports car, rendered
  from 3D models with light, reflections and a shadow; from above on a flat map, from behind and standing up while the
  map leans back along a route: hold a finger on it on the map to choose
  (also in Settings > Map).
- The junction close-up keeps the junction and the way to take in view from far back, the car on its way in, and
  shows more of the road after the turn.
- The trip at the bottom is one compact sheet: time, distance and arrival, and while other routes are offered,
  each as a chip ("+4 min", "−9 min") with a Keep button.
- The other routes offered at the start of a trip are dimmed on the map, each with a bubble saying the minutes it
  adds or saves ("+5 min", "−9 min").
- Rain radar on the car's map: the last hour of rain (RainViewer) loops softly over the map, refreshed every
  10 minutes.
- At night the home screen's background is a starry sky with the moon in tonight's real phase.
- Arrival: a burst of confetti, and a line about the trip (your fastest drive to this place, or your Nth trip here).
- Roundabouts: the turn arrow on the card and on the car's dashboard shows the real exit (way in, the part driven
  around and where you leave), not one fixed picture for every exit.
- U-turns: the map arrow draws a clear U instead of a line back over itself, and the card's U-turn icon turns to
  the left side where traffic keeps right.
- The sea, lakes and wide rivers on the map look like water: small light wavelets that sway slowly.
- Long press on the map drops a pin, as in Google Maps: a card with the street or area, its address and how far,
  and Go (during a trip: a stop or the new destination). A tap on the map, Cancel or Back puts it away.
- The pin's card also saves the place as Home or Work, shares it (name and map link, from the phone's share sheet),
  and lists the 2 nearest gas stations, parking or restaurants around it, each a tap to go. The pin is a red map
  marker.
- A place shared to BetterAuto on the phone while the car shows it becomes a pin on the car's map, to look at
  before going.
- Speed cameras: over the camera's limit (by more than 5 km/h) within 300 m of it, a loud chime, once per camera.
- Parked car (phone app): a photo of the spot (floor, pillar number), taken with the camera app; tap to see it full
  size. It goes when the car is parked again or forgotten.
- Fuel log (phone app, Drives): type each fill-up (amount, litres if known); this month's spend and the fuel cost
  per km, worked out from the fill-ups and the trips between them.
- Map search in the car remembers what was searched: before typing, the side beside the keyboard lists the recent
  searches (a tap searches again) and the recent places, instead of staying empty.
- The phone section in clear glass: the tabs one glass bar with the open one tinted, recents, favorites and contacts
  as glass with a green call lens, and a dialer of round glass keys with their letters (2 ABC...).
- Fixed: a contact with the same number saved twice crashed BetterAuto when opened; the number shows once
  (a contact left with one number calls it at once, as any other).
- Play, pause, previous and next look like clear glass: see-through, with a light sheen and a rim lit from above, play
  lightly tinted in the accent colour, in the music player, the radio, the mini player and the karaoke screen.
- New home page in the phone app: a glass sidebar (Home, Drives, Setup, Settings, Help) instead of one long page,
  each section a few cards with its own scroll; a dot on Setup while a step is left. Closed, the sidebar is one menu
  button at the top left; it opens over the page with the sections' icons and names, lines between the groups; a
  pick or a tap beside it closes it. Buttons are glass. The cards' round icons are
  clear glass, tinted when on (connected, a trip planned, the car parked); the trip tiles are glass too.
- The music player shows "YouTube is playing on the phone" (or another video app) while one plays in front on the
  phone, with a "Show on the car" button: YouTube has no media session while open, so it never showed before.
- The phone screen button without the screen capture consent asks for it on the phone, says so on the car, and shows
  the phone's screen by itself once it comes (no second tap).
- The driving score counts speeding against the limit the speed sign shows: on a street with no posted limit, the
  guess chosen in Settings (by road type, now also unclassified streets at 50 km/h), as the over-the-limit chime does.
- Drives on the phone: this week's kilometres as a bar per day, under the totals.
- The phone app's Settings section has quick switches: phone screen button, wake phrase, music when connected, the
  driving score at the arrival.
- A card on the phone's home page says when the Gemini voice is out of credits and the phone's voice speaks instead.
- Driving score: "Over the limit" shows "–" for a week with no road of known limit driven, as idling does without
  the car's rpm, instead of a 0 that looked measured.
- The map's names (places, streets, points of interest) are about 15% smaller.
- Speed cameras in the route's side strip and in the camera alert have a modern camera icon (a rounded body, a big
  lens).
- Phone screen on the car (Settings → Music, on by default): a button in the app bar shows the phone's screen on the
  whole car screen, to watch YouTube or a film, through the screen capture consent the sound already uses. It shows
  the phone as it is, like QDLink: upright in the middle, wide when the phone turns (a video full screen). With
  BetterAuto turned on in the phone's Settings → Accessibility the car's touch screen works on the phone (taps, long presses, swipes); "Back to BetterAuto" at
  the top or the car's Home key bring the launcher back. Nothing opens on its own: a video playing on the phone
  leaves the launcher alone. Apps that protect their picture show black.
- The video to the car is capped at 30 fps, which roughly halves the data and the acks on the USB link and gives a
  slow head unit more headroom. It is smooth for a car screen and what most head units run anyway.
- Auto climate (Settings → Vehicle, on by default): at the start of a drive, when the cabin is hot or cold, the A/C
  is offered by voice ("The cabin is 41° — cool it down?") and set only if you say yes or tap, to a comfortable target
  nudged by how hot or cold it is outside. Cars whose head unit shares the climate; it waits for the arrival brief first.
- The log says who played or paused the music: the player's own reason (a command, the phone's audio focus, the
  audio output going away, the end of the track), whether BetterAuto sent it and from where, and whether the phone's
  media was also on a Bluetooth link to the car, whose own play and pause can fight BetterAuto's.
- A head unit that starts over on the same cable (OpenHeadunit on a Geely does, a few seconds into a session) now gets a
  new session at once instead of losing the connection: its new handshake was answered by the old session, failed, and
  the car reset the USB link, often several times in a row before a session held.
- A guide in the app (phone app, first card: "Guide · الدليل"): every feature as a card, grouped (voice assistant,
  music and radio, navigation and map, calls and messages, the car, assistant and safety, the look), with what it does,
  where it is turned on (the setting's path) and the exact words to say, Egyptian Arabic first, then English, each in a
  chip that copies it; phrases only the online assistant understands are marked "online". A search box filters by any
  word. Every phrase listed is checked by a test against the parser that hears it. In the car, "What can I say?"
  (Settings, or say "إيه اللي أقدر أقوله؟" / "what can I say") opens the phrases big, a card per chapter, in the
  voice language, while the car stands; a press on a card starts the assistant. While driving the assistant says
  three examples for the screen you are on instead. After an install or an update the phone app shows once what is
  new since you last looked.
- A new look for the map, glass in baby blue like the rest of the car screen: by night deep navy land, quiet water,
  muted roads that take a soft baby blue the bigger they are, light names; by day a clean light map under the white
  glass. Street names bigger and bold, road numbers on a shield. The route glows baby blue (a soft light under a bright
  line) with a gentle flow along it while the car moves; the part already driven turns grey. Google's traffic on it,
  amber where slow and red where jammed. Close in, buildings stand up in 3D, softly shaded (Map > More options > 3D
  buildings). While a route is followed the map tilts and looks ahead (Map > Tilted view while navigating); otherwise,
  and far out, it stays flat. The car is now a smart arrow in baby blue, edged dark and softly glowing, that lies on
  the road when the map tilts; standing for a few seconds it becomes a dot with a small point toward the heading; dimmed
  with a slowly pulsing glow while its position is estimated (a tunnel), hollow and grey when it is only the last one
  known; a light ring around it when the GPS is vaguer than 15 m. With Map > Speed cameras on, the cameras along the route (or around the
  car) show on the map. Names in Arabic (where the map has them) when the phone or the voice is in Arabic.
- Navigation panels on the map (each a setting under Map, on by default): before a motorway exit, a fork, a roundabout
  taken at its third exit or later, or lanes that split, a junction close-up within 400 m: the junction drawn as a
  sign (the branch to take in blue, the other roads around it), the lanes' arrows when the route has them, and the
  distance counting down; gone after the maneuver. A route strip along the map's edge (down the side of a wide screen,
  across the top of a narrow one): the rest of the route from the car to the destination with the traffic, the stops,
  the next fuel station on the way, around prayer time the next mosque on the way (one search per trip), the speed
  cameras, and the arrival time; a tap on a mark says what it is and how far, and a station or a mosque can be added as a stop. Within
  300 m of the destination an arrival card: the place, the three nearest car parks with their distance (a tap drives
  there) and "Done", which ends the guidance.
- Messages and the trip, by voice: "send my ETA to Sam", "tell Mom I'm on my way", "ابعت لماما إني جاي" sends a short
  message with the live arrival time ("جاي بعد ٢٠ دقيقة 🚗", "On my way, about 20 min 🚗", the arrival time too on a
  longer drive) through the person's chat when it is open in the car, else by SMS (allowed once on the phone:
  Settings > Notifications and calls > Auto-reply text); a name only like the one said is confirmed first, and with no trip on
  it says so. "Take me to the location Ahmed sent", "وديني للوكيشن اللي أحمد بعته" drives to the newest location in
  that person's (or anyone's) messages of this drive: Google Maps links (short ones followed), geo: links,
  coordinates, a place WhatsApp names; when WhatsApp's pin doesn't say where in its notification, it says so. The
  messages are kept in memory for the drive only. Both work online too.
- Auto-reply while driving (Settings > Notifications and calls, off by default): when a contact writes while the car
  is moving and you don't reply by voice within a minute, the chat gets "بسوق دلوقتي، هكلمك لما أوصل 🚗" ("I'm driving
  right now, I'll call you when I get there 🚗", or your own text, typed on the phone). Once an hour per person, 1:1
  chats only: never groups, unknown numbers or verification codes; a "no" to the reply question sends nothing. Every
  auto-reply is in the log (without who or what).
- Car care (each part a setting under Vehicle; the service items, fuel price and tank size in the phone app under
  Settings > Vehicle > Car care):
  - Tyre alerts: while driving the tyres are checked at the start and every 2 minutes (the head unit's tyre data with
    Open Headunit on a Geely, else the pressures the car shares); a tyre under the threshold (2.0 bar / 29 psi by
    default; 1.8 to 2.4 under More options) or warned about by the car is said once per drive ("الكاوتش الأمامي
    اليمين ناقص هوا (١٫٧ بار)"), a fast leak (the car's flag, or 0.3 bar lost since the drive's highest) again every
    5 minutes, and a tyre light in the status bar opens the vehicle screen, where a chip says which. No data, nothing.
  - Service reminders: oil change every 10,000 km by default, tyre rotation and brake check optional, each with its
    own distance and days; within 500 km of due, or overdue, the assistant says it at the start of a drive, at most
    once a day ("فاضل ٥٠٠ كيلو على تغيير الزيت", "معاد تغيير الزيت عدى بـ٢٠٠ كيلو"), and the vehicle screen shows it.
    "Done today" records the current odometer and date. Without the car's odometer, by date.
  - Trip log: every car session kept as a drive on the phone (time, distance from the odometer or the GPS track,
    average speed, fuel from the tank level or the car's consumption, cost at the fuel price: 15.75 EGP per litre by
    default, tank 45 l), the latest 500, a session after a dropped link joined to the same drive, no positions kept.
    The phone app's "Trips & fuel" card has today / this week / this month (km, hours, litres, EGP) and the recent
    drives. By voice: "مشيت كام النهارده؟", "صرفت كام بنزين الشهر ده؟", "how far did I drive this week?" (also
    through the online assistant).
  - Driving score: every drive gets a score from 0 to 100, kept with it in the trip log, from what the car and the
    map tell: harsh braking (more than 3 m/s² over a second) and harsh acceleration (2.7 m/s²) from the change of the
    car's speed, else the GPS's (checked: a GPS jump, a vague fix or a switch between the two counts nothing), time
    over a known limit by more than 5 km/h, and idling beyond 2 minutes per stop when the car shares its rpm; per 10
    km and per hour, so a long drive isn't punished for its length. Nothing is said or chimed when a harsh brake or a
    speeding happens: it is only counted (and logged). After a
    drive of more than 5 km, at the guidance's arrival or with the car put in P, the assistant says it once ("مشوار
    هادي يا سام، سكورك ٩٢", "سكورك ٧٤: فرملت جامد ٣ مرات، حاول تهدي شوية"; a setting under Vehicle, on by default).
    The phone app's "Driving score" card has this week's score (weighted by distance), the change from last week,
    the harsh brakes and accelerations, the minutes over the limit and idling, and one or two tips for the weakest
    area. By voice: "سكوري كام الأسبوع ده؟", "what's my driving score?" (also through the online assistant).
- Offline map of Egypt (phone app, Settings > Map > Offline map): the whole country (zoom 6 to 10, about 1,500 tiles
  and 16 MB at zoom 10) and Cairo & Giza in full detail (every street and building, drawn to zoom 16; about 900 tiles,
  25 MB), with the size shown before downloading, the progress, Wi-Fi only (on by default) and delete. The car's map
  then works with no network there. Within OpenFreeMap's terms for offline downloads (at most 3,000 tiles or 50 MB
  each, 4 requests at a time): the whole country in full detail would be about 370,000 tiles. While an area is kept,
  the map stays on the week's map data it was downloaded from; delete and download again to update it.
- Faster route alerts (Map > Faster route: Ask, Switch, Off): with Google's traffic, when the 5-minute check finds other
  roads at least 5 minutes faster (Faster by at least: 3, 5 or 10 min), the assistant asks "Traffic ahead: there's a
  route 7 minutes faster. Shall I switch?" ("في زحمة قدام، فيه طريق أسرع بـ٧ دقايق، أغيّر؟") and listens: "yes" takes it, "no"
  keeps the route and the same saving is not offered again. Before, a route 3 minutes faster was taken without asking.
- Rain on the route (Map > Rain on the route, on by default): while navigating, Open-Meteo's forecast at the start,
  middle and destination for when you'll be there, when the trip starts and every 30 minutes; likely rain (60 % or
  1 mm) is said once per trip ("متوقع مطر على الطريق قرب طنطا الساعة ٥").
- Radio: a Quran group first in the station list, "القرآن الكريم" / "Quran" above it and "Egypt" above the other
  stations: Egypt's own Quran stations (by name or tag) and the directory's stations tagged "quran" (reciters'
  channels, other countries' Quran radios), Egyptian first, then Arabic, then the most voted. By voice: "شغّلي إذاعة
  القرآن", "play the Quran radio" tunes in to the top one (also through the online assistant).
- Updates from GitHub releases (phone app, Settings > Advanced > Updates): the repository (TheGeekyM/BetterAuto by
  default), an optional token for a private one (kept encrypted on the phone), "Check now", and a daily check on
  Wi-Fi that downloads a newer build and says "Update ready" in a notification. The APK is installed only if it is
  this app, newer, and signed with the same key as the installed one; Android asks before installing, and never
  during a car session. `scripts/publish-release.sh` builds and publishes such a release (tag
  `v<version>-<code>`, asset `BetterAuto-<version>-<code>.apk`), and refuses a public repository when the APK carries
  your own keys or voice clips.
- Calling by voice finds names spelled loosely: a name saved in Latin letters when the Arabic recognizer writes it in
  Arabic ones ("كول يورتي", "اتصل بيورتي" find "Yorty ❤️") and back ("call Ahmed" finds "أحمد"), also when the online
  assistant hands back the name as heard; emoji, symbols and fancy fonts in the saved name, a slip or a nickname
  ("Yorti", "Alex" for "Alexandra"), "now" or "please" after it. A name found only by its sound, or a slip, is
  confirmed before dialling; two names that fit about as well are both offered.
- Hands-free "hi batata" (Settings > Voice > Wake phrase, off by default): while a car screen is up the phone's
  microphone listens, offline (Vosk with its small English model, nothing is sent), and the phrase starts the voice
  assistant as the mic button does, greeting included. It lets the microphone go during calls, while the assistant
  listens or a message is read, and doesn't count what it hears while BetterAuto's own voice, sounds or a navigation
  prompt play. Wake phrase sensitivity (More options): Strict, Normal, Eager. The recording screen of the earlier
  builds is gone, and the recordings with it. The APK is about 50 MB bigger (the speech model), and the model is
  unpacked once on the phone (about 70 MB) the first time it listens.
- A driving assistant, a few spoken words at the right moment (the assistant's Gemini voice online, else the phone's,
  in Egyptian Arabic or English as the voice language), each one with its own setting:
  - At the start of a drive (not when the car reconnects within 10 minutes): a greeting for the time of day with
    your name, the temperature outside as the car says it, your next appointment today and, when you usually drive
    to work or home at this time, how long the road takes ("صباح الخير يا سام، الجو ٢٤ درجة، وأول ميعاد الساعة ١٠،
    والطريق للشغل ٢٢ دقيقة"). Voice > Arrival brief.
  - After two hours of driving, a gentle reminder to rest, again every 45 minutes; a 15-minute stop starts over.
    Voice > Rest reminder.
  - More than 5 km/h over the road's known limit for 3 seconds: a soft chime (at most once a minute) and the limit
    sign pulses. Map > Speed warning. While it is on, the road under the car is followed for the whole drive, map on
    screen or not.
  - Fuel running low (cars that share their fuel level or range; 15 % or 60 km by default): the nearest station and
    how far it is, "shall I take you?", and the microphone opens: "yes" / "أيوه" adds it as a stop. Vehicle > Low
    fuel help.
  - Where's my car: where the car was left at the end of a drive is kept on the phone only and shown on a card in
    the BetterAuto app with "Navigate on foot"; a quiet notification "Your car is parked" too. Vehicle > Where's my car.
- New messages read aloud in the car (WhatsApp, Telegram, SMS; Settings > Notifications and calls > Read messages
  aloud: Off, Announce only, Read and reply): "Message from Ahmed: …" ("Sara in Family" for groups), in the
  assistant's Gemini voice online or the phone's voice, then "Reply? Say your message" and the microphone once: the
  words go back through the chat's own reply action ("Sent"), "no" or silence sends nothing. Never during a call or
  a navigation prompt (the message waits), verification codes are only announced, the apps are a list to tick.
- Voice replies: "رد على أحمد قوله أنا جاي", "reply to Mario saying I'm late", "rispondi a Giulia che arrivo"
  (also through the online assistant); "read my messages" now offers a reply to the newest one.
- Callers announced by name ("Ahmed is calling. Answer?", Settings > Notifications and calls > Announce callers),
  answered or declined by voice ("أيوه" / "answer", "لا" / "decline") within a few seconds.
- An online voice assistant (Settings > AI > Voice assistant brain): with Gemini and Anthropic keys of your own
  in the build (`betterauto.geminiKey`, `betterauto.anthropicKey` in local.properties) and internet, clear commands
  still run at once on the phone, and anything else (questions, chat, loose phrasing) goes to Gemini (speech to text)
  and Claude, which runs the same commands or answers briefly in a Gemini voice (female and male voices to choose
  from), in the car's speakers. It remembers the last few exchanges for follow-ups, can search the web for news, and
  falls back to the phone's own recognizer when offline or slow. The listening pill shows whether it may go online.
- The assistant can call you by your name or nicknames (Voice > Your name, set on the phone, kept on the phone) and
  greets you for the time of day.
- Voice commands wait for you to finish: BetterAuto records the microphone itself and its own voice detection decides when the sentence is over, so a pause mid-sentence no longer cuts it (the recognizer is asked again for the rest).
- Pressing play with nothing playing (or "Start music when connected") starts Square when it is on the phone,
  unless a music app is pinned in the bar: then that one.
- Search in the car: "Where to?" > Search opens a keyboard (English or Arabic) on the car screen.
- Better place search: Google Places when the build has a key of its own (`betterauto.placesKey` in
  local.properties), else the phone's geocoder, asked together with OpenStreetMap every time; the phone's geocoder
  keeps only places near you (on Chinese ROMs it answered from China), and the search on the phone looks near
  where the phone last was, not anywhere in the world.
- Voice commands work on phones without offline speech recognition (Xiaomi China ROMs): they use Speech Services
  by Google, or the phone's default speech service. Spoken directions find the phone's voice engine again.
- The music page no longer stays on "Allow notification access" when the phone connects BetterAuto's listener late.
- Routes with the traffic: with a Google key in the build (`betterauto.placesKey`, Routes API enabled) the route
  and its arrival time come from Google's Routes API, Valhalla stays the fallback. Every 5 minutes on the way the
  traffic is checked again: a route by other roads at least 3 minutes quicker is taken, and said.
- Traffic on the route: slow stretches in amber, jams in red (Google). When a trip starts, the other routes are
  drawn in grey and offered for 30 s under the maneuver card, with the time they add and the roads they take.
- Arabic voice, in everyday Egyptian: commands ("خدني للمطار", "كلم أحمد", "شغل عمرو دياب", "غيرها"), replies,
  spoken directions and Google's instructions. The voice language (Auto, English, Arabic, Italian) can now be
  changed in the car's settings too, under Voice.
- Radio widget: Egypt's internet radio stations (every one listed on radio-browser.info, kept on the phone for
  offline starts), drawn like the music player (cover, previous, play/pause, next); the car's media buttons and
  the voice control it while it plays. Radio is also in the app bar: a full page with the player and every station.
  While a station plays its cover comes alive: rings and the art's sound bars pulse.
- The radio no longer takes over the music player: the player (page and widget, cover, lyrics) keeps the song
  that was playing, paused, and its play button brings that song back (the radio stops).
- Voice commands keep the phone's speech app counted as in use while it listens (HyperOS gave it a silent
  microphone), and a language the speech app doesn't have is said as such instead of "I didn't hear anything".
- Covers of streaming players (Square) show: a cover given as a web address is fetched.
- Lyrics tab on the music page, from LRCLIB: timed lyrics follow the song, the line being sung highlighted.
- A third recorded voice, Autonoe (Google Gemini), now the default: Egyptian Arabic only. In English, or in a build
  without her recordings, Soraya speaks for her, a whole sentence at a time.
- Natural recorded voices for the directions and the assistant's replies, in Egyptian Arabic (as Cairo says it) and
  English, shipped in the app and played offline: Settings > Voice > Voice picks Soraya, Nadine or the phone's own voice.
  Every reply is said in that voice: one with a name in it is said without the name ("I can't find that name"),
  the screen shows the whole sentence.
- Saying "nothing", "close", "never mind", "shut up" (or "خلاص", "مش عايز حاجة", "اقفلي", "اسكتي") to the voice
  assistant closes it at once, without a reply; "stop" and "اسكت" still pause the music.
- Voice commands start with a short spoken greeting in the chosen voice (one of five, at random); the microphone
  opens when it ends. Greetings that say the driver's name are kept out of the repository.
- While listening, an orb of light (a port of aidle's Jarvis orb: twelve wobbling loops and drifting dust) weaves in the
  middle of the darkened screen and swells with the voice.
- The voice assistant is only its ring of light now, with a panel only when there is something to press (a contact to
  pick, a call to cancel): blue and moving with your voice while it listens (it follows the microphone itself, car's or
  phone's, online too), drifting slowly between blue and green while it thinks or looks for a place, green while it
  talks, for exactly as long as the reply is heard. Under it, in big letters, what you say as it is heard (online, the
  words as understood before the answer comes), then the reply, the message being read aloud or the caller announced.
  A tap anywhere or Back still closes it.
- The assistant no longer closes before it has helped: when it didn't get you, can't find a contact or place, or answers
  with a question of its own, it listens again right after its reply (no greeting, the music stays paused); after an
  answer to a question it listens a few seconds more for a follow-up on the same thread ("and tomorrow?"). Silence,
  "thanks", "no", "خلاص" or "شكراً" end it quietly; four follow-ups in a row at most.
- Voice control of the car through our Open Headunit build (Geely/ECARX): climate on/off, auto, temperature, fan, the
  head unit's volume (up, down, mute), tyre pressures; and "my latest trips" from the recent destinations. Replies in the
  recorded voice; without our head unit app the car is said to be out of reach.
- The car screen also connects to Google's Desktop Head Unit, to try everything on a computer.
- Without Shizuku, BetterAuto's own voice (spoken directions, the assistant's replies and greetings, its chimes)
  now comes from the car's speakers over the lowered music: it no longer brings the music out of the phone while it speaks.
- The map follows a car without a GPS of its own more closely: the phone's GPS runs for the whole drive, not only while
  a map is on screen, and is asked again when it goes quiet; a late or vague phone position (a network guess hundreds
  of metres off, even in the sea) no longer moves the car, an old one is shown as the last known position, and after
  a gap the car goes straight to where it is.
- Music from YouTube no longer cuts out in the car without Shizuku (a few seconds of music, then silence, then
  music again): the phone is now held at its lowest volume step instead of zero, because YouTube mutes its own player
  when the phone's volume is zero, and the car's copy then got silence. A player that still goes quiet whenever the
  phone is muted keeps playing on the phone too instead of being cut every ten seconds.
- The radio and the music no longer play together: tuning in a station pauses the music app (even one that ignores
  losing the audio focus), and starting the music app stops the radio. The car's keys and the voice act on the one
  heard.
- Phone calls no longer show up in the music player and in the car's media status as an empty song: the player keeps
  the song (Teams' call session is ignored too).
- New look for the music and the radio, after the Square player: a near-black page, big section titles, rounded
  covers and a warm amber accent. The music page opens on a music home: what plays next as rows of covers, the songs
  heard lately, the app's library in carousels of cards (its folders also by a face of four covers) and the sources
  (music apps, radio). A floating mini player (cover, title, next, play, a thin progress line) and a floating bar of
  the sections (Home, Up next, Lyrics, Library, Sources) sit at the bottom; the mini player opens the full-screen
  player and Back returns. The library shows albums and playlists as a grid of cards, songs as rows. The radio page
  has the station on air beside the list, and the music's mini player when a song is waiting.
- A new look for the whole car screen, glassy like the Square player, the same in every section (home, bar, music,
  radio, map panels, phone, vehicle, notifications, settings, voice). The song's cover, blurred, lies behind the
  screens; cards are panes of frosted glass with a fine edge and big rounded corners; the app bar, the mini player
  and the panels over the map float as pills of glass; one warm gold marks the knob's ring, what is selected and
  what plays. By night dark glass on near-black with a dark map; by day white glass on a light page (the cover
  washed pale) with a light map. The route stays blue. Warnings turn a deeper orange, so they never read as a
  selection.
- Home widgets: a tap on a widget makes it the main one: it glides into the biggest place, and what was there takes
  its place (kept for that kind of car screen, also after reconnecting). A double tap opens its page (map, music,
  radio, notifications, phone for the favorites, smart home); the widget's own buttons and lists work as before. With
  the knob: a press on a widget makes it main, a second press soon after (or holding it) opens its page. Before, a
  tap on the map or the radio's title opened their page at once.
- Wireless: the car's WiFi can be paired once (Wireless page > The car's WiFi): Android then joins it without its
  "connect?" question every time. BetterAuto no longer tries again and again when Android refuses the car's WiFi
  (the phone's WiFi off, the question cancelled or left unanswered), which only brought the question back and ended
  it: it says why, with a notification to switch the WiFi on or to pair the car's WiFi, and auto-connect waits ten
  minutes (connecting from the phone app still works at once). It waits up to a minute for the answer to Android's
  question. A failed attempt no longer leaves its Bluetooth link to the head unit open.
- Prayer times widget: the next prayer, its time and how long until it, and today's five times, computed on the
  phone (offline) for where the car is, else where the phone last was, else a city chosen in the settings. Egyptian
  General Authority of Survey method by default; Umm al-Qura, Muslim World League, ISNA and Karachi, and Shafi'i or
  Hanafi Asr, under Home screen > More options.
- Azan: at each prayer time, while connected to the car, a short chime and "حان الآن موعد أذان الظهر" (in the voice
  language; the assistant's Gemini voice when online, else the phone's), with the music paused and resumed after.
  Settings > Voice > Azan: chime and voice, chime only, or off.
- Speed cameras (Settings > Map, on by default): a camera 500 m ahead on your road or route is said once, "رادار بعد
  ٥٠٠ متر، السرعة ٨٠" ("Speed camera in 500 metres, limit 80"), with the camera's limit, else the road's. The cameras
  are OpenStreetMap's for Egypt (about 670 mapped, most with their limit), downloaded once from the Overpass API and
  refreshed weekly, on Wi-Fi when possible; where nobody mapped one, nothing is said.
- Lane guidance (Settings > Map > More options, on by default): where OpenStreetMap has the turn lanes, the guidance
  knows which lanes lead the way at each turn, and the announcement ahead says which to keep to ("…, keep to the 2
  left lanes", "…، خليك في الحارتين الشمال"). The lanes are asked of the route server (yours, or the public demo
  one, which then gets the trip even with Google's routes); few roads in Egypt have them so far.
- Traffic on the route (Settings > Map > More options, on by default): Google's live traffic along the whole route,
  normal, slow or jammed, refreshed with the 5-minute traffic check. Off makes Google's request cheaper; the arrival
  time still counts the traffic.
- A steadier, truer car on the map: every position is now smoothed against where the car's speed and heading say it
  went, so it no longer wanders at a red light or shakes in a street of tall buildings, and a lone fix far off the
  track (a reflection) is left out. In a tunnel or under a flyover the car goes on along the road it is on (onto the
  road ahead at a junction), by the car's speed (the last GPS speed for a short gap when the car doesn't send it),
  turning with the car's compass or gyroscope or now the phone's own gyroscope, once it is steady in a holder and has
  agreed with the GPS on a few turns. The estimate stops after a minute or 1.5 km (it was 5 minutes) and the car
  shows as the last known position. When the GPS is back, an error under 30 m glides away over a couple of seconds
  instead of a hop; a bigger one is a jump, as before.
- On stacked roads (Cairo's 6th October Bridge, the Ring Road, Salah Salem, the 26th July corridor) the road name and
  speed limit no longer flip to the street under the flyover or the service road beside it: the car leaves its road
  only at a junction it has just passed (a flyover meets the rest only at its ramps), so a ramp is taken while a road
  that isn't joined needs to be clearly nearer for several seconds; the road's level, a minor road at expressway
  speed and the other carriageway of a one-way pair count too. The log says why the road changed (no places).
- Bump and pothole reports (Map > Road hazard reports, on): say "bump" or "pothole" ("مطب", "حفرة", "فيه حفرة",
  "مطب هنا") while driving, or tap the new warning button on the map and pick one, and it is saved where the car was a
  moment before, with the way you were going; "اتسجل" confirms it softly (dropped while something else is said). A
  second report within 25 m the same way is the same one. With Map > Warn about saved hazards (on), a saved one ahead
  on your route or road, in the direction you reported it, is said once about six seconds before ("مطب قدام بعد ٢٠٠
  متر"); say "مفيش" or "اتصلح" within 10 seconds to remove it. They show as small signs on the map and on the route
  strip. Kept on the phone only, never sent anywhere; the phone app's Map settings show how many and clear them all.
- Ambient theme (Display, off by default: your baby blue stays). Time of day: the accent turns with the sun where
  the car is, from the prayer times' sunrise and sunset: coral at sunrise, your baby blue by day, amber in the hour
  before sunset, violet at dusk, a deeper ice blue at night, gliding over two seconds every few minutes, each colour as
  legible as the baby blue on both the day and the night look; the car's arrow on the map follows, the route stays
  blue. Ramadan: during the month (the Umm al-Qura calendar, Display > More options > Ramadan dates moves it a day
  earlier or later) a lantern gold on a deep teal page with a faint lantern and crescent on it, and in the last two
  hours before Maghrib the time to iftar in the top bar ("الإفطار بعد ٢٥ دقيقة"); on Eid al-Fitr the arrival brief
  says "كل سنة وانت طيب" once. Both: Ramadan during the month, the sun the rest of the year.
- "Where did I go?": ask "روحت فين امبارح؟", "كنت فين يوم الخميس", "where did I go yesterday" and the assistant tells
  the day in a sentence ("امبارح نزلت من البيت الساعة ٩، رحت الشغل لحد ٥، وبعدين النادي ساعة، ورجعت البيت ٨"), at
  most four places said; online too. On the phone, the "My days" card: a day's places with their times, the km
  driven, a day earlier or later, a tap shows a place in the maps app. A visit is where the car stood 5 minutes or
  more, or where a drive ended. Kept on the phone only (Vehicle and units > Places history: 30 days, 90 days (the
  default), 1 year or Off, which deletes it; "Clear history" on the card), positions rounded to about 50 m, never
  logged or sent. Places are named after your destinations and stops, home where the car spends the nights (or the
  smart home's), else the street the phone's geocoder finds when you open a day in the app. Nothing new on the car
  screen.
- A new AI settings tab (a sparkle icon) holds the online assistant's settings, moved from Voice: Voice assistant
  brain (Auto, Online, Offline), Claude model, online speech recognition model and the answer voice (Gemini's female
  and male voices); nothing to set again. Voice keeps the language, the recorded voice, the wake phrase and your name.
  On the phone, AI > API keys: your own Gemini and Anthropic (Claude) keys, typed or pasted, shown or hidden while
  typing, saved encrypted on the phone (never shown again, logged or shared), cleared to go back to the build's key.
  "Test" makes one tiny free request and says ✓ valid or ✗ with the service's own reason; a Claude login token
  (sk-ant- but not sk-ant-api) is pointed out. Each key says which one is in use: the one saved here, the build's, or
  none (the assistant works offline). Links to AI Studio and the Anthropic console, and a note that free Gemini keys
  allow few voice requests a day. In the car the AI tab says the keys are entered on the phone.
- Drowsiness check (Voice > Drowsiness check, on by default): at night (from an hour after sunset to sunrise, as the
  prayer times work out the sun; 23:00 to 05:00 without a place) or after 90 minutes of driving, above 50 km/h, about
  every 20 minutes the assistant asks a friendly question that wants a spoken answer ("انت صاحي؟ قولي اسم أكلة
  بتحبها", "Still awake? Tell me a food you love"). Any answer will do and gets a warm word back; none, a louder chime
  and "Are you with me?"; still none, a rest suggested with the nearest rest area, café or station ahead ("say yes" adds
  it as a stop) and the next check after 10 minutes. It waits for calls, navigation prompts, a voice turn or a message
  read aloud, keeps five minutes from the rest reminder, and logs only how each check went, never what was said.
- The news by voice, online: "what's the news", "إيه الأخبار", "قوليلي أخبار النهارده", "أخبار الكورة", "أخبار مصر"
  (also sports, economy, world, tech): Claude searches the web for today's headlines from reputable sources and they
  are read one at a time in the assistant's voice, each shown under the green ring; say "next" / "التالي", "enough" /
  "كفاية", or "tell me more about that" / "قولي أكتر عن دي". Nothing made up: when the search finds nothing, it says
  so; offline, "the news needs the internet". Voice > More options > News in the arrival brief (off by default): the
  day's top headline after the brief.
- Karaoke on the music page, while the car stands: a microphone button on the player and on the Lyrics tab opens the
  song's timed lyrics full screen over the blurred cover: the line being sung big in the middle, filling in baby blue as
  it is sung (word by word when the lyrics time each word, otherwise smoothly until the next line; from the right for
  Arabic), the next line dimmer under it and the one just sung faded above. A tap or a press of the knob shows play,
  pause and next for a few seconds; Back closes. When the car starts moving it goes back to the small Lyrics tab by
  itself. Lyrics found once are kept on the phone (the latest 300 songs), so they show without internet too.
- A trivia game for the passengers on long trips: "يلا نلعب", "تعالوا نلعب كورة", "let's play a game", "quiz about
  Egypt" (also through the online assistant). The assistant asks a question with three choices, in its own voice, and
  shows it big under the ring; the players answer by voice ("الأول", "التانية", "رقم ٣", "a", "b", "c", or the answer
  itself, even said a little differently) or, only while the car stands, by tapping a choice. It says whether it was
  right, keeps the score (said every five questions) and goes on until "كفاية" / "stop", Back, or two questions in a
  row with no answer. Categories: Egypt, football, Egyptian movies and songs, general knowledge, Islamic culture, or
  all of them in turns. Online the questions are new ones written by Claude in Egyptian Arabic (or the voice's
  language), never one asked twice in a game; offline a set of 60 that comes with the app, in Arabic and English. It
  waits during calls and navigation prompts and asks the question again after; the music stays paused while it plays.
- Tour guide (Settings > Map > Tour guide: Off by default, On, or Long trips only, a trip over 50 km or more than 30
  km from home): when a notable landmark comes within about 1.5 km ahead or beside the road (OpenStreetMap's museums,
  attractions, historic places, mosques, churches and bridges with a Wikipedia or Wikidata entry, asked for once per
  about 20 km of route and kept for the trip), the assistant says where it is ("على يمينك القلعة", "On your left, Cairo
  Tower") and online a short story about it in her own voice, written by Claude from the place's Wikipedia summary
  (factual, one surprising fact, nothing invented); the name and one line show under the green ring. Offline only
  where it is and its name. At most one every 4 minutes, never during a call, a voice turn, a navigation prompt or a
  message, nor within 500 m of a turn. By voice: "شغّلي المرشد السياحي" / "tour guide on" or off, "قولي أكتر" (one
  more fact), "كفاية مرشد" or "اسكتي" right after a story (no more this trip), "وديني هناك" (the place as a stop).
- "My car", a car screen with what the phone keeps about the car: the last trip, today's driving score, where the car
  was parked and the next service due, as four big cards while driving; with the car standing also the trips and fuel
  (today, this week, this month, the latest drives), the week's score, the day's places from "My days" (a day earlier
  or later), every service item and the tyres. Opened from the vehicle screen ("My car"), by voice ("افتح عربيتي" /
  "open my car"), or put on the bar from the bar's editor. Nothing new is stored, and the places are only named from
  what the phone already knows.
- Voice in the car, from a drive's log: when the phone's speech app refuses the voice language (on HyperOS Google's
  speech service gave "no permission" and "language not supported" for Egyptian Arabic on every turn) it is no longer
  asked for an hour, so online turns go straight to our own recording and, offline, the assistant says at once that
  offline voice commands need the internet in this language instead of "I didn't hear anything". The listening hears a
  quiet driver on the car's microphone: its bar is lower than the phone's (the car's microphone is far and already
  cleaned by the head unit), soft words no longer push the bar out of reach, and a lone bump after the sentence no
  longer keeps the listening open (some turns heard the driver only after 12 s, or not at all).
  The online transcription waits up to 12 s and tries once more after a slow network. "علّي التكييف" / "وطّي التكييف"
  turn the A/C's fan up or down (it used to make the cabin warmer), and the online assistant is told that "شغّلي
  التكييف" and "ممكن تفتحي التكييف" are the A/C, never music. The log now shows what Gemini heard, Claude's choice with
  its arguments, and the microphone's levels when no speech was heard.
- The map shows the car's speed at the bottom left, beside the limit (Map > Speed on the map, on by default): the
  car's own speed when it shares it, else the GPS's. Over the limit by more than 5 km/h the number turns orange and
  the sign pulses; where the road has no limit in the map data, a speed camera's limit just ahead is shown instead.
  "Recenter" is now a clear labelled button after the map is moved. The route strip's marks have new icons: a speed
  camera, a fuel pump, a mosque, a chequered flag for the destination, warnings on orange.
- The map browses like a phone's maps app when no trip is on and the car stands: a search pill at the top left
  ("Search here", with the assistant's mic), chips beside it (Ask, Home, Work, Gas, Restaurants, Mosques, Parking), a
  card at the bottom left with the road you are on, the car's outside temperature and your latest destinations, and on
  the right layers (3D buildings), a compass (north up or heading) and the directions button. Home is your smart
  home's place or a recent destination called home, Work one called work; not known yet, the chip opens the search.
  It all folds away during a trip or as soon as the car moves: typing in the car is now only for a car standing, the
  voice is there on the way. The junction close-up slides in at the right beside the turn card where the screen is
  wide enough. "Recenter" and the route strip's marks and flag are now glass like the other buttons.
- Road warnings on time: a bump, pothole or speed camera warning that comes while a navigation prompt or a message
  is being said is now said right after it, no longer dropped and tried again a second later, with the distance as it
  is when heard (or "Pothole ahead" when it is close). On the map a speed camera ahead now shows like a marked
  hazard: a flashing pill at the top with the camera, its limit sign and the distance counting down, red while you are
  over the camera's limit; one alert at a time, the nearer.
- A speed limit where the map has none (Map > Speed limit when unknown): most roads in Egypt have no limit in the map
  data, so the sign stayed empty. By default the limit is now guessed from the road's type with Egypt's urban limits
  (motorway 100, trunk road 90, main road 80, secondary 60, local and residential streets 50 km/h, slip roads 60 at
  most); or a fixed limit of your choice (60 to 120 km/h, under More options), or off. A guessed limit has a dashed
  ring and a "~" on its sign so it is never taken for the real one; the speed turns orange and the speed chime sounds
  over it too.
- Home and Work saved for real: "Save as Home" / "Save as Work" on the trip's destination in the destinations panel
  and on the arrival card (replacing a saved one asks for a second press), or by voice: "البيت ده", "خلي ده الشغل",
  "set this as home" (the trip's destination; with no trip, the recent place where the car stands, else the position
  itself). The map's Home and Work chips, "روحني البيت", "وديني الشغل", "take me home" and the phone's search go to the
  saved place first, then to the old guesses (smart home, a recent destination called so); asked for with none known,
  the assistant says how to save it. The panel lists the saved two above the recents.
- ETA updates (Notifications > ETA updates, on by default): after "ابعت لماما إني جاي" / "send my ETA to Mom", the same
  chat (or SMS) gets at most two short updates on that trip: when the arrival moves by 5 minutes or more (and stays so
  for a minute), and 3 minutes before you get there; each one said in the car.
- Faster route: the question is answered also with "غيّر" / "switch" (and "متغيرش", "خليك", "keep going" for no), and
  it is not asked again within 10 minutes.
- "My car" in Arabic.
- Forks on bridges and flyovers (Cairo's 6th October Bridge): the guidance no longer says "straight on" across an
  interchange. A fork where the road goes on shows and says "Keep left to stay on the bridge" ("خليك شمال، خليك على
  الكوبري"), a ramp off it "Keep right for the ramp down" ("انزل من المطلع اللي على اليمين"), with their own arrows (keep,
  exit, merge), also on the car's cluster; read from the route's own steps, the bridge's name and the map's road levels,
  which also add a fork the route gives no step for. Slight turns now read "Bear right/left".
- The lanes to be in under the next maneuver, within 500 m of it, when the map data has them.

## 0.3.0 (2026-11-16)

### English

- The home screen is yours to arrange: up to six widgets, with − and + for how many, in rows or columns, moved
  wherever you like (onto another to swap them, beside one, or on a line of their own) and resized, in the car
  with a finger or the knob, or on the phone. Landscape and portrait car screens each keep their own
  arrangement. The earlier one, two or three widget layouts start over from the default.
- Without Shizuku, a player that doesn't let its sound be copied (recent Spotify versions) now plays on the
  phone with a notification saying why, instead of being heard nowhere.
- The app no longer stops when the connection drops while the car's Bluetooth is being set up.
- The car's destinations panel closes by itself when a destination is set on the phone.
- Shizuku now works on phones where it couldn't start BetterAuto's audio service (some ColorOS phones): the
  music, Spotify included, goes to the car there too.
- With Shizuku, the music sometimes stayed on the phone until you reconnected, when the car's Bluetooth was set
  up at the same moment: now it goes to the car.

## 0.2.0 (2026-11-13)

### English

- A quick stop with the car switched off and on again keeps the wireless connection: the calls are connected
  again and the music plays again when you drive off.
- After the phone restarts, a notification says when Shizuku isn't running or doesn't allow BetterAuto,
  before you find out in the car.
- "Send diagnostic log" on the phone, to report a problem: what the app and the car did, with no positions,
  contacts or messages, shared with whoever you choose.
- A download less than half the size: the APK is compressed and carries only what phones run (ARM).

## 0.1.0 (2026-11-11)

### English

First public build of BetterAuto, the phone side of Android Auto: its own car launcher, music, calls,
notifications, voice commands, vehicle data, smart home and a map, over USB or wirelessly.

- The phone keeps its sound if the app stops unexpectedly: the audio moved by Shizuku comes back to its
  speaker, and a dropped wireless link no longer crashes the app.
- Problems told by notification: Shizuku stopped, music staying on the phone.
- The music starts by itself on connecting, even while the player is still connecting or the car briefly
  takes the audio back.
- The phone is connected to the car for calls, with retries when the car is slow to answer.
- The progress bar stays readable on grey covers and at night.

