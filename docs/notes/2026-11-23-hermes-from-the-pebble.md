# Hermes from the dictation pebble: UX options (2026-11-23)

Design only; nothing here is built. Pedro's idea: the wavy dictation pebble that floats over other apps (`DictateService`) could also reach his Hermes agent, "AI help in any app in one click". The constraint: plain dictation, the pebble's whole job today, must stay as easy as it is: tap, speak, tick, words typed in.

What Hermes would do there: the same as from home (text in, text out through the companion, see implementation.md#hermes-from-home), but with the field as context, for example "reply to this saying I'll be late", "make this kinder", "translate this to Portuguese". The result is text **offered** for the field, never sent or acted on; Pedro still presses the app's own send button. That keeps the rule that replies are text, never device commands.

## Option A: say "Hermes" first (no new control)

Dictate as today. If the transcript starts with a wake word ("Hermes, …"), the words after it go to Hermes with the field's text, and the reply appears as a preview in the pill: **Insert** / **Cancel**.

- Pros: zero new UI; the tap-speak-tick path is untouched for everything else.
- Cons: invisible (nothing tells you it exists); misfires when you're dictating a sentence that starts with "Hermes"; the wait for Hermes (seconds, sometimes far longer with tools) happens inside a pill designed for a two-second transcription.

## Option B: hold the pebble for Hermes (recommended)

Tap stays dictation, exactly as now. **Hold** the pebble (it already responds to drags; a hold of about 400 ms without movement is distinct) opens the same pill in a second tint with a small "Hermes" label, so you always know which you're talking to. Speak, tick: the pill becomes a small card above the keyboard with Hermes's reply streaming in, and **Insert** (puts it in the field, replacing the selection if there is one), **Copy**, **Cancel**. The field's current text goes along as context only in this mode.

- Pros: plain dictation keeps its one tap; one gesture to learn, discoverable through the What's new card and the Experiments switch; the label and tint make it impossible to send something to Hermes by accident; the reply never lands in the field without a tap.
- Cons: hold competes with drag-to-move (needs a clear threshold, checked with check-motion); a card over other apps is new surface to design and test.

## Option C: a second, smaller pebble

While the Hermes experiment is on, a smaller "H" pebble sits beside the wave pebble.

- Pros: most discoverable; no gesture to learn.
- Cons: doubles the overlay, crowds small screens, and puts an AI button next to every text field, which is the opposite of Still's quiet. Easy to hit by mistake.

## Recommendation

**B**, behind its own experiment switch ("Hermes from the pebble"), separate from "Hermes from home" so either can be turned off alone. It needs a new hook kind (say `Experiment.Pebble`: may this experiment take the hold, and what to do with the words) at one marked place in `DictateService`, so dictation itself isn't refactored. Before building: decide the hold threshold with drag on the emulator, design the reply card (DESIGN.md), and decide what field context is sent (the field's text only, capped, never other screen content).
