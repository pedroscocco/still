---
version: 1
slug: "java-dev-still-launcher-mainactivity-java-69b55497"
primary_target: "android/app/src/main/java/dev/still/launcher/MainActivity.java"
related_targets: ["android/app/src/main/java/dev/still/launcher/ReportDialog.java","android/app/src/main/java/dev/still/launcher/WhatsNew.java"]
---

# Still, every screen (Android launcher)

Scope: all Still screens: Home, Assistant composer and retry row, Answer, Settings, All apps, Report dialog, What's new card, dialogs. Mode: Operate (a launcher and its tools; code-led build).

Audience and job: the owner, glancing at his phone dozens of times a day; open something or ask one thing, then leave. Constraints: behaviour and copy unchanged; home stays sparse; Java views; fonts bundled (OFL); light follows system (paper), dark (ink-night).

## Direction contract

THESIS: Still is a single cobalt ink printed on pale paper, a quiet risograph of a phone. It refuses the launcher default of black glass, thin system sans and grey icon grids, and refuses decoration: the one ink does every job.

OWN-WORLD: paper #EDEBE6 with cobalt ink #2630C4 (secondary ink #4A51AC, wash #DEDDEA); at night the print inverts to ink-night #121538 with paper-white #E8E6F4 and periwinkle #AFB5FF. Recursive in three voices: Mono Casual for numbers and data, Sans Casual for spoken words (greeting, answer, composer, titles), semi-casual Sans for body and controls. Chunky pill and pebble controls with soft offset shadows, tonal wash panels, hand-drawn ink line icons with slight wobble. A vermilion correction pen exists only for report markup.

STORY: the owner sees the time, the day and the weather as a calm printed page, knows the one button that matters, asks, and is back on the page.

FIRST VIEWPORT: Home: large Mono Casual clock top-left (~84sp), date and weather (with a small hand-drawn weather doodle) in Mono Casual below; empty paper; near the bottom a hand-drawn ink wave line across the width; under it the greeting in Sans Casual 28sp left and the ink pebble assistant button (64dp, wave mark) right.

FORM: brief-pinned world (one ink on paper, hand-made, calm), translated into native Android Views; signature move: the still-water line, a hand-drawn wave that draws itself in once when home appears, and the same wobbling ink line language in every icon. seed:5003b5c72c67f1f6 (rolled after the build at the finish review's request; the brief pins the world, and a pinned direction beats the roll, so the assignment did not change it)

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
