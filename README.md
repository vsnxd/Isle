# Isle: experimental

This branch is for trying out what may come next. For the normal app, its installation and how to use it, go to [`main`](https://github.com/vsnxd/Isle/tree/main).

It is based on 1.6.0 and calls itself 1.7.0-experimental.

## What is different from main

| | main | experimental |
|---|---|---|
| Android's live update chip beside the clock | Always there, so timers, deliveries and so on appear twice | Can be switched off for each app, and the island keeps showing them |
| "Live updates" page in Isle | | Lists the apps with live updates and leads to Android's switch for each one |
| All apps at once | | A ready-made ADB command to switch them off, and one to switch them on again |

### Only the island is left

![A timer appears beside the clock and in the island. Then the chip beside the clock disappears and the island carries on](docs/screenshots/live-chip-experimental.gif)

### One switch per app

In Isle, open "Live updates" under "What it shows" and tap an app. Switch off "Live updates" on the page that opens.

<img src="docs/screenshots/live-switch-experimental.gif" width="300" alt="Tapping Maps in the list, switching off its live updates in Android's settings, and going back to the list, where Maps is now off">

## Good to know

- The chip of an ongoing phone call stays. Android does not let anybody switch it off.
- Android's switch covers the lock screen as well, so these apps show no live updates there either.
- The switch stays as it is after you uninstall Isle. If you want live updates back, switch them on again first.
- An app that may not send notifications is listed too, but its page in Android's settings has no switch.
- The page only appears on phones that have live updates. They came with an update of Android 16.

**Tested** on emulators only: the new page on Android 17 and 18, everything else on Android 15 to 18. Not yet tried on a real phone, or on Android 16 with live updates.

## Try it

There is no download for this branch, so you have to build it. You need JDK 17 or later, the Android SDK and a phone connected through ADB. [More about building](docs/DEVELOPMENT.md#build-and-run).

```bash
git clone -b experimental https://github.com/vsnxd/Isle.git
cd Isle
./gradlew :app:installRelease
```

Your build is signed with your own key. If Isle from the releases page is installed, uninstall it first, which also removes its settings.
