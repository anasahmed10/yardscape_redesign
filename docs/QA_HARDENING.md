# Marketplace QA hardening checkpoint

Evidence dates: August 18, August 25, and August 26, 2026. This document records the checks exercised in issues #73, #78, and #82. It is a checkpoint, not a WCAG or platform-conformance claim.

## Runtime evidence

| Surface | Evidence | Result | Limitation |
| --- | --- | --- | --- |
| JS Browse, 390 × 844 | [`qa-73-mobile-browse.png`](./audit-assets/qa-73-mobile-browse.png) | Map and approximate public markers rendered; no exact address appeared. | The JS interop map keeps the results sheet after the map instead of overlaying it. |
| JS RSVP, 390 × 844 | [`qa-73-mobile-rsvp.png`](./audit-assets/qa-73-mobile-rsvp.png) | RSVP copy and protected-location boundary remained readable and reachable. | No screen reader was exercised. |
| JS Browse, 1440 × 900 | [`qa-73-desktop-browse.png`](./audit-assets/qa-73-desktop-browse.png) | Map/list split rendered with approximate areas and existing bundled UI. | Interactive tile loading remains a local/manual smoke check. |
| JS RSVP, 1440 × 900 | [`qa-73-desktop-rsvp.png`](./audit-assets/qa-73-desktop-rsvp.png) | Wide layout preserved hierarchy and the protected-location explanation. | No VoiceOver or TalkBack evidence. |
| Wasm fallback, 390 × 844 | [`qa-73-mobile-wasm-fallback.png`](./audit-assets/qa-73-mobile-wasm-fallback.png), [`scrolled`](./audit-assets/qa-73-mobile-wasm-fallback-scrolled.png) | The fallback, complete list alternative, privacy copy, and OpenFreeMap/OpenMapTiles/OpenStreetMap attribution remained present. A runtime-found overlap was fixed by reserving the sheet height above map attribution. | Static fallback only; it does not prove interactive map behavior. |
| Approved-reference comparison | [`qa-73-mobile-browse-comparison.png`](./audit-assets/qa-73-mobile-browse-comparison.png) | Warm linen/evergreen/clay hierarchy, map-first discovery, and bottom destinations remain aligned with the approved direction. | The reference uses a custom map-sheet composition that JS Compose interop cannot faithfully overlay. Accessibility-sized controls also wrap where the reference's smaller controls do not. |

Keyboard Tab focus was visibly exercised on Browse/map-list, event detail/RSVP, My Finds, Host, Messages, and Account. Compose Web exposed semantic names for these routes, but its canvas-backed controls did not expose the active semantic descendant through `document.activeElement`; therefore this run does not claim complete keyboard order or focus restoration.

The in-app Browser did not honor native `Command`+`+` zoom shortcuts. Its supported page-scale control was exercised at exactly `2.0` on Browse, RSVP, My Finds, Host, Messages, and Account, producing a 195 × 422 visual viewport from the 390 × 844 test viewport. [`qa-73-mobile-browse-zoom-200.png`](./audit-assets/qa-73-mobile-browse-zoom-200.png) records that magnified state. This proves the exercised magnification path only, not native browser-zoom reflow conformance.

## Browser map controls follow-up (#79)

On December 11, 2026, Chrome with Playwright exercised the JS development app at 390 × 844 and 1440 × 900. The map interop element had obscured the Compose controls drawn over it; the JS layout now puts the controls outside that element. On mobile, panning exposed **Search this area**, selecting it cleared the pending action, and **List** switched to the event list. Selecting a marker changed its selection color. The map showed neighborhood-only marker labels and the map-provider attribution. See the [mobile map after pan](./audit-assets/79-js-mobile-map.jpg) and [desktop map](./audit-assets/79-js-desktop-map.jpg).

Blocking requests to the tile host displayed the [fallback and retry control](./audit-assets/79-js-mobile-fallback.jpg); allowing requests and selecting **Retry map** restored the map and two markers. The production Wasm build was rechecked at 390 × 844: its [fallback](./audit-assets/79-wasm-mobile-fallback.jpg) and List switch rendered, and selecting List displayed the event cards. No page errors were observed; the local server returned 404 for the unprovided favicon. The fallback message now uses an opaque theme surface so neither the controls nor illustrative markers cover its text.

The initial native Chrome 200% zoom checks on JS and Wasm at 390 × 844 exposed compressed Browse controls and insufficient navigation width. Later runs set Chrome's Page zoom to 200% in isolated browser profiles, producing an effective viewport of 195 × 422 CSS pixels. The JS [Browse header and navigation](./audit-assets/79-zoom-mobile-browse.jpg) and [list actions](./audit-assets/79-zoom-mobile-list.jpg) now reflow without that compression. JS pointer checks opened all five destinations; both JS and Wasm pointer checks navigated from List to event detail and the RSVP screen. On JS, confirming the seeded RSVP returned to event detail. A 1440 × 900 JS viewport at native 200% produced a 720 × 450 CSS viewport; see the [desktop Browse capture](./audit-assets/79-zoom-desktop-browse.jpg). No page errors were observed in the JS navigation and desktop checks.

These are targeted checks, not a complete #79 closeout: keyboard-only traversal and focus restoration, cluster interaction, deeper workflows on each destination, broader Wasm reflow checks, and final visual sign-off remain open. Earlier #73 screenshots and page-scale observations above do not substitute for native zoom validation.

The production bundles reported by webpack were 5.17 MiB for the JS entrypoint plus 8.25 MiB for Skiko, and 525 KiB for the Wasm JS entrypoint plus 4.42 MiB for the application Wasm and 8.25 MiB for Skiko. Webpack warned that these assets exceed its recommended size threshold.

The [matched 390 × 844 comparison](./audit-assets/79-js-mobile-comparison.jpg) places the approved reference on the left and the current JS app on the right. The warm background, green selection and map-first hierarchy remain; the larger accessible controls and separate map controls/results use more vertical space, and the live map's provider attribution is more prominent. The reference uses an overlaid results sheet, which JS interop cannot render over the map. A final visual sign-off remains part of #79.

## Native accessibility and reduced-motion evidence

Issue #78 used a Pixel 9 Pro AVD at an exact 390 x 844 dp override (1170 x 2532 px at 480 dpi), Android 17/API 37.1 preview, and TalkBack package version code 60201234. TalkBack touch exploration was enabled while animations were disabled (`window_animation_scale`, `transition_animation_scale`, and `animator_duration_scale` all set to `0`). The emulator was restored to its physical size, disabled accessibility state, and default animation behavior after the run.

| Surface | Runtime result | Evidence |
| --- | --- | --- |
| Browse map/list | The TalkBack accessibility tree exposed named Host, search, filter, date, map/list, location, map attribution, approximate pin, result, and bottom-navigation targets. MapLibre remained rendered with reduced motion, and its public nodes contained neighborhood labels only. | [`Runtime semantics`](./audit-assets/78-runtime-semantics.txt) |
| Detail, RSVP, reveal | Before confirmation, the accessibility tree contained the RSVP privacy explanation and no protected address, directions action, or private instruction. After accepted RSVP, the protected address, side-gate instruction, and named Directions action appeared together. | [`Runtime semantics`](./audit-assets/78-runtime-semantics.txt), [`detail`](./audit-assets/78-android-talkback-detail.jpg), [`accepted detail`](./audit-assets/78-android-talkback-reveal.jpg) |
| My Finds | Saved/RSVP segments exposed selected state and distinct names; the empty state remained readable. | [`78-android-talkback-myfinds.jpg`](./audit-assets/78-android-talkback-myfinds.jpg) |
| Host | Create, edit, and attendee-management actions exposed contextual names; public host copy continued to describe approximate areas only. | [`78-android-talkback-host.jpg`](./audit-assets/78-android-talkback-host.jpg) |
| Messages | Empty state and Browse recovery action were named; copy explained that conversations require active RSVP access. | [`78-android-talkback-messages.jpg`](./audit-assets/78-android-talkback-messages.jpg) |
| Safety and Account | Report/block routes and bottom destinations were named and keyboard reachable. Account trust copy remained grouped separately from identity verification. | [`Block Host route`](./audit-assets/78-android-talkback-block-host.jpg), [`account`](./audit-assets/78-android-talkback-account.jpg) |

Keyboard traversal with TalkBack moved focus through Compose controls and activated controls with Enter. Exercised interactive controls measured at least 144 px on this 480 dpi target, equal to the shared 48 dp minimum. The address/privacy transition was checked directly in the runtime accessibility hierarchy and is recorded in the compact text artifact; screenshots are contextual visual evidence only.

The API 37.1 limitation from #78 is resolved by the stable-image run below.

### Stable Android TalkBack run

Issue #82 used the `YardScape_API_36` AVD on Android 16/API 36 with TalkBack `16.0.0.738667889`. The emulator used the exact 390 × 844 dp override (1170 × 2532 px at 480 dpi), touch exploration, and disabled system animations. All seven connected instrumentation tests passed with TalkBack enabled.

Manual touch-exploration and double-tap traversal covered Browse map/list, public detail, RSVP, protected reveal, My Finds, Host, Messages, Account, and the RSVP-cancellation dialog. TalkBack announced the visible labels and state descriptions in logical order, including the map sheet state, the explicit **Select on map** action, RSVP privacy copy, the accepted-location state, Directions, and the dialog title/body/actions. The connected suite separately verifies that offline status uses a polite live region. Dismissing **Keep RSVP** returned to the My Finds screen context without a trapped or hidden focus target; the initiating **Cancel RSVP** action remained reachable in the same logical group. [`Focused Browse`](./audit-assets/82-stable-talkback-browse.jpg) and [`dialog return`](./audit-assets/82-stable-talkback-dialog-focus.jpg) are compressed visual context.

The stable run found and fixed two regressions. Map result cards now expose an unambiguous **Select on map** accessibility action. More importantly, revoking an accepted RSVP now invalidates the visible detail state immediately, so the protected address, private instruction, and Directions action disappear without navigating away. Connected coverage proves the rendered revoke transition; common privacy regression coverage continues to prove revoke, cancellation, expiry, and block transitions. The Android test host was also separated from the production activity so repeated TalkBack runs do not retain a live MapLibre surface between tests.

### Privacy-closing transition follow-up (#86)

On `YardScape_API_36`, Android 16/API 36, TalkBack 16.0.0.738667889, touch exploration, and 390 × 844 dp, four focused connected tests started with accepted access and exercised revocation, RSVP cancellation, expiry, and blocking. Each asserted the rendered Compose semantics and Android accessibility tree contained the replacement status and no fake street address, private instruction, or Directions action. The tests also checked the status panel has a polite live region. Cancellation initially left the rendered address visible because the detail-state observation was not invalidated; cancellation now invalidates it like revocation and expiry. The four targeted tests passed after the fix.

For visual inspection, a temporary test-only harness simulated each transition while the actual detail screen was open: [revocation](./audit-assets/86-revoke.jpg), [cancellation](./audit-assets/86-cancel.jpg), [expiry](./audit-assets/86-expire.jpg), and [block](./audit-assets/86-block.jpg). This is simulated state change evidence, not a completed manual cross-user or timed-expiry flow. The TalkBack speech display showed the cancellation replacement status, but spoken announcements for the other three transitions were not captured reliably. After a rapid reset and block, it briefly displayed the earlier “Exact location” phrase; the source and timing of that queued speech need an isolated retest. Focus usability across all transitions and those spoken checks remain open under #86. An initial run of the broader accessibility class also had unrelated host-navigation idling and account navigation failures; the four focused tests passed separately.

The iPhone 17 Pro Simulator ran iOS 26.5 under Xcode 26.6. The unsigned app built, installed, and launched. Its runtime accessibility hierarchy exposed distinct labels and selected values for Browse/map-list, detail, Host, and all five destinations; the pre-RSVP detail hierarchy contained no protected address. Reduce Motion was enabled through the simulator accessibility preference, the app was relaunched, and Browse plus MapLibre remained available without a crash or blocked interaction. [`Runtime semantics`](./audit-assets/78-runtime-semantics.txt) records the preference and hierarchy results; [`78-ios-reduced-motion.jpg`](./audit-assets/78-ios-reduced-motion.jpg) records the rendered state.

Spoken VoiceOver output is not claimed: Apple's accessibility testing guidance says VoiceOver is unavailable on iOS Simulator and requires physical hardware. Physical-device reading order, announcements, focus restoration, reduced-motion gestures, and privacy-closing transitions remain tracked in #83.

## Contrast evidence

`YardScapeThemeTest.semanticForegroundBackgroundPairsMeetWcagContrastMinimums` computes WCAG relative luminance deterministically from the actual `ColorScheme` tokens. Normal-text pairs require at least `4.5:1`; the outline/UI pair requires at least `3.0:1`.

| Foreground / background | Ratio | Threshold |
| --- | ---: | ---: |
| onPrimary / primary | 5.99:1 | 4.5:1 |
| onPrimaryContainer / primaryContainer | 13.32:1 | 4.5:1 |
| onSecondary / secondary | 4.59:1 | 4.5:1 |
| onSecondaryContainer / secondaryContainer | 11.13:1 | 4.5:1 |
| onTertiary / tertiary | 5.67:1 | 4.5:1 |
| onTertiaryContainer / tertiaryContainer | 12.81:1 | 4.5:1 |
| onError / error | 6.54:1 | 4.5:1 |
| onErrorContainer / errorContainer | 12.77:1 | 4.5:1 |
| onBackground / background | 14.54:1 | 4.5:1 |
| onSurface / surface | 15.95:1 | 4.5:1 |
| onSurfaceVariant / surfaceVariant | 5.04:1 | 4.5:1 |
| onSurface / surfaceContainer | 15.95:1 | 4.5:1 |
| onSurface / surfaceContainerHighest | 12.96:1 | 4.5:1 |
| onSurfaceVariant / surfaceContainerHighest | 5.04:1 | 4.5:1 |
| onSurfaceVariant / secondaryContainer | 4.66:1 | 4.5:1 |
| inverseOnSurface / inverseSurface | 11.65:1 | 4.5:1 |
| primary / surface | 5.99:1 | 4.5:1 |
| outline / surface | 3.01:1 | 3.0:1 |

The original clay/white pair measured `4.02:1`, and the original sage outline/white pair measured `1.51:1`. The smallest style-preserving corrections used in this checkpoint are clay `#B85A42` and sage `#899987`.

## Deterministic baselines

- The map viewport debounce remains the deterministic `350 ms` product value; no wall-clock unit assertion was added.
- The 1,000-public-marker clustering fixture completed in `0.028 s` in the fresh Android host-test XML. This is an observation, not a test threshold.
- JS production: `webApp.js` 5,423,751 bytes; Skiko Wasm 8,652,729 bytes.
- Wasm production: `webApp.js` 537,259 bytes; app Wasm 4,624,037 bytes; Skiko Wasm 8,652,729 bytes.
- All six bundled marketplace JPEGs are 1200 × 800: book 295,963 bytes; clothing 312,649; flea 238,100; furniture 287,876; garage 189,945; swap 219,716.

Portable `:app:shared:jsBrowserTest` and `:app:shared:wasmJsBrowserTest` ran headlessly and reliably on this host, so the platform workflow now runs them before the combined JS/Wasm distribution build. Paid macOS or emulator runners were not added.

## Remaining launch gates

- Run the full validation matrix, unsigned Xcode simulator build, `check`, `git diff --check`, and repository secret scan.
- Exercise VoiceOver on physical iOS hardware (#83).
- Restore TalkBack focus to the invoking action after marketplace dialogs (#85).
- Record rendered TalkBack evidence for revoke, cancellation, expiry, and block transitions (#86).
- Exercise native browser zoom/reflow and finish focus-restoration/live-region checks on supported targets.
- Update `PLATFORM_VALIDATION.md`, `MAP_DISCOVERY.md`, `MOCK_FLOW_USABILITY_REVIEW.md`, and `ROADMAP.md` with final, fully validated evidence.
