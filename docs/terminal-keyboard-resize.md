# Terminal keyboard resize

## Symptom

Showing or hiding the soft keyboard made the terminal visibly jitter, mainly left and right.

## Root causes

1. **Two horizontal layout passes.** `SshTerminalActivity` reset the terminal view to
   `MATCH_PARENT` whenever `terminalBody` changed size. `Host.onGrid()` then set it back to
   `cols * cellWidth` and centered it. A keyboard height change therefore expanded the terminal to
   the full body width and immediately shrank it to the centered grid width.
2. **IME side insets changed horizontal padding.** The root inset listener combined
   `systemBars | displayCutout | ime` for all four sides. On IMEs or orientations that report side
   insets, showing the keyboard changed the body width; `cols = width / cellWidth` then reflowed
   the grid horizontally.

## Fix

- The terminal width always fills `terminalBody`; `onGrid()` never changes `layoutParams`, so the
  keyboard cannot move the terminal sideways.
- The terminal fills the body top-left. It does not use an exact grid height or bottom anchor:
  bottom alignment re-measured the height on every keyboard change and caused vertical jitter.
- The root listener takes left/right/top padding from `systemBars | displayCutout` only. The
  bottom padding is `max(system bottom, IME bottom)`.
- The IME animation experiment was removed. Keyboard insets still resize the terminal, but through
  the normal inset listener.

## Remaining risk

`adjustResize` and the manual IME bottom padding can both resize the window on some OEM/IME
combinations, producing a vertical double resize. If that is observed, keep exactly one source:
either `adjustNothing` with IME inset padding, or `adjustResize` without IME padding.

## Files

- `android/app/src/main/java/com/cleanssh/app/ssh/SshTerminalActivity.kt`
- `android/app/src/main/java/com/cleanssh/app/ssh/VtView.kt` (`onSizeChanged` / `regrid`)
