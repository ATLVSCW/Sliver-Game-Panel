# To Do

Read this folder first. `CONTEXT.md` is current. The code is the source of truth.
Problems found in testing go to the top. Finished items move to `done.md`.

1. Problem found in testing: in the button-placing screen, the drag handles, the size "−"/"+" buttons, and the "r 20" size text were too small. Drag handles are now a drawn four-way move arrow on a 44dp soft square (48 x 56dp touch area); size buttons are 48dp with 26sp symbols, right next to the number; the size text reads "Size 20" at 18sp bold. Check it in the next build.
2. Problem found in testing (Build 4): the New profile and Rename profile pop-ups still had small Cancel and Create/Rename text links. They are now full-size buttons side by side: Create/Rename first in purple (greyed out until the name is valid), then Cancel in grey. Check it in the next build.
3. Problem found in testing: the cards and the Stats/Mapping switch left a wide gap at the side. The Stats tab, Mapping tab, and tab switch now use 6dp side padding (was 13dp), and the Stats tab labels and small text are slightly larger (labels 10.5sp, small text 10sp; tab switch labels 10.5sp). The "−" and "+" in the four round stepper buttons are now 18sp bold; the buttons stay 28dp. Check it in Build 4.
4. Problem found in testing: the grey text on the Stats tab and the rail was hard to read. Changed to the dark ink color: card labels (like GPU TEMP), card titles (like Temp alert), the DISPLAY heading, and the rail labels are bold; the small text under them is regular. Check it in Build 4.
5. Problem found in testing (Build 3): in the delete question, "Cancel" broke across two lines ("Cance" / "l") because the pop-up is narrow. Fixed by keeping button text on one line and trimming the button side padding; check it in the next build.
6. Test the bigger Mapping tab and button-placing screen in Build 3 on both tablets: profile picker, Rename, + New, Delete profile and its question, Switch profile rows, the movable delete/label box (drag it, drop a circle on the delete area, edit a label), the bigger toolbar, and the "press a key" prompt.
7. Problem found in testing: on a Galaxy Tab S10, the drawer shows up slightly smaller than on the Galaxy Tab S9+. The drawer width is a fixed 280dp (`SHELF_PANEL_WIDTH_DP`), so its real size changes with each screen's density and the Screen zoom setting. Re-check after Build 3's bigger text and buttons. Add a drawer size setting (plus and minus, like Idle opacity) only if it is still needed.
8. Test keyboard key mapping in Build 1: bind a keyboard key and a controller-plus-key combo, check both tap, check unbound keys still type, and check the profile name box still types a mapped key.
9. Mapping: add a scroll action. A mapped button (or combination) can trigger a smooth scroll up or down on the screen, instead of a tap. Useful in games and in flashcard or reading apps.
10. Idea for later, not planned yet: use a controller joystick as a mouse pointer, or for scrolling. This would add a lot of code and size, so weigh it before starting.
11. Maintainer: add screenshots for the front page.
