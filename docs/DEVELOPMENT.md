# Developing Isle

How Isle is built, tested and where the platform sets limits. For installing and using it, see the [README](../README.md).

- [Build and run](#build-and-run)
- [Architecture](#architecture)
- [File tree](#file-tree)
- [Libraries](#libraries)
- [Tests](#tests)
- [Manual test checklist](#manual-test-checklist)
- [Platform limitations](#platform-limitations)

## Build and run

You need JDK 17 or later and the Android SDK with platform 37.2. An Android Studio that supports AGP 9.5 takes care of both. On the command line, set `ANDROID_HOME` or put `sdk.dir=/path/to/sdk` into `local.properties`.

```bash
./gradlew :app:installRelease       # optimised build, the one to judge motion on
./gradlew :app:installDebug         # debug build
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug
```

The release build is signed with the debug key, so it installs without any setup. Put your own signing config into `app/build.gradle.kts` before you distribute it.

Open Isle and follow the introduction. It explains both permissions and opens the right system pages. If a switch is greyed out there, Android is holding back an app that was installed from a file: open App info, tap the three dots, choose "Allow restricted settings" and try again. Installing through `adb` or Android Studio avoids this.

To see everything without waiting for a phone call, open **Demo** in the settings.

## Architecture

### One process, three entry points

| Entry point | Job |
|---|---|
| `IsleAccessibilityService` | Owns the overlay: draws, takes touches, scrolls other apps |
| `IsleNotificationListener` | Supplies notifications, and with them the right to see media sessions |
| `MainActivity` | Introduction and settings. The island runs without it |

All three live in one process and share the objects in `IsleGraph` (`IsleApp.kt`), which is wired by hand.

### From an event to the screen

```
 notifications     media sessions     power, audio, ringer, torch     demo
       |                 |                         |                    |
NotificationFeed    MediaMonitor             SystemMonitor        DemoDirector
       |                 |                         |                    |
       +-----------------+------------+------------+--------------------+
                                      |
                                 ActivityHub            applies settings and app rules
                                      | IslandEvent
                                 IslandStore            runs IslandMachine, a pure function
                                      | IslandState
                            IslandSceneController       springs  <---  IslandGestures  <---  fingers
                                      |
                                 IslandScene            one black shape, content clipped inside
                                      |
                                 IslandStage            the island, the pill above a card, further cards
```

Buttons go the other way. A card calls `ActivityHub.perform`, which hands an `ActivityCommand` to the source the activity came from.

### States and priorities

| State | On screen |
|---|---|
| `Idle` | Small black circle around the camera, with an optional outline. Oblong around wide cutouts |
| `Compact` | Icon on the left, live info on the right. Both sides of a centred camera are equally long |
| `Split` | The same pill plus a bubble for a second activity. With "Stacked" chosen, and beside a wide notch, it stays `Compact` and the edges of the next activities show below it |
| `Expanded` | Card with controls, or the quick actions. With several activities the card hangs below the pill, which goes on showing the others. Fanned out, their cards hang below each other |
| `Peek` | Alert that leaves by itself |
| `Hidden` | Nothing, for as long as there is a `Blocker` such as fullscreen, a game or the lock screen |

`IslandMachine.reduce(model, event)` returns the next model and a list of effects (a haptic cue, starting or stopping the peek timer). It has no side effects of its own. `IslandStore` runs it on the main thread and carries out the effects. The full transition table is at the top of `IslandMachine.kt`.

`ActivityQueue` holds ongoing activities. Ringing calls and finished timers come first, then the order **calls > timers > navigation > media > notifications > system alerts**, then the newest. The order can be changed in the settings. Activities of the app in front are left out, because that app shows them itself. Brief alerts do not enter the queue: they peek at once, or wait (three at most) while a card is open or something at least as important is peeking.

### Overlay window

- The type is `TYPE_ACCESSIBILITY_OVERLAY`, the only one open to apps that sits above the status bar and receives touches there.
- `OverlayOwners` gives the service's `ComposeView` its own lifecycle, view model store and saved state registry. The lifecycle follows visibility, so a hidden island does no work.
- `AnchorResolver` works out the position from the display cutout, the status bar, the rotation and the manual offsets. Offsets are stored per display, so the two screens of a foldable can differ.
- The island has its own unit instead of dp. `IslandScale` derives it from the width of the display in pixels, so the island takes up the same share of the screen at every resolution. Compared with plain dp it is up to 15 % smaller on narrow phones and up to 30 % larger on tablets. Android's display size setting still applies, and touch targets never shrink below 48 dp.
- Each part of Android learns of a rotation or a new display size in its own time, and the status bar comes last. `IslandOverlay` therefore checks its measurements again whenever the windows on screen have changed and come to rest.
- The window is always as wide as the display, so the island never depends on a window moving along with it. Only the height changes: once before anything moves and once after the last motion has ended.
- A touchable region leaves everything beside the island to the app below. Android 11 and 12 do not offer one. There the window lets all touches through, and an invisible second window exactly over the island, `TouchPad`, passes them on.
- Windows above the status bar receive no insets of their own. `ScreenWatcher` therefore learns about the notification shade and the app in front from the accessibility window list. It reads types, positions and package names, never text. An app only counts as fullscreen when both this list and the window manager say that the status bar is gone, because what the list contains differs between versions and phones. When the phone turns or the shade closes, the status bar can drop out of that list or turn up in it for a moment. Only what stays that way decides whether an app is fullscreen.

### Motion

- Width, height and corners are one animated value, so they always move together. The bubble is joined to the pill by a liquid neck of two Bézier curves (`Goo.kt`). Everything is drawn as black vector shapes, so the edge stays sharp next to the camera.
- The springs come from Material's `MotionScheme`: `standard()` for Calm, `expressive()` for Expressive and a looser variant for Extra Bouncy. Each one starts with the speed of whatever it interrupts, including a finger. Shapes never use tweens.
- Animated values are only read while drawing and placing. A running animation causes no recomposition and no measuring.
- Content is laid out once at its final size, then fades, scales and sharpens in shortly after the container has started to move. Album art and icons travel between pill, bubble and card.
- With several activities, `IslandStage` puts more than one scene into the window: the island itself, which turns into the first card, the pill above it, and one scene for each further card. A further card starts and ends exactly under the first one, black on black, so it seems to slide out from there. `SharedHost` keeps the window large enough for all of them until the last one rests. How many cards may be open depends on the height of the display, four at most; the rest stays in the pill.
- In a card, artwork, text and buttons share one centre line (`HeaderPlacement`). The text sets it, because it has to stay below a camera in the middle.
- With reduced motion (Android's setting or Isle's own switch) shapes cross-fade and nothing overshoots.
- A resting island draws no frames. There are two loops: the waveform while music plays, and an outline with a moving colour, if somebody chooses one (`OutlineRing`). Both run at 30 fps and stand still while nobody can see them.

### Gestures

`GestureEngine` recognises taps, double taps, long presses and drags. `GestureMap` decides what they do, separately for the idle and the active island, and all of it can be changed in the settings. A single tap only waits when double tap has an action that applies to what is showing. All times are those recorded in the touch events. A busy phone can deliver them late, and a long press must not turn into a tap because of that.

Since Android 12, the status bar claims a finger that moves down quickly. That is welcome for gestures that open the shade. For all others, `ShadeHandover` takes the finger back with a tap of one millisecond on the status bar. The strip leaves the outermost column of pixels free for it.

### Scroll to top

`StatusBarStrip` is a transparent window across the status bar, below the island. A tap on it runs `ScrollToTop`:

1. Go through the active window and choose the largest visible container that scrolls vertically (`ScrollTargetSelector`). Carousels, pagers and sliders are ignored. With two apps side by side, the one under the finger counts.
2. Use `ACTION_SCROLL_TO_POSITION` with row 0 if the container supports it. Chats that fill from the bottom get their last row instead, because that one is at the top.
3. On web pages, ask the topmost element to come into view (`ACTION_SHOW_ON_SCREEN`). Stepping through a long article would take too long.
4. Otherwise repeat `ACTION_SCROLL_BACKWARD` until it fails, nothing changes any more or 3 seconds are over.
5. As a last resort, make short flings with `dispatchGesture`. Each is too short to trigger pull to refresh, and the first one that changes nothing is the last.

If scrolling containers are nested, the outer ones follow once the inner one is at its top. A touch anywhere else on the screen cancels everything.

A downward swipe on the left half of the strip opens notifications, on the right half quick settings. The strip is off on the home screen, on the lock screen, in fullscreen apps, under an open shade, while a screen reader explores by touch, and in excluded apps.

### Live content

| Activity | Recognised by |
|---|---|
| Calls | `CallStyle` or the call category. Without the style, buttons are matched by wording and colour |
| Navigation | The navigation category, plus a short list of map apps |
| Timers | `MetricStyle` (Android 17), the notification's chronometer, or a chronometer inside a custom layout |
| Progress | Progress bars, `ProgressStyle` and Live Updates |
| Messages | `MessagingStyle`, or the message and e-mail categories. Replies go through `RemoteInput` |
| Media | `MediaSessionManager`. The notification only supplies its buttons, and a cover if the session has none |
| System | Broadcasts and callbacks for power, audio devices, ringer and torch |

Android hides apps from each other. Many players look up who sends a command, cannot find Isle and silently drop it. If a player does not react within 0.6 seconds, `MediaMonitor` presses the matching button of its notification (`MediaButtons`), and from then on right away.

Since Android 15, the system hides messages with one-time codes from notification listeners. Isle recognises the placeholder text, says that Android hid the message, and offers no reply.

### Replacing Android's pop-ups

Android has one switch for all pop-ups, `heads_up_notifications_enabled`. With the permission from ADB and the option switched on, `Popups` turns it off, and `NotificationParser.popup` brings everything into the island that would have popped up. The switch outlives Isle's process, so it is only off while the accessibility service and the notification listener run and nothing hides the island. In fullscreen, in games, on the lock screen and when a service stops, Android's pop-ups come back.

If they ever stay off, for example because Isle was uninstalled while the option was on:

```bash
adb shell settings put global heads_up_notifications_enabled 1
```

### Live updates

Since an update of Android 16, apps can show a chip beside the clock, which repeats what the island shows. There is one switch per app, the app operation `POST_PROMOTED_NOTIFICATIONS`. Changing it takes `MANAGE_APP_OPS_MODES`, which Android grants to no app like Isle, not even through ADB. So `LiveUpdates` lists the apps that ask for live updates, reads their switches, opens the right page of the system settings, and writes a command for all of them. The operation has to be set with `--uid`; for the package alone it has no effect.

Without the switch, the notification keeps coming but no longer carries `FLAG_PROMOTED_ONGOING`. `NotificationParser` therefore also accepts what the app asked for.

### Settings

Everything the user can change is one serialisable `IsleSettings` object in DataStore. The live preview draws the same `IslandScene` as the overlay.

### Privacy

- The manifest asks for `VIBRATE`, and for `WRITE_SECURE_SETTINGS`, which installing Isle does not grant. Only a command through ADB does, and it is used for nothing but the switch for Android's pop-ups. AndroidX adds a private permission that keeps other apps away from Isle's own broadcast receivers. If a library ever adds anything beyond that, `CheckPermissionsTask` in `app/build.gradle.kts` fails the build.
- Notification content stays in memory for as long as its notification exists. It is never logged or written to disk. The settings are the only file.
- The accessibility service subscribes to window events only. Scroll to top looks at positions, sizes and supported actions, not at text.
- Backup and device transfer are switched off.
- `adb shell dumpsys activity service app.isle` helps with debugging. It prints states, sizes and the package name of the app in front, never content.

## File tree

```
Isle/
├── build.gradle.kts, settings.gradle.kts, gradle.properties
├── gradle/libs.versions.toml              versions of all libraries
└── app/
    ├── build.gradle.kts                   build types and the permission check
    ├── proguard-rules.pro
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/                       strings, icons, font, service configuration
        │   └── kotlin/app/isle/
        │       ├── IsleApp.kt             objects shared by the activity and both services
        │       ├── MainActivity.kt
        │       │
        │       ├── core/                  the rules, without any Android code
        │       │   ├── LiveActivity.kt    what the island can show
        │       │   ├── ActivityTier.kt    the six priorities
        │       │   ├── ActivityQueue.kt   immutable priority queue
        │       │   ├── ActivityCommand.kt what a user can ask an activity to do
        │       │   ├── IslandState.kt     states, events, effects, model
        │       │   ├── IslandMachine.kt   the state machine
        │       │   ├── IslandStore.kt     runs the state machine and its timer
        │       │   └── Formatting.kt      durations
        │       │
        │       ├── overlay/               everything on top of other apps
        │       │   ├── IsleAccessibilityService.kt
        │       │   ├── IslandOverlay.kt   wires windows, scene, gestures and scrolling together
        │       │   ├── IslandWindow.kt    size, touchable region, keyboard and back
        │       │   ├── TouchPad.kt        takes the island's touches before Android 13
        │       │   ├── OverlayOwners.kt   lifecycle, view models and saved state for Compose
        │       │   ├── OverlayParams.kt   window parameters shared with the strip
        │       │   ├── DisplayReader.kt   reads cutout, status bar and size
        │       │   ├── AnchorResolver.kt  decides where the island lives
        │       │   ├── IslandScale.kt    how large it is at which resolution
        │       │   ├── ScreenWatcher.kt   fullscreen, shade, lock screen, app in front
        │       │   ├── Screen.kt          turns that into reasons to hide
        │       │   ├── IslandSemantics.kt what TalkBack finds
        │       │   ├── Haptics.kt
        │       │   ├── scene/             shape and motion
        │       │   │   ├── IslandSceneController.kt  turns states and drags into springs
        │       │   │   ├── IslandScene.kt            draws the shape and places the content
        │       │   │   ├── IslandStage.kt            island, pill above a card and further cards together
        │       │   │   ├── IslandLayout.kt           sizes and distances
        │       │   │   ├── OutlineRing.kt            optional ring around the camera
        │       │   │   ├── HeaderPlacement.kt        the common centre line in a card
        │       │   │   ├── IslandAnchor.kt, Frame.kt, SceneParts.kt, SceneHost.kt
        │       │   │   ├── Goo.kt                    liquid neck between pill and bubble
        │       │   │   └── SmoothCorners.kt          continuous corners
        │       │   └── content/           what is inside the shape
        │       │       ├── SidesContent.kt           left and right of the camera
        │       │       ├── Cards.kt                  cards, alerts and quick actions
        │       │       ├── HeroArt.kt                artwork and icons that travel
        │       │       ├── Waveform.kt, SeekBar.kt, RollingText.kt
        │       │       ├── IslandButton.kt, ReplyField.kt, ActionVisuals.kt
        │       │       └── IslandEnvironment.kt      colours and callbacks for the content
        │       │
        │       ├── gestures/
        │       │   ├── GestureEngine.kt   recognises gestures, plain Kotlin
        │       │   ├── TouchFeed.kt       feeds it with touch events and timers
        │       │   ├── IslandTouchLayout.kt  shares touches with buttons and text fields
        │       │   ├── IslandGestures.kt  moves the island with the finger
        │       │   ├── GestureMap.kt      gesture to action, with the defaults
        │       │   ├── ActionRunner.kt    carries out actions
        │       │   └── ShadeHandover.kt   who gets a finger that moves down from the top
        │       │
        │       ├── events/                where activities come from
        │       │   ├── ActivityHub.kt     collects all sources, applies settings and app rules
        │       │   ├── EventSources.kt    starts and stops the sources
        │       │   ├── IsleNotificationListener.kt
        │       │   ├── NotificationFeed.kt    notifications to activities, and their buttons
        │       │   ├── NotificationParser.kt  works out what a notification is
        │       │   ├── NotificationText.kt    splits directions, names call buttons
        │       │   ├── ClockReader.kt     finds the clock in custom timer layouts
        │       │   ├── MediaMonitor.kt    media sessions
        │       │   ├── Popups.kt          turns Android's own pop-ups off and on
        │       │   ├── LiveUpdates.kt     which apps show a chip beside the clock
        │       │   ├── MediaButtons.kt    previous, pause and next in a media notification
        │       │   ├── SystemMonitor.kt   power, audio devices, ringer, torch
        │       │   ├── DeviceToggles.kt   torch and ringer switches
        │       │   ├── DemoDirector.kt    demo mode
        │       │   ├── ArtStore.kt, PictureLoader.kt  pictures, in memory only
        │       │   └── AppInfo.kt, PeekTimes.kt, PendingIntents.kt
        │       │
        │       ├── scroll/
        │       │   ├── StatusBarStrip.kt  the transparent touch area
        │       │   ├── ScrollTargetSelector.kt  chooses what to scroll, plain Kotlin
        │       │   └── ScrollToTop.kt     scrolls it
        │       │
        │       ├── settings/
        │       │   ├── IsleSettings.kt    the settings model
        │       │   ├── SettingsRepository.kt  DataStore
        │       │   └── ui/
        │       │       ├── SettingsApp.kt     navigation between the pages
        │       │       ├── HomeScreen.kt, LookScreen.kt, MotionScreen.kt, GesturesScreen.kt
        │       │       ├── ScrollScreen.kt, ActivitiesScreen.kt, AppRulesScreen.kt
        │       │       ├── VisibilityScreen.kt, DemoScreen.kt, AccessScreen.kt, PrivacyScreen.kt
        │       │       ├── IslandPreview.kt   the live preview
        │       │       └── Components.kt      rows, groups, sliders
        │       │
        │       ├── onboarding/
        │       │   ├── Onboarding.kt      the introduction
        │       │   ├── AccessCards.kt     disclosure, consent and live status
        │       │   ├── Access.kt          what has been allowed and what is running
        │       │   └── BatteryGuide.kt    battery settings by manufacturer
        │       │
        │       └── design/                Theme.kt, Type.kt, Motion.kt
        │
        └── test/kotlin/app/isle/          unit tests, in the same packages
```

## Libraries

Versions are in `gradle/libs.versions.toml`, checked against the release notes in December 2026.

| Library | Version |
|---|---|
| Android Gradle Plugin / Gradle | 9.5.3 / 9.9.4 |
| Kotlin | 2.5.0 |
| Compose BOM | 2026.12.00 (UI 1.13.1, Material 3 1.5.0) |
| Activity, Core, Lifecycle | 1.13.1, 1.20.0, 2.11.1 |
| Navigation 3, DataStore, Palette | 1.2.2, 1.3.0, 1.1.0 |
| Coroutines, Serialization | 1.11.0, 1.13.0 |

The font is Google Sans Flex under the SIL Open Font License. It is bundled, and the licence text is in `res/raw/ofl.txt`.

## Tests

The unit tests cover the state machine, the priority queue, the choice of the scroll target, gesture recognition, the gesture defaults, positioning, layout and shapes, the reasons to hide, the parsing of directions and call buttons, clocks, and reading and writing the settings.

Overlays, other apps and real touches need a device. While Isle was being built, the checklist below was worked through on emulators with Android 11 and Android 17, except for the items marked 📱, which need a real phone.

Version 1.0.0 was then checked by script on an emulator for every version from Android 11 to 17: the introduction, all settings pages, gestures, the shade, scroll to top, calls, timers, music, alerts, replies, rotation, display and text size, the lock screen, screen reader access, a restart, and whether a resting island costs anything.

Version 1.1.0 changed fullscreen detection, the size of the island and what a tap does. Those changes and the main gestures were checked on emulators with Android 11, 17 and 18 Beta 2, on a narrow phone and on a tablet.

Version 1.2.0 switches away from the activity of the open app, recognises the timers of current Google Clock versions and reaches players that ignore outside commands. This was checked on Android 11 and 18 Beta 2, with a Media3 player and one that only has notification buttons.

From version 1.3.0 on, only Android 15 to 18 are tested. Older versions back to Android 11 still install, but nothing is checked there any more.

## Manual test checklist

**Setting up**

- [ ] On a fresh install, the accessibility disclosure comes first. Without "I agree" there is no way to the system page.
- [ ] After switching Isle on, the app comes back by itself, the status says "On" and the circle sits around the camera.
- [ ] The same goes for notification access.
- [ ] With both skipped, the settings still open and the home page says what is missing.

**Overlay**

- [ ] The empty island is a circle that hides the camera completely. With content it becomes a pill with equally long sides. The outline changes style, colour, speed and thickness at once, and shows only while the island is empty. Moving and resizing it under "Position and look" changes the preview and the real pill together.
- [ ] Buttons right next to and right below the pill still work in other apps.
- [ ] Rotating the phone keeps an active island on screen, in the right place and working. The same goes for rotating while the screen is off and for another display size. At another resolution it keeps its share of the screen. In landscape it only appears when it has something to show.
- [ ] It disappears in fullscreen video, in games and on the lock screen. Each can be switched off under "Visibility". On the lock screen, a message then shows neither its text nor who sent it.
- [ ] 📱 On a foldable, both screens keep their own position.

**States and motion** (Demo page)

- [ ] Media gives a pill with artwork and waveform. Adding the timer splits off a bubble.
- [ ] A message peeks and leaves by itself. Holding it opens the card, which stays until you close it.
- [ ] An incoming call opens as a card at once.
- [ ] With music and a timer running, opening the clock app leaves only the music in the island. Leaving it brings the timer back. With music alone, opening the music app empties the island.
- [ ] With "Stacked" under "Activities", music and a timer give one pill with a coloured edge below it, a third activity a second edge. Swiping sideways goes through them, also on the open card.
- [ ] With music, a timer and a delivery running, pulling the pill down opens one card below it, and the pill shows the other two. Swiping sideways on the card or the pill, or tapping the pill, changes which card is open. Pulling the card down opens all cards. A swipe up goes back to one card, another one closes it, and a tap beside them closes everything. All buttons on all cards work.
- [ ] Grabbing the island in the middle of any movement works without a jump.
- [ ] A slow drag follows the finger, resists at the limits and springs back. A flick continues at its own speed.
- [ ] Calm, Expressive and Extra Bouncy feel different. "Remove animations" in Android's settings turns movement into fades.
- [ ] 📱 Motion is smooth at 90 or 120 Hz.
- [ ] 📱 Expanding, collapsing, dismissing and reaching a limit each feel different.

**Gestures**

| Gesture | Idle | Active |
|---|---|---|
| Tap | Scrolls to top | Scrolls to top. Music: opens the controls. Other open cards and messages: opens the app |
| Long press | Quick actions | Expands, or quick actions if switched on. Messages and ringing calls always expand |
| Swipe left or right | Brings back the activity dismissed last | Next activity. If there is only one, brings back a dismissed one |
| Swipe up | Nothing | Collapses or dismisses. With several cards open: back to one |
| Swipe down | Notifications | Expands. On an open card, with more going on: opens all cards |
| Double tap | Nothing until set | Play or pause (media) |

- [ ] Every row works as listed, and tapping outside closes a card.
- [ ] On the open music card, only a tap on the artwork opens the app.
- [ ] Pulling the island open opens the card only, never the notification shade, no matter how quick the pull is.
- [ ] A changed gesture works at once and survives a restart.

**Scroll to top**

- [ ] Tapping the status bar works in a long settings page, a browser, a chat and a feed. So does tapping the island itself, empty or with something in it.
- [ ] A feed with pull to refresh stops at the top and does not refresh.
- [ ] Touching the screen stops it immediately.
- [ ] On a screen without a list, the island shakes.
- [ ] Swiping down on the left opens notifications, on the right quick settings.
- [ ] In an excluded app, the status bar behaves as if Isle were not there.

**Live content**

- [ ] A phone call shows the caller, can be answered and declined, and counts its duration.
- [ ] A timer from the clock app counts down and can be paused.
- [ ] 📱 Your map app shows the next turn, distance and arrival time.
- [ ] 📱 Your music app shows its artwork. Seeking, pausing and skipping work.
- [ ] 📱 A reply from the island arrives in your chat app and shows "Sent".
- [ ] 📱 On Android 15 or later, a message with a login code says that Android hid it.
- [ ] Charging, low battery, ringer and torch show up. 📱 So do Bluetooth headphones.

**Accessibility**

- [ ] 📱 TalkBack reads what the island shows and offers all actions.
- [ ] At 200 % font size, no text in the settings or the cards is cut off.

**Recovery and privacy**

- [ ] The island is back after a restart of the phone, without opening the app.
- [ ] After a forced stop, the home page says that Isle is off or stopped and leads to the fix.
- [ ] 📱 The island is still there after a night with the phone's battery saver on.
- [ ] With "Replace Android's pop-ups" on, messages and other notifications appear in the island only. In a fullscreen app and after switching Isle off, Android's pop-ups are back.
- [ ] Under "Live updates", tapping an app opens its page in the system settings. After switching it off there, the app moves to the other group, its chip is gone with its next update, and the island still shows it.
- [ ] App info lists no permissions, and `adb logcat` shows no message text.

## Platform limitations

**Access**

- Drawing above the status bar and scrolling other apps both need an accessibility service. Google Play only accepts that with a declaration and a review, and may refuse. Isle declares that it is not an accessibility tool.
- Android 17's Advanced Protection mode blocks accessibility services like this one. Isle cannot run while it is on.
- From Android 13 on, apps installed from a file need "Allow restricted settings" first.
- After a forced stop, Android switches the service off. Only the user can switch it on again.
- Some manufacturers stop background apps to save power. Isle explains where to change that, but cannot prevent it.

**What Android keeps to itself**

- Android's own pop-ups still appear unless Isle has been given a permission through ADB. The chips of live updates do too, unless they are switched off for each app in the system settings or through ADB. The chip of an ongoing call cannot be switched off.
- While the touch strip is on, icons and chips in the status bar cannot be tapped.
- The clock and the status icons cannot be moved. A wide island can cover them.
- The notification shade follows the finger on Android 12 and later, and only after a quick swipe. Otherwise it opens by itself.
- Some manufacturers give a tap on the status bar a meaning of its own. Pulling the island down quickly may trigger it, because Isle has to tap the status bar to keep the shade closed.
- The island's touch area is made of rectangles at least 48 dp high. Small areas around its rounded corners belong to it as well.
- Silent mode needs Do Not Disturb access, which Isle does not ask for. Its ringer button switches between sound and vibration.

**Scrolling**

- Only what an app describes to accessibility services can be scrolled. Some games, maps and custom-drawn apps describe nothing.
- Older list types can only be scrolled step by step. A very long one may need several taps, because each stops after 3 seconds.
- Web pages depend on what the browser engine tells accessibility services. This was tested with Android's WebView. Firefox uses its own engine and was not tested.

**Content**

- Apps decide what they put into notifications and media sessions. What is not there cannot be shown.
- Timers in custom layouts and unmarked call buttons are recognised by their structure and wording. Unusual apps can be missed.
- Messages hidden by Android stay hidden.
- Players that do not accept commands from Isle can be paused and skipped through their notification, but not wound to a position.
- The waveform is an animation. Reacting to the real sound would need the microphone permission.
- Artwork that a player only gives as a web address is not loaded, because Isle cannot go online.
- Bluetooth alerts cover audio devices only and show no battery level.
- Games are recognised by the category in their manifest. Others need an app rule.

**Older versions**

- Android 11 has no blur and no wallpaper colours. Isle uses its own palette there.
- On Android 11 and 12, a narrow area around an open card does not reach the app below while another accessibility service, such as TalkBack, is switched on.

Isle is available in English only.
