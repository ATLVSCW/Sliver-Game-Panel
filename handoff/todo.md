# To Do

Read this folder first. `CONTEXT.md` is current. The code is the source of truth.
Problems found in testing go to the top. Finished items move to `done.md`.

1. Problem found in testing: on a Galaxy Tab S10, the drawer shows up slightly smaller than on the Galaxy Tab S9+, which makes it harder to use. The drawer width is a fixed 280dp (`SHELF_PANEL_WIDTH_DP`), so its real size changes with each screen's density and the Screen zoom setting. Fix so the drawer is comfortable on both.
2. Test keyboard key mapping in Build 1: bind a keyboard key and a controller-plus-key combo, check both tap, check unbound keys still type, and check the profile name box still types a mapped key.
3. Mapping: add a scroll action. A mapped button (or combination) can trigger a smooth scroll up or down on the screen, instead of a tap. Useful in games and in flashcard or reading apps.
4. Idea for later, not planned yet: use a controller joystick as a mouse pointer, or for scrolling. This would add a lot of code and size, so weigh it before starting.
5. Maintainer: add screenshots for the front page.
