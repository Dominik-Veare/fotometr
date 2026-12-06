# Fotometr – Android Development Guide

## Scope & Core Goal
Native Android app (Kotlin, Jetpack Compose, ARCore) for measuring rooms (wall lengths, ceiling height, windows, doors, permanent elements), assembling multiple rooms into an apartment floor plan, dimensioning accurately, and exporting **PDF** and **DXF**.

Stay strictly on the core task:
- No speculative features, no accounts/cloud, no decorative bloat, no unused abstractions.
- Every screen and control must directly serve measuring, editing, assembling, or exporting floor plans.

## Tech Stack & Standards
- **Language:** Kotlin, `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`.
- **UI:** Jetpack Compose + Material 3, Czech UI copy in Compose screens (`res/values/strings.xml` for launcher/manifest strings), English code identifiers.
- **AR:** Google ARCore (`com.google.ar:core`) with Depth API when supported, graceful fallback to standard ARCore hit-testing, plus a full **2D manual mode** for non-ARCore devices and millimeter-precision edits.
- **Persistence:** Offline `SQLiteOpenHelper` (`FotometrDatabase`) storing `kotlinx.serialization.json` payloads, accessed via `ApartmentRepository` on a dedicated single-threaded `Dispatchers.IO` coroutine dispatcher. Internal geometry stored in **millimeters (`Int` / `Double`)**.
- **Billing:** Google Play Billing Library 8.x (`com.android.billingclient:billing-ktx`) for one-time Pro unlock (`fotometr_pro_unlock`) with local RSA signature verification; `bundleRelease` / `assembleRelease` require signing keystore and `PLAY_BILLING_PUBLIC_KEY`.
- **Exports:** Native Android `PdfDocument` (multi-page A4/A3: page 1 apartment overview + table/legend, subsequent pages per-room detailed dimensions) and pure-Kotlin 7-bit ASCII R12 **DXF** (`WALLS`, `DOORS`, `WINDOWS`, `ELEMENTS`, `DIMENSIONS`, `TEXT` layers), written asynchronously via `CreateDocument`.

## Mobile Ergonomics (Mandatory)
This app is used one-handed while walking around a room holding a phone. Treat touch ergonomics as a first-class requirement:
- **Minimum touch target:** Every interactive button, icon, chip, and canvas handle must be at least **48×48 dp** (primary AR capture shutter button **64–72 dp**).
- **Thumb zone:** Place primary actions (capture point, undo, confirm, add room, export, mode switches) at the **bottom** of the screen within easy thumb reach, never buried in top-left corners.
- **Edge-to-edge & insets:** Always respect `WindowInsets.safeDrawing` / `navigationBarsPadding()` / `statusBarsPadding()` so controls never collide with system gestures or camera cutouts.
- **2D Canvas hit areas:** On the 2D room/apartment canvas, use generous touch hit-slop (at least **24–32 dp** screen radius around vertices, walls, and elements) so fingers can grab and snap accurately without frustration.
- **AR legibility:** Use high-contrast pill badges (dark translucent scrim + crisp white text) for live wall measurements and instructions over the camera feed.
- **Fast numeric input:** When editing dimensions manually, open a numeric keypad (`KeyboardType.Number`), select/clear easily, and show current units clearly (`m` / `cm` / `mm`).
- **Keep screens focused:** Avoid crowded toolbars. Use contextual bottom sheets for editing a selected wall, element, or export options.

## Architecture
- `domain/model`: Immutable data models (`Apartment`, `Room`, `Wall`, `Point2D`, `WallElement`, `InteriorElement`, `ElementType`) in millimeters.
- `domain/geometry`: Pure Kotlin math (polygon area, wall lengths, auto-orthogonalize ±5°, orthogonal wall-length edit propagation, room-to-room snapping, bounding boxes) — 100% unit-testable on JVM.
- `domain/export`: Pure Kotlin `DxfExporter` (JVM unit-testable) + Android `PdfFloorPlanExporter`.
- `data/local` & `data`: `FotometrDatabase` (`SQLiteOpenHelper` + JSON), `ApartmentRepository` (async IO + `StateFlow`), `data/billing` (`BillingManager`, `EntitlementStore`).
- `ui/projects`: Apartment list & creation.
- `ui/apartment`: Interactive 2D apartment canvas (pan/zoom/rotate/snap rooms, toggle dimensions, shared-door linking, export sheet).
- `ui/ar`: ARCore floor/ceiling/opening scanner with OpenGL ES renderer + step-by-step thumb controls.
- `ui/room`: 2D room editor (templates for manual creation, tap wall to edit mm length, add/edit doors/windows/radiators/niches/pillars, drag/add/delete corners).

## Build & Verify
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```
Output APK: `app\build\outputs\apk\debug\app-debug.apk`
