# Isle: experimental

This branch is for trying out what may come next. For the normal app, its installation and how to use it, go to [`main`](https://github.com/vsnxd/Isle/tree/main).

It is based on 1.7.0 and calls itself 1.8.0-experimental.

## What is different from main

| | main | experimental |
|---|---|---|
| Opening an activity while others are running | The card covers the pill, the others are out of sight | The card opens below the pill, and the pill shows the others |
| Swiping down on an open card | Nothing | Opens the cards of all activities, one below the other |
| Android's live update chip beside the clock | Always there, so timers, deliveries and so on appear twice | Can be switched off for each app, and the island keeps showing them |
| "Live updates" page in Isle | | Lists the apps with live updates and leads to Android's switch for each one |
| All apps at once | | A ready-made ADB command to switch them off, and one to switch them on again |

### Several cards

| One card open | Swiped to the next | All cards open |
|---|---|---|
| ![A timer card below the pill, which shows music and a delivery](docs/screenshots/cards-one-experimental.jpg) | ![The music card is open now, and the pill shows the delivery and the timer](docs/screenshots/cards-swiped-experimental.jpg) | ![Timer, music and delivery cards one below the other](docs/screenshots/cards-all-experimental.jpg) |

- **Swipe down on the pill** to open the top activity. The others stay in the pill.
- **Swipe left or right** on the card or the pill to change which one is open. Tapping the pill opens what it shows.
- **Swipe down on the card** to open all cards. Up to four fit, fewer on small displays and in landscape. The rest stays in the pill.
- **Swipe up** to go back to one card, and once more to close it. A tap beside the cards closes them all.

<img src="docs/screenshots/cards-experimental.gif" width="300" alt="Opening the timer, swiping to music and back, opening all cards and closing them again">

This follows "Several activities" under "Activities". With "Only the first", a card still opens alone.

## Tested

On emulators only

