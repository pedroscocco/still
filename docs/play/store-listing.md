# Store listing

Play Console › Grow › Store presence › Main store listing. English (United States) as the default language.

- **App name** (30 characters max): `Still: a quiet home screen`
- **Category:** Personalization. Tags: Launcher, Productivity.
- **Contact email:** Pedro's public developer email, which is shown on the listing.
- **Privacy policy URL:** see [privacy-policy.md](privacy-policy.md).

## Short description (80 characters max)

> A quiet home screen: time, weather, your habits, and one button to ask.

That's 71 characters.

## Full description (4,000 characters max)

> Still is a home screen that is mostly empty on purpose.
>
> Home shows the time, the date, the weather and a greeting. There is one button. Tap it and say what you want: directions, a song, a message to someone, a timer, an event. Still opens the right app with it already filled in, or gives you one short answer. Then it gets out of the way.
>
> Nothing is sent, booked or bought on its own. The assistant can only open apps through a small set of checked actions, and you always press the last button yourself.
>
> **Ask, or open something**
> • Speak or type one thing. Still opens Maps with the route, Spotify with the search, your messaging app with the message drafted, the clock with the timer set.
> • App names open instantly, even offline.
> • Uses your own ChatGPT sign-in. No account with Still.
>
> **Habits**
> • A short list for today: walk, read, meditate, less time in an app.
> • Ticks itself off from Health Connect (steps, exercise, mindfulness) and from screen time, if you allow it.
> • The last five weeks at a glance, and a widget for the lock screen.
>
> **Blocks**
> • Choose apps that wait until today's habits are done, or only at certain places or times.
> • A calm block screen instead of the feed. Back goes home.
>
> **Dictate anywhere (optional)**
> • A small wave appears while you type. Tap it and speak; your words are transcribed on the phone and typed in.
>
> **Made to be calm**
> One ink on paper, light by day and dark at night. Hand-drawn icons. A line of still water that moves when you touch it. Motion settles back to stillness, and Android's Remove animations setting turns it off.
>
> **Accessibility service**
> Still includes an optional accessibility service. Turned on, it lets Still type dictated words into the text box you're using in other apps, and show its block screen when an app or website you blocked opens (it reads the web address in Chrome, Brave, Firefox, Edge and Samsung Internet for this). It doesn't read anything else on screen, and nothing it sees leaves your phone. Still is not an accessibility tool, and the service is off until you turn it on.
>
> **Privacy**
> No ads, no analytics, no tracking. Speech is transcribed on the phone. Your prompts go only to your own ChatGPT account. See the privacy policy for everything Still uses.

Keep the **Accessibility service** paragraph. Play's accessibility policy requires the listing to say how the API is used.

## Graphics needed

| Asset | Size | Notes |
|---|---|---|
| App icon | 512 × 512 PNG, 32-bit, under 1 MB | The two-bar mark (`ic_still`) in cobalt ink on paper. Play applies the round mask itself. |
| Feature graphic | 1024 × 500 JPEG or 24-bit PNG | Paper background, the mark, and the line of water. No text needed. |
| Phone screenshots | 2–8, 16:9 or 9:16, each side 320–3840 px (1080 × 2400 from the Pixel 9a emulator is fine) | See below. |

Screenshots, all taken on the emulator with made-up data only (never report screenshots or Pedro's real data):

1. Home, light: time, weather and greeting.
2. Home, dark.
3. The assistant composer with a prompt typed ("Directions to the airport").
4. An answer card.
5. Habits: today's list and the five-week view.
6. A block screen.
7. Shortcuts sheet (swipe up).
8. Dictation in another app: the wave next to a text field.

Take them with `adb exec-out screencap -p` on your own AVD. Look at each one by eye before uploading.
