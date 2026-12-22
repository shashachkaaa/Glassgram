# Glasmio experimental UI

This branch is based on the working master and pins Glasmio 0.1.6 (commit 611819ef9d62a65ebe7cff01275d234a450bf958). Its minimum Android API is 31; master retains its existing device support. On API 31–32 effects use the library's non-AGSL fallback.

The existing Java View and Compose bridge is kept so Telegram's tabs, custom colors, callbacks, media sliders, selection, menu actions, plugin hooks and window lifecycle do not need to be rewritten in one step.

- The shared View renderer uses Glasmio's public effect scope, refraction, blur and highlight APIs.
- Compose backdrop consumers use Glasmio's renderer namespace. Main navigation capsules and buttons use nativeControlGlass; thumb controls use nativeControlLens on API 33+.
- Existing menu/dialog, chat-header, composer and profile adapters use the shared View renderer. Their capture, layout, and Java interaction code is retained.
- Existing screen layouts, navigation transition coordinator, message cells, menus' motion and sheet motion are not a full replacement by Glasmio's component library. These require additional work and device validation.
- Kyant Shapes remains a geometry dependency used by Glasmio and the existing layouts. The old Kyant Backdrop dependency is removed.

Validation: compile the full and RuStore editions; check cold start, switch and slider callbacks, tab drag and reselect, keyboard, dialogs/menus/sheets, fallback on API 31/32, plugin compatibility, frame timing and memory. No master merge or release publication from this branch.

Upstream: https://github.com/NEORUAA/Glasmio/tree/v0.1.6 (Apache-2.0).

## Navigation artwork

The UI module is built from the pinned upstream source by `:TMessagesProj_Modules:glasmio-ui:prepareGlasmioUi` (Python 3 and GitHub access are required on the first build). `scripts/prepare_glasmio_ui.py` adds a host artwork slot inside Glasmio's own navigation tab content. The same Telegram icon, avatar and badge are drawn in both the visible and hidden lens-source planes, rather than as an overlay after the lens. Glass, core and icon modules retain their published 0.1.6 artifacts. Upstream license and third-party notices are retained in generated resources. No changes to the native lens shader or spring are made.
