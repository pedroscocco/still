---
# still-uqsk
title: Blocks outside Still without accessibility (spike)
status: completed
type: task
created_at: 2026-11-30T11:42:26Z
updated_at: 2026-11-30T11:42:26Z
parent: still-0gdm
---

Spike: detect the app in front with UsageStatsManager events and cover it from a foreground service; measure cover latency and what background-start permission it needs. Websites can't be blocked this way. See docs/notes/2026-11-30-why-banks-flag-still.md, proposal 2.

## Summary of Changes

- Prototype on branch `t3/blocks-without-accessibility`: experiment **Blocks without accessibility** (`usageblocks`; `UsageBlocksExperiment`, `UsageBlocksWatch`). It polls `UsageStatsManager.queryEvents` for `ACTIVITY_RESUMED` every 500 ms, only while the screen is on and some block holds an app, and covers a locked app with the existing `BlockActivity`. It needs Still as the default home and usage access. No foreground service and no overlay.
- Two new hooks: `Experiment.Background` (in `StillApp.onCreate`) and `Experiment.BlocksOutside` (in `BlocksPage`, hiding the "aren't caught" line). Both are small additive edits, marked `// Experiments hook`.
- Measured on an API 36 emulator: the block screen starts 0.24–0.41 s after the tap (median, 250–500 ms poll), from notifications and from recents. Today's accessibility watch took 0.93–1.76 s. CPU is about 0.5 ms per poll (about 0.1% of one core while the screen is on); nothing with the screen off.
- Background start: the default-home exemption (`BAL_ALLOW_ALLOWLISTED_COMPONENT`) allows it. When Still isn't home it's `BAL_BLOCK`. A foreground service doesn't help.
- Findings and recommendation: docs/notes/2026-11-30-blocks-without-accessibility.md. docs/implementation.md (Experiments) and a 0.11.0 What's new entry are updated.
- Not done: the "A minute left." toast; blocked websites, which can't work without accessibility (alternatives are in the note); testing with Nubank on Pedro's phone; updating the commitment-lock text.
