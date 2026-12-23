# Isle

Isle turns the camera cutout of an Android phone into a small live island. It shows calls, timers, directions, music, deliveries and messages while they happen, and scrolls any app back to the top with a tap.

| | | |
|---|---|---|
| ![The outline around the camera: rainbow, circling light and pulsing](docs/screenshots/outline-1.6.0.gif) | ![A timer stacked on top of music, swiped to switch](docs/screenshots/stacked-1.6.0.gif) | ![A timer with music in a bubble beside it, swiped to switch](docs/screenshots/two-1.6.0.gif) |
| ![Music opens into artwork, seek bar and controls](docs/screenshots/music-1.6.0.gif) | ![An incoming call is answered and becomes a pill](docs/screenshots/call-1.6.0.gif) | ![Directions open into a card with the next turn](docs/screenshots/navigation-1.6.0.gif) |
| ![A message appears and makes way for music again](docs/screenshots/message-1.6.0.gif) | ![Holding the empty island opens quick actions such as flashlight and screenshot](docs/screenshots/quick-actions-1.6.0.gif) | ![Short alerts: charging and headphones connected](docs/screenshots/alerts-1.6.0.gif) |

## Install

Install Isle through ADB. Android 13 and later block the accessibility permission for apps that are opened as a file on the phone, and ADB avoids that. You need Android 11 or later and a computer with [ADB](https://developer.android.com/tools/releases/platform-tools).

1. On the phone, turn on [USB debugging](https://developer.android.com/studio/debug/dev-options) and connect it to the computer.
2. Download the APK from the [latest release](https://github.com/vsnxd/Isle/releases/latest).
3. In the folder with the download, run:

   ```bash
   adb install -r Isle-1.7.0.apk
   ```

4. Open Isle and follow the introduction. It explains the two permissions it needs, accessibility and notification access.

## Use

| Gesture | Empty island | With something in it |
|---|---|---|
| Tap | Scroll to top | Scroll to top. Music: open the controls |
| Hold | Quick actions | Open the card, or quick actions if you prefer |
| Swipe down | Notifications | Open the card |
| Swipe sideways | Bring back what you dismissed | Next activity, or what you dismissed |
| Swipe up | | Close or dismiss |
| Double tap | | Play or pause music |

Tapping the status bar beside the island scrolls to the top as well, whatever the island shows. While an app is open, the island leaves out its activity. Several activities can sit side by side or be stacked. All gestures, the size, colours, motion, priorities and an optional outline around the camera can be changed in the app. "Play the demo" shows everything once.

### Replace Android's pop-ups

Isle can show all pop-up notifications in the island instead of Android's own. Run this once, then switch it on in Isle under "Pop-ups":

```bash
adb shell pm grant app.isle android.permission.WRITE_SECURE_SETTINGS
```

Switch it off again before you uninstall Isle, or Android's pop-ups can stay off.

## Good to know

- **Private:** Isle has no internet permission. Notifications are only held in memory, and nothing is logged.
- **Tested on Android 15 to 18:** 15 to 17 on emulators only, 18 Beta 2 also on a Pixel 9 Pro. Isle installs on Android 11 and later, but versions before 15 are no longer tested.
- Android 17's Advanced Protection does not allow apps like Isle.

## Versions

<details>
<summary>What changed in each version</summary>

**1.7.0**
- Holding an activity can open quick actions instead of its card.
- Screen readers announce what a long press really does.

**1.6.0**
- Several activities can be stacked. The edges of the ones below show that there is more to swipe to.
- The outline has new styles: spinning rainbow, pulsing and a circling light, with adjustable speed.
- The outline shows only while the island is empty.

**1.5.0**
- The empty island is a circle around the camera.
- Optional outline around the camera, with a colour and thickness of your choice.
- An activity leaves the island completely while its own app is open.
- Fixed: the music animation used some battery while the island was hidden.

**1.4.0**
- Swipe sideways on the empty island to bring back what you dismissed.

**1.3.0**
- Isle can replace Android's own pop-up notifications.
- Icons, text and buttons in the expanded island are on one line.

**1.2.1**
- First public version.

</details>

Written in Kotlin with Jetpack Compose. [How to build it, how it works and all known limitations](docs/DEVELOPMENT.md).
