# To Do

Read this folder first. `CONTEXT.md` is current. The code is the source of truth.
Problems found in testing go to the top. Finished items move to `done.md`.

1. Test the bigger Mapping tab and button-placing screen in Build 3 on both tablets: profile picker, Rename, + New, Delete profile and its question, Switch profile rows, the movable delete/label box (drag it, drop a circle on the delete area, edit a label), the bigger toolbar, and the "press a key" prompt.
2. Problem found in testing: on a Galaxy Tab S10, the drawer shows up slightly smaller than on the Galaxy Tab S9+. The drawer width is a fixed 280dp (`SHELF_PANEL_WIDTH_DP`), so its real size changes with each screen's density and the Screen zoom setting. Re-check after Build 3's bigger text and buttons. Add a drawer size setting (plus and minus, like Idle opacity) only if it is still needed.
3. Test keyboard key mapping in Build 1: bind a keyboard key and a controller-plus-key combo, check both tap, check unbound keys still type, and check the profile name box still types a mapped key.
4. Mapping: add a scroll action. A mapped button (or combination) can trigger a smooth scroll up or down on the screen, instead of a tap. Useful in games and in flashcard or reading apps.
5. Idea for later, not planned yet: use a controller joystick as a mouse pointer, or for scrolling. This would add a lot of code and size, so weigh it before starting.
6. Maintainer: add screenshots for the front page.
