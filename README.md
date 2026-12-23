# Isle

Isle turns the camera cutout of an Android phone into a small live island. It shows calls, timers, directions, music, deliveries and messages while they happen, and scrolls any app back to the top with a tap.

| | | |
|---|---|---|
| ![A timer in the pill, with music in a bubble beside it](docs/screenshots/pill.jpg) | ![Music with artwork, seek bar and controls](docs/screenshots/music.jpg) | ![An incoming call with decline and answer](docs/screenshots/call.jpg) |
| ![Navigation with the next turn](docs/screenshots/navigation.jpg) | ![A message with a reply field](docs/screenshots/message.jpg) | ![Quick actions such as flashlight and screenshot](docs/screenshots/quick-actions.jpg) |

## Install

You need Android 11 or later.

1. Download the APK from the [latest release](https://github.com/vsnxd/Isle/releases/latest) and open it on your phone.
2. Open Isle and follow the introduction. It explains the two permissions it needs, accessibility and notification access.
3. If a switch is greyed out, open App info, tap the three dots, choose "Allow restricted settings" and try again.

## Use

| Gesture | Empty island | With something in it |
|---|---|---|
| Tap | Scroll to top | Scroll to top. Music: open the controls |
| Hold | Quick actions | Open the card |
| Swipe down | Notifications | Open the card |
| Swipe sideways | | Next activity |
| Swipe up | | Close or dismiss |
| Double tap | | Play or pause music |

Tapping the status bar beside the island scrolls to the top as well, whatever the island shows. All gestures, the size, colours, motion and priorities can be changed in the app. "Play the demo" shows everything once.

## Good to know

- **Private:** Isle has no internet permission. Notifications are only held in memory, and nothing is logged.
- **Tested on emulators only**, with Android 11 to 18 Beta 2, not yet on real phones.
- Android 17's Advanced Protection does not allow apps like Isle.

Written in Kotlin with Jetpack Compose. [How to build it, how it works and all known limitations](docs/DEVELOPMENT.md).
