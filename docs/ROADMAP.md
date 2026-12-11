# Roadmap

## First: make it dependable on the owner's phone

- [x] Target phone recorded: OnePlus 15 running ColorOS 17 (owner supplied).
- [ ] Confirm the Android API version shown in About device and original Panels failure symptoms.
- [ ] Complete `DEVICE_TESTS.md` on that phone.
- [ ] Adjust the edge gesture if it conflicts with system navigation.
- [ ] Set up stable release signing so updates preserve saved pins.
- [x] Add an Obtainium release workflow with direct APK assets and certificate/version checks.
- [ ] Configure the permanent signing key and publish the first Obtainium release.
- [x] Add settings export/import with a restore preview, validation, and ordered-pin preservation.
- [x] Add explicit, opt-in startup after reboot and app updates.

## Then: make everyday adjustments easier

- [x] Adjustable handle height, width, color, opacity, and vertical position.
- [x] Adjustable icon size, labels, and column count (panel width follows them).
- [x] Searchable app picker with icons, and choosing apps from a screenshot.
- [x] Message Center style: slim draggable handle, floating card, accent color, live preview in settings.
- [ ] Drag-and-drop ordering (move up/down works today).
- [ ] Accessibility and large-font testing.
- [ ] Multi-window, foldable, and display-inset testing.

## Only if useful

- [x] Multiple pages and folders.
- [x] Contacts, links, app shortcuts, quick tools, widgets, app pairs and pop-up windows.
- [ ] Optional icon packs.
- [ ] Work-profile support.
- [ ] Notification badges.
- [ ] Bottom-edge handle.

No cloud service is required for the core launcher.
