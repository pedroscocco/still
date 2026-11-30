---
name: Still
description: One cobalt ink printed on pale paper; at night the print inverts to ink-night.
colors:
  paper: "#EDEBE6"
  sheet: "#F5F4F0"
  wash: "#DEDDEA"
  ink: "#2630C4"
  soft: "#4A51AC"
  hint: "#5057AE"
  accent: "#2630C4"
  on-accent: "#F4F3EE"
  rule: "#C3C4DC"
  marker: "#E0442A"
  night-paper: "#121538"
  night-sheet: "#1A1D48"
  night-wash: "#1E2253"
  night-ink: "#E8E6F4"
  night-soft: "#A4A9DA"
  night-hint: "#9096CC"
  night-accent: "#AFB5FF"
  night-on-accent: "#121538"
  night-rule: "#343A72"
  night-marker: "#FF7A5C"
typography:
  display:
    fontFamily: "still_mono_casual (Recursive MONO 1 CASL 1 wght 430)"
    fontSize: "84sp"
    fontWeight: 430
    lineHeight: 1
    letterSpacing: "-0.03em"
    fontFeature: "'tnum' 1"
  data:
    fontFamily: "still_mono_casual (Recursive MONO 1 CASL 1 wght 430)"
    fontSize: "16sp"
    fontWeight: 430
    lineHeight: 1.12
  headline:
    fontFamily: "still_sans_casual (Recursive MONO 0 CASL 1 wght 420)"
    fontSize: "32sp"
    fontWeight: 420
    lineHeight: 1.12
  spoken:
    fontFamily: "still_sans_casual (Recursive MONO 0 CASL 1 wght 420)"
    fontSize: "28sp"
    fontWeight: 420
    lineHeight: 1.08
  title:
    fontFamily: "still_sans_casual (Recursive MONO 0 CASL 1 wght 420)"
    fontSize: "20sp"
    fontWeight: 420
    lineHeight: 1.12
  body:
    fontFamily: "still_sans (Recursive MONO 0 CASL 0.3 wght 400)"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: 1.12
  label:
    fontFamily: "still_sans_medium (Recursive MONO 0 CASL 0.3 wght 600)"
    fontSize: "16sp"
    fontWeight: 600
    lineHeight: 1.12
rounded:
  caret: "1dp"
  field: "16dp"
  frame: "16dp"
  note: "18dp"
  segment: "20dp"
  panel: "24dp"
  pill: "26dp"
  dialog: "28dp"
  sheet: "32dp"
spacing:
  xs: "4dp"
  sm: "8dp"
  md: "12dp"
  lg: "18dp"
  sheet-gutter: "24dp"
  gutter: "28dp"
  touch: "48dp"
components:
  pill-filled:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.on-accent}"
    typography: "{typography.label}"
    rounded: "{rounded.pill}"
    padding: "0 22dp"
    height: "52dp"
  pill-tonal:
    backgroundColor: "{colors.wash}"
    textColor: "{colors.accent}"
    typography: "{typography.label}"
    rounded: "{rounded.pill}"
    padding: "0 22dp"
    height: "52dp"
  pebble-filled:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.on-accent}"
    rounded: "{rounded.pill}"
    size: "64dp"
  pebble-tonal:
    backgroundColor: "{colors.wash}"
    textColor: "{colors.accent}"
    rounded: "{rounded.pill}"
    size: "76dp"
  link:
    textColor: "{colors.accent}"
    typography: "{typography.label}"
    height: "48dp"
    padding: "0 12dp 0 4dp"
  field:
    backgroundColor: "{colors.wash}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.field}"
    padding: "13dp 16dp"
  field-on-wash:
    backgroundColor: "{colors.paper}"
    textColor: "{colors.ink}"
    typography: "{typography.body}"
    rounded: "{rounded.field}"
    padding: "13dp 16dp"
  segmented-track:
    backgroundColor: "{colors.wash}"
    rounded: "{rounded.panel}"
    padding: "4dp"
  segmented-selected:
    backgroundColor: "{colors.accent}"
    textColor: "{colors.on-accent}"
    typography: "{typography.label}"
    rounded: "{rounded.segment}"
  panel:
    backgroundColor: "{colors.wash}"
    textColor: "{colors.soft}"
    rounded: "{rounded.panel}"
    padding: "12dp 18dp"
  sheet:
    backgroundColor: "{colors.sheet}"
    textColor: "{colors.ink}"
    rounded: "{rounded.sheet}"
    padding: "10dp 24dp 14dp"
  dialog:
    backgroundColor: "{colors.sheet}"
    textColor: "{colors.ink}"
    rounded: "{rounded.dialog}"
---

# Design System: Still

## Overview

**Creative North Star: "The Quiet Risograph"**

Still is a single cobalt ink printed on pale paper. Every job (words, numbers, controls, icons, the one line of water) is done by the same ink at different strengths; there is no second brand colour and no grey. It refuses the launcher default of black glass, thin system sans and grey icon grids. At night the print inverts: a deep ink ground with paper-white words and periwinkle controls. The theme follows the system unless Settings › Theme says Light or Dark (`Appearance.java`); both schemes are designed, neither is a filter of the other.

The hand shows in three places only: Recursive's casual letterforms, a slight wobble in every icon stroke, and the water line on home. Everything else is calm and plainly built: chunky pills and pebbles, tonal wash panels, wide paper margins. Home is mostly empty on purpose.

**Key Characteristics:**
- One ink on paper by day, ink-night after dark; colours from `res/values(-night)/colors.xml`, read through `Ink.java`.
- Recursive in three voices: mono casual for numbers, sans casual for spoken words, semi-casual sans for body and controls.
- Chunky pill and pebble controls with a soft ink-tinted shadow; flat wash panels.
- Hand-drawn, wobbling line icons from one generator, tinted with the accent.
- A water line on home, edge to edge, a different shape each day: drawn by hand on the day's first look, then drifting slowly while home is in view.
- Motion that ends in stillness: ink pressed into paper, rings on water, never a loop that outlives its state (the water drifts only while home is in view).
- Vermilion exists only as the correction pen in report markup.

## Colors

One ink at several strengths on paper, inverted at night. Each token below has the same name in both schemes (`night-*` in the front matter is the `values-night` value of the same resource).

### Primary
- **Cobalt Ink** (`ink` / `accent`, light): words and every control. By day ink and accent are the same cobalt; filled pills and pebbles, links, icons, the caret and the water line all use it.
- **Periwinkle** (`night-accent`): controls, icons and the water line at night. At night words move to Paper White (`night-ink`) so controls stay distinguishable from text.
- **On Accent** (`on-accent`): labels and icons on a filled control (warm paper-white by day, ink-night at night).

### Neutral
- **Paper** (`paper`): the ground of every screen, status bar and navigation bar.
- **Sheet** (`sheet`): raised surfaces only: the What's new sheet and system dialogs. A shade lighter than paper by day, a shade lifted at night.
- **Wash** (`wash`): tonal panels, tonal pills and pebbles, the segmented track, and fields on paper.
- **Soft Ink** (`soft`): secondary words: date and weather, panel explanations, the echoed prompt, status lines, meta. 5.75:1 on paper and 5.1:1 on wash by day; 7.8:1 on ink-night.
- **Hint Ink** (`hint`): placeholders only. Light hint is 5.3:1 on paper and 4.7:1 on wash. Night hint is 6.2:1 on paper and 5.3:1 on wash.
- **Rule** (`rule`): the sheet's grab handle and the thin frame around report and What's new images. Never a text colour.

### Tertiary
- **Vermilion Correction Pen** (`marker`): the stroke colour of the report markup pen and circles. Nothing else.

### Named Rules
**The One Ink Rule.** Every text, control and icon is the ink, the accent, or a lighter strength of them. A new element gets a role from this list, never a new hue.

**The Correction Pen Rule.** Vermilion appears only as marks drawn on a report screenshot. It never fills a control, an error, a badge or a highlight.

**The Contrast Floor Rule.** Text holds 4.5:1 on the ground it sits on, in both schemes. Measured: ink 7.7:1 on paper; on-accent on cobalt 8.2:1; ink-night words 14.3:1.

## Typography

**Family:** Recursive 1.085 (OFL), bundled as four static instances in `res/font/`. No system face appears in Still's own screens.

**Character:** One family, three voices. The mono casual figures read like a rubber-stamped date; the casual sans is the voice of anything said to or by the owner; the semi-casual sans keeps body text and controls steady.

### Hierarchy
- **Display** (mono casual 430, 84sp, tabular, -0.03 letter spacing, no font padding): the home clock. Once, on home.
- **Data** (mono casual 430, 13 to 16sp): date and weather line (16sp, soft: "8°  Partly cloudy  ·  2° to 8°"; the day's range says "to", never a dash that reads as a minus, and negatives take a true minus sign U+2212, "−3°"; a large font size first tightens the spaces, then puts the range on its own line; screen readers hear "8 degrees, partly cloudy. Low 2 degrees, high 8 degrees."), the echoed prompt on Answer (15sp), What's new meta and step count (13 to 14sp).
- **Headline** (sans casual 420, 30 to 32sp): screen titles: Settings, Apps, Report.
- **Spoken** (sans casual 420, 22 to 28sp): the greeting (28sp), the composer input (28sp), the answer (24sp), What's new entry titles (24sp), app names in All apps (22sp), dialog titles (22sp).
- **Title** (sans casual 420, 20sp): settings section headings.
- **Body** (sans 400, 14 to 17sp): panel copy, What's new points, fields (17sp), status (14 to 15sp).
- **Label** (sans medium 600, 14 to 16sp): pill, link and dialog button labels; never all caps.

Sizes are sp so they follow the system font scale. Base line spacing is 1.12; the clock and greeting set tight at 1.0.

### Named Rules
**The Three Voices Rule.** Numbers and data are mono casual; words spoken to or by the owner are sans casual; everything you read or press is sans. Don't set a control label in casual or a sentence in mono.

**The One Clock Rule.** Display size exists for the clock only.

## Layout

A single column on a wide paper margin: 28dp gutters on every full screen (plus system-bar insets), 20dp in the report dialog, 24dp inside the What's new sheet. Home is sparse: clock, date and weather at the top; empty paper; then the water line (40dp tall, edge to edge past the gutters), and under it the greeting left and the 64dp ink pebble right. The assistant composer puts the input high, app suggestions as tonal pills under it (48dp, 8dp apart, the app’s name only, at most three, gone when nothing matches), and the talk/send pebble (76dp) centred at the bottom. Answer and retry rows end in a tonal pill left and a link or filled pill right. Settings stacks casual section headings over wash panels (26dp above each heading). Touch targets are 48dp minimum.

## Elevation & Depth

Mostly flat and tonal: panels are wash on paper, sheets are a shade off paper. Shadow is reserved for controls that can be pressed, and it is tinted with the ink (by day the ink at 50% ambient, 60% spot; at night black) so it reads as ink lifting off paper, not grey. The What's new sheet sits over a dim (42% by day, 60% at night).

### Shadow Vocabulary
- **Pebble, ready** (elevation 4dp): filled pebbles: home assistant, send, stop.
- **Pill, filled** (elevation 3dp): primary pills: Done, Got it, Send.
- **Segment, selected** (elevation 2dp): the selected theme or focus length.
- **Pebble, waiting** (elevation 1.5dp): tonal pebbles (mic).
- Tonal pills, links, panels and fields have none.

### Named Rules
**The Only Pressables Lift Rule.** If it isn't pressable, it doesn't cast a shadow.

## Shapes

Soft, chunky and generous. Pills and pebbles are 26dp radius (a full pill at 52dp tall, a rounded square at 64 to 76dp). Panels and the segmented track 24dp, segments 20dp, fields and image frames 16dp, the fixed-report note 18dp, dialogs 28dp, and the bottom sheet 32dp on its top corners. Strokes are round-capped and round-joined everywhere: icons, water line, markup.

## Components

### Link
Plain accent text in sans medium 16sp, 48dp tall, a system ripple. For secondary choices and rows in panels (Back, Clear, Cancel, Sign out). No start padding, so its text lines up with the body text above it.

### Pills
- **Filled:** accent fill, on-accent label, 52dp tall, 96dp minimum width, 22dp side padding, lifted. One per screen, for the action that finishes (Done, Got it, Send).
- **Tonal:** wash fill, accent label, flat. For alternatives (Try something else, Continue in ChatGPT, app-name suggestions under the composer at 48dp).
- **Pressed:** a ripple of the ink (paper at night) at 14%, clipped to the shape.

### Pebble
A squarish icon button with the same 26dp radius. Filled when the action is ready (home assistant with the wave mark, send, stop), tonal while waiting (mic). The composer's pebble switches between mic, send and stop in place.

### Field
Rounded 16dp, no underline, 16dp by 13dp padding, sans 17sp, a 2dp accent caret and a 25% accent selection. Wash on paper; paper on a wash panel. A search field (Find an app, in Shortcuts and All apps: `Ink.search`) adds the ink magnifier at its start (20dp, accent) and a 1dp rule edge, so it reads as a place to type rather than a tonal pill. The assistant composer is the exception: borderless, sans casual 28sp, because it is spoken.

### Segmented control
Settings › Theme and the focus length: segments in a 24dp track (wash, or paper on a wash panel) with 4dp padding. The selected one is an accent pill (20dp) with on-accent label and a 2dp lift; the rest are accent text on the track. The markup tool toggle (Pen / Circle) uses the same idea without the track.

### Panels
Settings groups: wash, 24dp radius, 18dp by 12dp padding, soft body copy, links and fields inside. A panel's saving action (Save, Save connection) is a filled pill on its own line under the fields it saves; section titles sit flush with the panel edge.

### Sheet
What's new: a bottom sheet on `sheet`, 32dp top corners, a 36 by 5dp rule-coloured handle, title in sans casual 22sp with mono step count, a framed image (rule hairline), points bulleted with the ink tilde icon, a wash note for fixed reports with a check icon and the owner's words in casual soft, then tonal chevron pebbles and a filled Got it.

### Dialogs
The app menu (`AppMenu`) is the one thing holding an app opens, wherever it is: the paper dialog with the app's name as title, an optional soft sans 15sp note, then plain rows (sans 17sp in ink, 52dp tall, a full-width press ripple), App info always last; no buttons, Back or a tap outside closes it.

System dialogs use the paper dialog theme: sheet background inset 16dp, 28dp radius, casual 22sp title, medium accent text buttons, no caps. Show them with `Ink.show(builder, ink)`: Material's alert fixes its title and message faces in its own layout, so the helper sets casual title, sans message and medium buttons once the dialog is on screen.

The accessibility disclosure (`AccessibilityDisclosure`) is one of these system dialogs, never a sheet: casual title "Still’s accessibility switch", one sans paragraph, two bullets (accent dots) each led by the feature's name in the medium face, one plain sentence of what it never does, then the bank warning in soft ink; **No thanks** and **Agree** as the dialog's text buttons. Where the switch shows as on, the bank note is one soft sans 14sp line over two links, **Switch it off** and **Accessibility settings**, never a warning colour.

### Report
Text first. Under the heading (Report, with Cancel) the note fills the page: a wash field, top-aligned, scrolling, focused with the keyboard up as the page opens (once; it stays down while marking or dictating, and returns with Done). Under the note the screenshot always waits as a 104dp-tall thumbnail (10dp corners, rule frame) beside "Screenshot" and a soft "Tap to mark it up. Only sent if marked."; once marked they read "Marked · will be sent" and "Tap to change it or clear the marks." One row sits at the foot: the tonal mic pebble and the filled Send pill on the right. There is no kind: the note says what it is. Tapping the thumbnail grows the screenshot itself out of it to fill the page (one decelerating motion, 300 ms, corners 10 to 16dp, rule stroke), the words fading out beneath it and the tools fading in: Pen / Circle / Undo / Clear links beside a tonal Done, the pen and circles drawing in vermilion with round caps. Done or Back shrinks it back into the thumbnail the same way, landing where it rests with the keyboard (the keyboard's room is kept while it shrinks, so nothing moves twice). Only a marked screenshot is sent; cleared or untouched, it stays on the phone. While dictating, words land in the note phrase by phrase as on home, the status line under it says "Getting ready…", "Listening…", "Transcribing…", "Tidying up…", and the screen stays on. The live words stay in the note through that wait, then change once, with a brief fade, to the final words.

### The water line (signature)
A hand-drawn ink wave across home from one screen edge to the other (past the 28dp gutters, its round caps just off screen): a 2.2dp accent stroke and a fainter echo (1.6dp, ~43% alpha) beneath it, also edge to edge. Its shape comes from a seed of the day and year, so it differs each day. On the first look at home each day it draws in left to right like a pen: 1.6 s, 150 ms delay, decelerate (factor 1.6), the echo starting a quarter of the way in, and the greeting settles in as the pen lifts (900 ms delay, 700 ms). After that it is already there. While home is in view the water drifts constantly and calmly: the swell slides sideways (0.12 rad/s), the echo the other way a little slower (0.08 rad/s), and each breathes ±7% (11 s and 13 s, out of step), at 30 fps. Whenever home comes into view a slow tide adds to the drift, easing in over 2 s and back to the drift by 14 s. Coming back from the assistant or an answer drops a ripple from the pebble end; touching the line ripples from the finger (a small packet of waves travelling both ways, gone in 2.2 s). While home listens (see Talking on home) the water becomes the voice, on top of the drift: it wakes (swell +12%, strokes 14% heavier, drift a little quicker, easing in over 0.6 s), then rises with the voice (swell up to about double), quickens (up to +1.8 rad/s) and gains a fine grain of shorter waves, with a fast attack (70 ms) and a slow release (450 ms), so words land and pauses settle. The echo follows at about half. When listening ends it settles back into the drift over about a second. It stops the moment home leaves view or the screen goes off, and never takes a touch away from the long-press. With animations off it is simply there. It is decorative and hidden from accessibility.

### Talking on home
Tapping the home pebble listens right there; nothing leaves the page. The greeting crossfades (140 ms out, 280 ms in, settling) to "Getting ready…" in soft ink, breathing, while the speech model loads (a few seconds, first time only; the microphone already records), then "Listening…". As phrases are heard the words take the greeting's place in ink (casual 28sp, stepping down to 22sp past ~64 characters, at most the latest ~140 characters with a leading ellipsis); each newly heard stretch inks in from 25% over 420 ms. Under them a mono 14sp soft line, "Tap the words to send". The water becomes the voice (see The water line) and the listening rings spread from the pebble. The pebble dips (110 ms) and springs back as a tonal T (`ic_type`): "type instead". It sits at the foot of the words when they run long.

Tapping the words or the water sends: the hint line breathes "Transcribing…", "Tidying up…", "Thinking…" (one breath, the words changing), then the answer page arrives (or the app opens) exactly as from the composer. The live words stay through the wait and change once, with the greeting slot's soft fade, to the final words; never the raw words first and the tidied ones after. The T opens the composer with the keyboard and the words so far, "Transcribing…" under them until the final words replace them, once; tapped within a second, or before any speech, it opens empty and the audio is dropped unheard. What you type always wins: words that arrive after you’ve started typing never replace yours, they wait under the composer as a quiet link, "Also heard “…”. Add". Silence is never turned into words; it ends in "Didn’t catch anything." Back, or a tap anywhere else on home, lets go: the words fade back to the greeting, the rings fade and the water settles. Holding the pebble opens the composer to type straight away. With animations off the words still change in place; nothing moves.

**Learned corrections.** When the same fix to dictated words has been sent twice, the next composer or report note offers it once, under the status line: a soft sans 15sp line, "Always write **Tailscale** for “tail scale”?", the term in ink (medium), over two links, Add (accent) and Not now (soft). It waits until the page and the keyboard have settled (at least 300 ms, then 200 ms of stillness, never more than 1.6 s), then fades in rising 6dp in 280 ms, decelerating, once. Answered, it fades away in 160 ms, accelerating. In the composer its room stays, so nothing above it moves; in the report note the note eases down into the room (220 ms, as the page's other layout changes). Add says "Added to your vocabulary." in the status line. With animations off it is simply there and simply goes.

### Clock and weather
Home's clock and weather line are quiet doors: a tap opens the clock app or the weather app, with the paper ripple (ink at 14%, 16dp corners) reaching 12dp past the gutter as Catch-up's rows do, and a 48dp-tall target that takes no extra room. They carry no other sign of being tappable. Screen readers hear "Open Clock" and "Open Weather" as the tap action. An empty weather line is just paper.

### Shortcuts
Swipe up anywhere on home and a sheet rises with the finger: `sheet` ground, 32dp top corners, the rule handle, over the same dim as What's new. In it, up to eight apps four to a row, each a 64dp tonal pebble (wash, 26dp, flat) carrying the app’s glyph in the accent (paper rather than wash at night, where wash sits too close to the sheet) (the app's own monochrome icon layer; otherwise a hand-drawn `ic_app_*` glyph; otherwise its first letter in the casual voice), its name under it in sans 14sp. Never the app's coloured icon. A blocked app is quieter: a paler pebble, the glyph and name in soft ink. Letting go past a third, or a flick, settles it open, carrying on at the finger's speed and slowing to rest (200 to 460 ms, never overshooting); otherwise it sinks back. Back, a swipe down or a tap on the dim slides it away (220 ms, accelerating; a swipe down leaves at least as fast as the finger). Holding a shortcut opens the app menu: Remove from shortcuts, Reorder shortcuts (Settings › Shortcuts), App info. After the last shortcut, while there are fewer than eight, sits a quieter + tile: the same 64dp pebble but outlined (1.5dp rule on the sheet, no fill), a hand-drawn plus in soft ink, "Add" in soft under it. Above them sits the search field, "Find an app" (`Ink.search`), focused as the sheet settles: the sheet makes room for the keyboard at once and rises in one motion to where it rests on it while the keyboard slides up into that room (never settling and then being lifted again); after that it rides on the keyboard frame by frame, the shortcuts above it still one tap away; Back closes sheet and keyboard together. The + (or holding the sheet's empty space) turns the field into "Find an app to add", with a soft sans 15sp "Tap an app to add it" and a Cancel link over the results; a tap adds the app and the sheet returns to the shortcuts. While there’s text the shortcuts give way to up to five matching apps from everything installed, one per row in casual 22sp (blocked ones in soft ink), or "No app by that name." in soft sans. When nothing has the name typed but a slip of the thumb explains it (a neighbouring key, a missing, extra or swapped letter), the likely apps show under a soft sans 15sp "Close matches"; All apps and Settings › Shortcuts do the same. Clearing the text brings the shortcuts back; Go opens the first match; holding one opens the app menu (add it to the shortcuts or take it off, App info). With none chosen it says "No shortcuts yet" (casual 22sp) over one soft sentence and the sheet's one filled pill, "Add a shortcut". The settings page lists them in a wash panel (glyph, casual name, Remove link; hold and drag to reorder) above "Add an app": a field and the other apps in casual 22sp. With animations off it simply appears and goes. Drawn by `ShortcutSheet` and `ShortcutsPage`.

### Habits
Home gets a few lines under the weather, in the data voice (mono 16sp, tabular): each habit's name (soft, in a shared column of up to 12 characters, longer names ending in "…") then today's number against its goal in ink: "Steps   6,240 / 8,000", "Meditate   5 / 10 min", "Read   not yet". The unit follows minutes always, steps or commits only when the name doesn't already say so, nothing for a script's number; numbers use the locale's separators; a source that isn't counting shows "—". A done habit steps back: the whole line in soft at 62%, its number alone ("9,120", "12 min", nothing for a manual habit) and the hand-drawn check in the accent after it (`ic_check` as an image span: Recursive has no ✓). Up to four habits show whole in the owner's order; more show the three still open first, then "+2 more" (or "+2 done" when the rest are finished), and once every one of five or more is done, one line in ink: "All 5 habits done" with the check. The lines are there only once a habit exists, have no icon, badge or colour beyond the check, and open the Habits page (one 48dp-minimum target); they update whenever habits change or refresh (returning home), never on a timer. Screen readers hear "Habits: Steps, 6,240 of 8,000 steps. Read, done. Open habits." The page lists today's habits: a 44dp wash square (15dp corners) beside each name (casual 22sp) and a mono 14sp status ("Tap when done", "Done", "4,210 of 8,000 steps"). The square is the habit's water level: automatic progress fills it from the bottom with the accent at 38%; done is a solid accent square with the on-accent check. The squares sit on the gutter; the list reaches 12dp past it so their rings aren't clipped. Below the list: a tonal "Add a habit" pill (filled when the list is empty, the page's only action) and a soft hint, "Long-press a habit to change it." The add/edit page stacks casual titles over a name field, a wash panel of kinds (the chosen one an accent pill with a check and a 2dp lift; kinds whose source isn't ready yet in soft body weight with a mono "Coming soon"), the target and app when needed, then Delete (link) left and Add/Save (filled) right. Drawn by `HabitsPage`.

**The check-off moment.** Tapping a manual habit pours the ink in (320 ms, decelerating), the check presses in with the spring as it settles (from 160 ms), and one ring spreads 10dp from the square and fades (700 ms), like a drop landing; the phone gives `CONFIRM`. Un-ticking drains it (200 ms, accelerating). Then it's still. With animations off the square simply changes.

**History and screen time.** Under the foot of the Habits page, a casual 20sp "The last five weeks" heads one row per habit. On the left is its name (casual 18sp) over a mono soft count ("17 of the last 30 days", "6 of 12 days so far", "Started today"). On the right is a grid of 13dp squares (4dp corners, 4dp apart): seven across, five weeks down, today in the last row. It uses the same ink as the list's marks: solid accent for done, accent at 38% rising from the bottom for partly done, wash for missed. Days before the habit began, or still to come, are bare paper. Today wears a 1.5dp accent ring. There are no streaks, totals, colours or motion. "Screen time this week" follows: a mono soft "Last 7 days, on average.", then up to five rows of the app name (sans 16sp) and its minutes a day (mono 14sp soft, right). A blocked app gets a mono 13sp soft "blocked" beside its name, and no other mark. Without usage access, the section is one soft sentence and the link "Allow usage access".

**Moving a habit.** Hold a row and drag it: it lifts (scale 1.02 and a 6dp ink-tinted shadow, 150 ms) and slides with the finger, and its neighbours settle into the gap (200 ms, decelerating). On release it lands with `CONFIRM`. If you hold without dragging, it opens the edit page as before.

**Widget.** For other launchers and the lock screen: a paper card with the system's widget corner and 16dp padding. "Habits" (casual 20sp) sits beside a mono 13sp soft "1 of 3 done today", then each habit as a 28dp mark (wash, ink rising at 38%, or solid accent with the on-accent check) beside its name (casual 17sp). It shows at most six rows, then a mono "and 2 more". It follows light and dark through Still's colours. Its text is Recursive, drawn as tinted glyph bitmaps, because launchers don't load an app's fonts. On a narrow widget the count shortens ("1 of 3 done", "1 of 3") rather than being cut off. Tapping it opens the Habits page.

### Catch-up (experiment)
Home gets one more line in the data voice (mono 16sp) under the habit lines, only when it has something to say: "2 need you" in ink, "Nothing needs you" in soft, or "Not watching notifications" in soft when Still should be watching and isn't. Never a name or a word of a notification, no badge or dot. It is one 48dp target that opens Catch-up; when it changes while home is in view it crossfades like the greeting slot (140 ms out, 280 ms in), and it appears or goes with the same fade. Screen readers hear "Notifications: 2 need you. Open catch-up." The Catch-up page is a deeper page on paper: "Catch up" (casual 32sp) with Back, a mono soft "Since 9:54 · WhatsApp, Gmail +2", then "Needs you", "For later" and "Noise" as casual 20sp headings. A row is the sender or chat in casual 22sp, one or two sans soft lines of why (the model's reason, else the notification's own latest words) and a mono 13sp soft "WhatsApp · 14:02" (plus "· not read by ChatGPT" for withheld items while ChatGPT sorts); a later chat reads "Family · 3 messages" over its summary. Rows press with the paper ripple reaching 12dp past the gutter. Noise is one soft line, "2 others: Wolt, Instagram", that opens to a plain list. While ChatGPT works a mono soft "Reading…" breathes under the headline; rule-sorted items are already there, and when labels land the list settles in once with the same soft fade. Otherwise "Sorted by rules for now." Holding a row offers "This needed me" / "This could have waited" as a system dialog of two choices. No filled pill: nothing here clears, removes or answers. Empty: "Nothing waiting." (casual 22sp) over one soft sentence. Its settings page stacks "Notification access", "Apps" (each app a row with the hand-drawn check when chosen; banks and authenticators faint with a mono "Never read") and "Let ChatGPT sort them" (the switch, the one-line disclosure and the "What needs me" field) as wash panels. Drawn by `CatchupExperiment`.

### Block screen
Shown instead of a blocked app, on paper like any page: the app's name as the headline with Back on the right, one soft sentence that says what opens it ("Opens for the day once these are done.", or "Each habit done gives you 15 min, once a day."), never why you shouldn't. Then the habits as on the Habits page: the ink square, the casual name and a mono line of what's left ("3,200 steps to go", "Tap when done", "Done"). A manual habit ticks right there with the same pour, check and ring; once nothing blocks the app it opens after 650 ms, as the ink lands. While habit sources refresh, a mono soft "Checking today’s habits…" breathes under the sentence (only when an automatic habit is still open); the screen never waits blank. Over an app opened outside Still (a notification, recents) it is the same page in its own activity: Back goes home, and once the app opens the page simply steps aside. A timed unlock gets one quiet toast a minute before it ends ("A minute left."), then the page covers the app again. A banked unlock puts a mono soft "1 unlock banked" at the foot beside the page's one filled pill, "Use 1 unlock (15 min)". No warnings, counters or streaks. Without the accessibility switch, Blocked apps says in one soft line under its intro that apps opened from a notification or recents aren't caught, with the link "Catch them everywhere". Block settings (Habits › Blocked apps) reuse the habit edit page's parts: casual section titles over wash panels of choices, the chosen one an accent pill with a check. A commitment lock adds a "Lock" wash panel at the foot: "Lock until…" as a link, a system dialog of choices and a plain confirmation listing what's held. Once locked the panel's title reads "Locked until Wed 25 Nov" (casual 20sp) over soft one-line points; anything held is marked with a mono "Held" and drawn faint, never with a warning colour or padlock. A block that applies only at some hours, places or with a device says so in one mono soft line under the sentence ("Weekdays 9–18 · At Home"); while where the phone is can't be told yet, a second mono line reads "Checking where you are…" (or "Can’t tell right now, so it applies."). A blocked website gets the same page, titled with its domain ("youtube.com"). Block settings list websites under the apps, each with a Remove link (or a mono "Held"), then an "Add a website" field with an Add link and one soft line: other addresses count too, which browsers work, and that it needs the accessibility switch. Its settings add a "When it applies" wash panel of three rows (Hours, Places, Device), each a medium accent title over its mono value ("Any time", "Anywhere", "Any device"), opening short system dialogs; the permission is asked only after one calm sentence about when Still looks. A block with an NFC tag shows it as one more row with the same ink mark: casual "Tap your tag" over a mono line ("Hold the phone to it", "NFC is off · Tap to turn it on", "This phone has no NFC"); a tap fills the mark like a ticked habit. Its settings add a "Tag to unlock" wash panel: a soft sentence and "Add a tag" link, then "Tag added" (casual 20sp) with one soft line on what it does under the chosen rule and "Change tag" / "Remove" links. Drawn by `BlockScreen`, `BlocksPage` and `BlockWhenForm`.

### Focus
The focus timer for a "Focus minutes" habit, its own full-screen page on paper (`FocusActivity`): the heading "Focus" with Back, a mono soft line ("Write · 10 of 25 min today"), and in the middle the ring: a hand-drawn ink circle (the pen's slight wobble, a 3.2dp accent stroke over a 1.6dp faint echo) with the time in mono 56sp, tabular, and a mono soft word under it ("minutes", "left"). Ready: a segmented track under the ring ("25 min" | your own length, or "Other…", which asks in a dialog) and the page's one filled pill, Start. Running: the ink drains clockwise from the top as the time goes, ticking once a second (a truthful state, so it may run while the view is up); a soft sentence says when it ends; Stop is a tonal pill beside "Back keeps it running." Done: as a habit ticked off, larger: the ink pours into the circle from the bottom (520 ms, decelerating), the on-accent check presses in with the spring from 260 ms, and one ring spreads 16dp and fades (900 ms), with `CONFIRM`; then it's still. "25 min toward Write." under it, Again (link) and Done (filled). The end chime is two soft bell strikes, the second a fifth higher, through a notification channel so Do Not Disturb holds it. On the Habits page and block screen a focus habit reads "10 of 25 min · Tap to focus", or "Focusing now". With animations off the ring simply shows its state.

### Voice keyboard
Still's keyboard for talking (`VoiceKeyboard.java`): a fixed-height paper panel (248dp plus the navigation bar) in Still's own print, Light, Dark or System, since it's chosen like any keyboard rather than floating over an app. The words' line sits in the middle in casual type (20sp, two lines, centred; soft for what the wave will do, ink for your words, the newest inking in as on home), with a 14sp status line under it. At the bottom, three pebbles on one centre line: T on the left (wash; filled where Still won't listen, since it's the way on), the 76dp filled wave in the middle, ⌫ on the right (wash). The field's Enter word ("Go", "Search") is a plain ink link at the top right, only for single-line fields. Tapping the wave dips it into stop (as home's pebble swaps marks) and ⌫ into X; ink rings spread with your voice; stop dips back to the wave while "Transcribing…" breathes under the words. Nothing else moves: the panel arrives with Android's own keyboard slide and adds no motion of its own. Where it won't listen, the wave fades to 35% and the line says why.

### Dictation pebble (over other apps)
The one piece of Still that sits on someone else's screen, so it is the day print whatever the system theme (only Settings › Theme › Dark gives it the night print): a 52dp paper pebble (19dp corners) with a faint ink edge (0.8dp, 16%) and the 4dp ink-tinted lift, carrying a small water line (the same pen: a 2.2dp stroke and a shorter 1.6dp echo at ~43%, parallel at rest). It shows only while you're typing. Tapped, it opens away from its screen edge into a full 196 by 52dp pill (340 ms, decelerate): the hand-drawn X on the left, the wave in the middle now live (swelling and quickening with the voice, tapered into the paper at both ends), and the tick on the right as a 44dp filled ink pebble, the one finishing action. The tick closes it (240 ms) and the pebble's wave drifts and breathes while the words are transcribed, then comes home to its resting shape. Pressing it presses into the paper (no ripple); the X and tick give a light haptic. With animations off it opens and closes at once and the wave holds still. Drawn by `Pebble.java`.

## Motion

**Thesis: everything ends in stillness.** Motion explains a state (pressed, listening, transcribing, thinking) or marks a rare moment, then settles. `Motion.java` holds it all. With the system's Remove animations setting (animator duration scale 0) nothing moves: animators jump to their end and the loops never start; state still shows through icons, colour and words.

- **Press:** every pill, pebble, What's new arrow and segment presses into the paper: scale to 0.96 (pills) or 0.92 (pebbles) in 90 ms, its shadow lowering with it, and springs back in 320 ms with the faintest overshoot. Pebbles tick under the thumb (`VIRTUAL_KEY`). The ink ripple stays. Links keep the plain system ripple.
- **Pages:** shared axis. A deeper page (home → assistant or settings → answer or all apps) fades in rising 14dp in 240 ms; going back settles down from above in 200 ms. The first page after launch appears without motion.
- **Listening:** rings of ink spread from the talk pebble like water around a dropped stone, more often and darker as the voice gets louder (fast attack, slow release); a slow ring every 1.5 s while you're quiet. Each ring spreads 26dp (14dp in the report form) over 1.3 s and fades. The pebble swells up to 6% with the voice. Rings are drawn on the parent's overlay and stop when listening stops.
- **Transcribing and thinking:** the pebble (transcribing) or the status line ("Thinking…") breathes slowly between faint and full, 1.1 s each way, for as long as the work truly runs. When the words land the pebble settles back from 90% with a soft spring.
- **What's new:** the sheet rises from the bottom in 460 ms and slides away in 220 ms; stepping to an earlier change slides in from the left (where its arrow is), a later one from the right.
- **Haptics (follow the system touch-feedback setting):** `CONFIRM` when the assistant opens something (or an exact app name launches) and when a report reaches the Mac; `REJECT` when a request fails.

Durations: 90 to 150 ms feedback, 200 to 260 ms page and step changes, 320 to 460 ms springs and sheets, 1.6 s for the day's pen line. Arrivals decelerate (factor 2); exits accelerate. Anything the finger lets go of carries on at the finger's speed: no pause or jump in speed at the hand-off, and one continuous motion to rest, never a settle followed by a second move. Every animation is recorded and checked frame by frame before it ships (`check-motion` skill, `scripts/motion-check.py`).

### Iconography
Every icon is a vector drawable generated by `scripts/ink-icons.py`: a few strokes in a 24-unit box, each sampled and nudged by a smooth seeded wobble, written with round caps (stroke 1.8 to 2.4). Output is black; the app tints it with the accent (on-accent inside a filled control). Weather doodles (sun, moon, partly, cloud, fog, rain, snow, storm) sit beside the weather line, chosen by `Ink.weatherIcon`. `ic_plus` is the quiet + tile in the shortcut sheet. App glyphs (`ic_app_*`: map, chat, mail, globe, calendar, phone, photo, camera, play, music, book) stand in on shortcuts for apps that ship no monochrome icon layer; an app's own monochrome layer is the one outside drawing Still shows, always tinted in the accent. To add or change an icon, edit the script and regenerate; never hand-edit the XML.

## Do's and Don'ts

### Do:
- **Do** take every colour from `Ink` (paper, sheet, wash, ink, soft, hint, accent, on-accent, rule, marker) and check it in both schemes.
- **Do** use one filled pill per screen for the finishing action; everything else tonal or a link.
- **Do** give every new icon to `scripts/ink-icons.py` so it shares the wobble and stroke family.
- **Do** keep home to clock, date, weather, water line, greeting and the one pebble, plus the habit lines once the owner has added a habit, and the Catch-up line while that experiment is on and has something to say (and, while listening, the one hint line under the words). Shortcuts live a swipe away, never on home itself.
- **Do** keep 28dp gutters, 48dp targets and sp text.
- **Do** respect the animator setting for any motion; the press and pen are the model: one gesture, then stillness. Every loop is bounded by the state it shows, or by a few seconds; the one exception is the water's slow drift, bounded by home being in view.

### Don't:
- **Don't** add a second colour. Vermilion is the report pen and nothing else.
- **Don't** use unicode glyphs, emoji or a stock icon set for icons.
- **Don't** use a system or network font; Recursive ships in the APK.
- **Don't** put a grey or black shadow under a light-scheme control; lift is ink-tinted.
- **Don't** add looping or ambient motion to home beyond the water's slow drift and short tide; nothing on home may move while it is out of view, and nothing else on home may move for more than a few seconds.

### Platform notes
A password input type resets a field's face to monospace; set the sans face again after `setInputType`. Shadows need the parent rows (and on home, the root) to stop clipping children and padding; screens that scroll keep the root clipped, or scrolled content draws under the status bar. Their scroll view takes the bottom inset as padding with `clipToPadding(false)`, so lists run under the gesture bar. Toasts are rendered by the system and keep its style.

## Font recipe

The four instances in `android/app/src/main/res/font/` (~45 KB each) come from `Recursive_VF_1.085.ttf` (OFL; licence in `android/app/src/main/assets/licenses/recursive-OFL.txt`). With fontTools, pin `slnt=0 CRSV=0.5` plus:

| File | MONO | CASL | wght |
|---|---|---|---|
| `still_mono_casual.ttf` | 1 | 1 | 430 |
| `still_sans_casual.ttf` | 0 | 1 | 420 |
| `still_sans.ttf` | 0 | 0.3 | 400 |
| `still_sans_medium.ttf` | 0 | 0.3 | 600 |

```sh
fonttools varLib.instancer Recursive_VF_1.085.ttf slnt=0 CRSV=0.5 MONO=1 CASL=1 wght=430 -o mono_casual.ttf
pyftsubset mono_casual.ttf --output-file=still_mono_casual.ttf --layout-features=kern,liga,calt,tnum,case \
  --unicodes=U+0020-007E,U+00A0-00FF,U+0131,U+0152-0153,U+02C6,U+02DA,U+02DC,U+2013-2014,U+2018-201A,U+201C-201E,U+2022,U+2026,U+2032-2033,U+2039-203A,U+20AC,U+2122,U+2190-2193,U+2212
```

Repeat per row. The subset covers Latin-1 and common punctuation only; widen `--unicodes` if the UI needs more.
