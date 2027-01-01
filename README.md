<img src="Sliver_Game_Panel_icon.png" width="160" alt="Sliver Game Panel app icon">

# Sliver Game Panel

Sliver Game Panel is a lightweight overlay for Android tablets. A thin line sits on the edge of the screen. Pull it out and a side drawer opens with live CPU, GPU, and battery temperatures, FPS, and RAM (or a heat reading on non-Snapdragon tablets). It is useful for game mapping (like save state or load state buttons), as a controller stick mouse, for temperature alerts, for flashcard apps, and for scrolling media. It is built on the Snapdragon Samsung Galaxy Tab S9+. It is fully offline and needs no root, Shizuku, ADB, or Internet permission.

Sliver Game Panel is a work in progress. New features are added often, and some are still being fine-tuned.

## Features

1. **Thin edge line.** When closed, Sliver Game Panel is a thin violet line on the edge of the screen, so it stays out of the way of the game. You can drag it up or down, or move it to the other side.
2. **Info style.** An optional wider line that shows CPU temp, GPU temp, and FPS without opening the drawer. Off by default.
3. **Idle opacity.** The line can fade when you are not using it, so it nearly disappears during play.
4. **Pull-out drawer.** Pull the line and the drawer follows your finger, like a real drawer. Push it back or tap the game to close it.
5. **Stats.** Live CPU, GPU, and battery temperatures, FPS, and RAM use, each with a bar that turns from violet to amber to rose as it gets hotter or fuller. The stats stay on a strip down the side of the drawer while it is open.
6. **Temperature alert.** Set a temperature (or a heat percent), and the line pulses when it is crossed, even while the drawer is closed.
7. **Celsius or Fahrenheit.** Pick which one is shown everywhere.
8. **Button mapping.** Map a controller button, a keyboard key, or a combination of them, to a spot on the screen. Pressing it taps that spot. This is for the on-screen-only buttons in emulators, like save state, load state, rewind, or the menu.
9. **Profiles.** Save as many button maps as you want, name them (for example, one per game), and switch between them from the drawer.
10. **Mapping on/off switch.** Turn mapping off without losing anything. When it is off, your controller buttons and keyboard keys go straight to the app, so you can type normally.
11. **Portrait and landscape.** Spots are saved for each orientation. A spot placed in landscape is paused in portrait instead of tapping the wrong place.
12. **Quick settings tile.** Turn Sliver Game Panel on or off from the quick settings pull-down, over any app. If it was on, it comes back on after a restart.
13. **Heat reading.** On non-Snapdragon tablets that block the chip temperatures, a Heat row shows how close the tablet is to slowing down, using Android's own thermal status.
14. **Tap flash.** An optional flash on screen each time a mapped button taps, so you can see it worked.
15. **Special buttons.** Extra button types from "+ Special":
    1. **Scroll up and scroll down.** Smooth scrolling for books, PDFs, and flashcards. Set how far and how fast.
    2. **Turbo tap.** Taps a spot over and over while the button is held. Set the taps per second.
    3. **Stick mouse.** Use a controller stick as a mouse pointer, with left click, drag, right click, back, pinch zoom, and flipping home screen pages at the edge. Great for reading and browsing.
    4. **Home, Recents, and Back.** Map controller buttons to Android's system buttons.
    5. **Swipe left and right.** One press swipes sideways where you place the circle. Turns pages and flips flashcards. Set one or both directions, how far, and how fast.
    6. **Screenshot.** One press takes a screenshot.
    7. **Media volume.** Turn the media volume up or down from the controller. Hold to keep changing it. Set one or both.

## Device support

1. Sliver Game Panel is built and tested on the Snapdragon Samsung Galaxy Tab S9+ (One UI 8, Android 16).
2. On other chips or devices, the chip temperatures may not be readable, so the Heat reading is shown instead. Everything else still works.
3. Needs Android 12 or newer. Mapping stick and D-pad directions, and the stick mouse, need Android 14 or newer.
4. Total RAM will read lower than the number on the box. A 12 GB tablet usually shows about 10 GB. That memory is not missing. Part of it is set aside at startup for the modem, GPU, display, and security chip, and Android never sees it.
5. While a profile uses the stick mouse or any stick or D-pad direction, the sticks and D-pad only work in Sliver Game Panel and do not reach the game. This is an Android rule. For games, use a profile with only buttons mapped.

## Permissions

1. **Display over other apps.** Draws the line, the drawer, and the mouse pointer on top of other apps.
2. **Accessibility service.** Used only to read your mapped controller buttons, keyboard keys, and sticks, and turn them into screen taps, scrolls, swipes, mouse clicks, pinch zoom, screenshots, media volume, and Home, Recents, and Back. No other data is read or collected.
3. **Notifications.** Shows the status notification that keeps the overlay running while it is on.

Sliver Game Panel has no Internet permission and makes no network requests. Nothing leaves your device.

## Accessibility

Because the accessibility service turns controller buttons into screen taps and system actions, it may also help people who need spare buttons mapped to on-screen actions. If you have an idea for an accessibility use, or any other ideas or requests, please reach out using the contact under Contributors.

## License

PolyForm Noncommercial 1.0.0. See `LICENSE.md`.

## Contributors

1. **ATLVSCW**\
   Creator, Designer, and Maintainer
2. **Peteybytes**\
   Version 1 Developer and Collaborator\
   Contact: pete@peteybytes.com
