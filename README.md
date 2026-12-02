# Sliver Game Panel

Sliver Game Panel is a lightweight Android overlay for emulator gaming on tablets. A thin line sits on the edge of the screen. Pull it out and a side drawer opens with live CPU, GPU, and battery temperatures, FPS, and RAM. You can also map spare controller buttons to on-screen taps, like save state or load state. It is built on the Snapdragon Samsung Galaxy Tab S9+. It is fully offline and needs no root, Shizuku, ADB, or Internet permission.

## Features

1. **Thin edge line.** When closed, Sliver Game Panel is a thin violet line on the edge of the screen, so it stays out of the way of the game. You can drag it up or down, or move it to the other side.
2. **Info style.** An optional wider line that shows CPU temp, GPU temp, and FPS without opening the drawer. Off by default.
3. **Idle opacity.** The line can fade when you are not using it, so it nearly disappears during play.
4. **Pull-out drawer.** Pull the line and the drawer follows your finger, like a real drawer. Push it back or tap the game to close it.
5. **Stats.** Live CPU, GPU, and battery temperatures, FPS, and RAM use, each with a bar that turns from violet to amber to rose as it gets hotter or fuller. The stats stay on a strip down the side of the drawer while it is open.
6. **Temperature alert.** Set a temperature, and the line pulses when it is crossed, even while the drawer is closed.
7. **Celsius or Fahrenheit.** Pick which one is shown everywhere.
8. **Button mapping.** Map a controller button, a keyboard key, or a combination of them, to a spot on the screen. Pressing it taps that spot. This is for the on-screen-only buttons in emulators, like save state, load state, rewind, or the menu.
9. **Invisible during play.** Mapped spots show only while you are placing them. While you play, nothing is drawn over the game.
10. **Profiles.** Save as many button maps as you want, name them (for example, one per game), and switch between them from the drawer.
11. **Mapping on/off switch.** Turn mapping off without losing anything. When it is off, your controller buttons and keyboard keys go straight to the app, so you can type normally.
12. **Portrait and landscape.** Spots are saved for each orientation. A spot placed in landscape is paused in portrait instead of tapping the wrong place.
13. **Quick settings tile.** Turn Sliver Game Panel on or off from the quick settings pull-down, over any app. If it was on, it comes back on after a restart.

## Device support

1. Sliver Game Panel is built and tested on the Snapdragon Samsung Galaxy Tab S9+ (One UI 8, Android 16).
2. On other chips or devices, the temperature readings may not work, because the file that holds them may not be readable there. Everything else still works.
3. Needs Android 12 or newer.
4. Total RAM will read lower than the number on the box. A 12 GB tablet usually shows about 10 GB. That memory is not missing. Part of it is set aside at startup for the modem, GPU, display, and security chip, and Android never sees it.

## Permissions

1. **Display over other apps.** Draws the line and the drawer on top of the emulator.
2. **Accessibility service.** Used for one job only: catching your mapped controller buttons and keyboard keys and turning them into taps on the screen. No other data is read or collected.
3. **Notifications.** Shows the status notification that keeps the overlay running while it is on.

Sliver Game Panel has no Internet permission and makes no network requests. Nothing leaves your device.

## Accessibility

Because the accessibility service turns controller buttons into screen taps, it may also help people who need spare buttons mapped to on-screen actions. If you have an idea for an accessibility use, or any other ideas or requests, please reach out using the contact under Contributors.

## Getting it

Downloads are posted on this repo's Releases page. Test builds are marked as pre-releases and named "Build 1", "Build 2", and so on. Official releases are named "Official Release 1", "Official Release 2", and so on. Both install over each other.

## License

PolyForm Noncommercial 1.0.0. See `LICENSE.md`.

## Contributors

1. **ATLVSCW**\
   Creator, Designer, and Maintainer
2. **Peteybytes**\
   Version 1 Developer and Collaborator\
   Contact: pete@peteybytes.com
