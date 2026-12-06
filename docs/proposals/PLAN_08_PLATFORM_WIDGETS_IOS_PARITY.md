# Plan 08 — Platform Lifecycle, Widgets, Notifications, Write-Back & iOS Parity (P2)

Priority: **P2 (Ecosystem polish, retention & cross-platform parity)** · Estimated DB impact: **None (DataStore `AppSettings` additions only)** · Target workflows: `UF-1`, `UF-3`, `UF-7`

---

## Why This Plan Is Necessary

MyHealth works remarkably well when the user remembers to open it on Android, but **real-world personal health apps live inside the OS ecosystem**—and now serve both Android and iPhone users:
1. **No glanceable presence (zero widgets)**: Checking remaining calories, protein, water, or today's session shouldn't require unlocking the phone, opening the app, and waiting for navigation. (Widgets were originally planned as `P8.8` and deferred.)
2. **No passive reminders or background alerts (zero notifications)**: Without opt-in local notifications, users forget to log dinner, miss rest-timer completion when switching apps during a workout, forget to run manual backups for months, and don't notice when their AI coach pushed a new week's plan.
3. **Manual-only backups risk catastrophic data loss**: `android:allowBackup="false"` combined with 100% manual JSON exports means a lost or broken phone wipes months of food logs, custom workouts, and strength progression unless the user remembered to export recently.
4. **One-way health silo**: MyHealth reads from Health Connect / Apple Health but never writes back—so logged meals, water, manual weights, and set-logged strength workouts don't appear in Google Fit / Apple Health / other apps.
5. **Meaningful iPhone parity gaps**: TestFlight iOS users currently lack device calendar import (`NoDeviceCalendarReader`), Apple Health **HRV**, **running cadence**, and **workout titles**, have the **Share Extension disabled** (`-f share_extension=false`), see non-functional Android-only settings (wallpaper colors, sync interval), and run on a hardcoded 6-hour background refresh.
6. **Onboarding & Documentation drift**: Onboarding doesn't walk new users through Health permissions (producing an immediate error banner on Today), and `README.md` / `docs/STATUS.md` no longer reflect the actual KMP + iOS + Family Sharing + AI Relay app.

---

## Scope & Detailed Tasks

### Task 8.1 — Home-Screen Widgets (Android Jetpack Glance + iOS WidgetKit)
- **Reasoning**: Delivers instant daily visibility and 1-tap water logging right from the home screen—dramatically increasing daily adherence.
- **Design**:
  - **Widget 1 — Today Summary (4×2 / Medium)**:
    - Remaining kcal + mini macro bar (`P / C / F`), Water progress with interactive **`+250 ml`** button, and Today's next event or planned session (`"18:00 · Upper A · 44 min"`). Tapping opens `TodayRoute` (or `NutritionRoute` / `PlannedSessionRoute`).
  - **Widget 2 — Quick Hydration & Macros (2×2 / Small)**:
    - Compact kcal ring/bar + water total + `+250 ml` button.
- **Implementation**:
  - **Android (`app/src/main/java/com/myhealth/widget/`)**: Jetpack Glance (`androidx.glance:glance-appwidget` + `glance-material3`), reading a lightweight `TodayWidgetSnapshot` cached in `DataStore`/JSON on every meal/water/plan/target write and triggering `updateAll(context)`.
  - **iOS (`iosApp/MyHealthWidget/`)**: SwiftUI `WidgetKit` extension reading the same `TodayWidgetSnapshot` JSON from an App Group shared container (`group.io.github.robertscholz22.myhealth`), with `AppIntent` for interactive `+250 ml` water logging (iOS 17+).
- **Tests**:
  - Pure `TodayWidgetSnapshotBuilderTest` in `shared` verifying snapshot serialization and formatting across empty, normal, and over-target states.

### Task 8.2 — Opt-In Local Notifications & Reminders
- **Reasoning**: Supports real habits and active workouts while respecting privacy—100% on-device, **all reminder toggles OFF by default** (except rest-timer background alert when the user already has rest timer enabled).
- **Platform Plumbing**:
  - Android: Add `POST_NOTIFICATIONS` permission in `AndroidManifest.xml` (requested only when the user enables any notification toggle, never on first launch), dedicated channels (`rest_timer`, `reminders`, `sync_updates`).
  - iOS: `UNUserNotificationCenter` wrapper in `shared/src/iosMain/kotlin/com/myhealth/platform/IosNotifications.kt`.
- **Notification Categories (configured in `Settings → Notifications`)**:
  1. **Rest timer finished (background)**: Fires at `restOverAtMillis` if app is backgrounded during `SessionScreen` (Plan 04 Task 4.4).
  2. **Evening nutrition / weigh-in / hydration reminders**: User-chosen time; smart suppression (e.g., skip `"Log dinner?"` if dinner is already logged; skip `"Log weight?"` if weight was logged today; skip `"Drink water"` if already ≥80% of target).
  3. **Upcoming key event / planned session**: e.g., evening before a `MATCH_DAY`/`RACE_DAY` (*"Match tomorrow — pre-match carb target active"*) or 1 hour before a timed session.
  4. **Period forecast reminder** (only when cycle tracking is enabled): 2 days before predicted period start.
  5. **AI coach updates applied**: When background sync applies new AI sessions/workouts.
  6. **Backup reminder**: Monthly gentle nudge if no backup has been exported in > 30 days.
- **Tests**:
  - Pure `ReminderPlannerTest` verifying smart suppression rules (already logged → no reminder) and exact trigger timestamps.

### Task 8.3 — Automated Scheduled Local Backups
- **Reasoning**: Guarantees zero data loss on phone failure without requiring cloud accounts or breaking offline-first principles.
- **Changes**:
  - Store `lastBackupAtMillis` and optional `autoBackupUri` (Android SAF persisted tree URI via `ACTION_OPEN_DOCUMENT_TREE`; iOS app Documents/iCloud Drive folder) + `autoBackupIntervalDays` (`Off / Weekly / Monthly`) + `autoBackupKeepCount = 4` (rotating retention) in `AppSettings`.
  - Android: Periodic `BackupWorker` (battery-not-low, device-idle preferred) writes sanitized JSON backup (Task 1.1) and prunes older auto-backups beyond `autoBackupKeepCount`.
  - `BackupScreen.kt`: Show `"Last backup: 3 days ago"` status banner, `"Automatic backups"` toggle + folder picker, and warning tint if `> 30 days` since last backup.
- **Tests**:
  - `AutoBackupRetentionTest`: verifies oldest files beyond `keepCount` are pruned while never deleting non-MyHealth files.

### Task 8.4 — Optional Health Connect & Apple Health Write-Back
- **Reasoning**: Eliminates double-entry for users who want their logged nutrition, water, manual weights, or strength workouts visible in Apple Health / Health Connect / Garmin ecosystem.
- **Changes (strictly opt-in, OFF by default, per-category toggles in `IntegrationsScreen`)**:
  - Categories: **Nutrition & Macros** (`NutritionRecord` / `HKQuantityTypeIdentifierDietaryEnergyConsumed` + P/C/F/Fiber/Sugar/Sodium), **Hydration** (`HydrationRecord` / `dietaryWater`), **Manual Body Weight** (`WeightRecord` / `bodyMass` — never re-writing HC/HK-sourced weights to prevent echo loops!), **Manual / Set-Logged Strength Sessions** (`ExerciseSessionRecord` / `HKWorkout` — only when `primarySource == MANUAL` and not already linked to a watch recording).
  - Echo-prevention guard: tag written records with `clientRecordId = "myhealth:<type>:<id>"` and filter out `myhealth`'s own `dataOrigin` / `sourceRevision.bundleIdentifier` on read!
- **Tests**:
  - `HealthWriteBackTest`: verifies echo-loop suppression (records from own package/bundle ID ignored on read; non-manual weights never written back; idempotent `clientRecordId` updates).

### Task 8.5 — Full iOS Parity Pass
- **Reasoning**: Brings the iPhone build to true feature parity with Android for every family member on TestFlight.
- **Changes**:
  1. **EventKit Device Calendar Import**: Implement `IosDeviceCalendarReader` using `EventKit` (`EKEventStore`, `NSCalendarsFullAccessUsageDescription` in `iosApp/project.yml`) and wire it into `IosAppGraph.deviceCalendars` (replacing `NoDeviceCalendarReader`).
  2. **Apple Health missing signals (`HealthKitSupport.kt`, `HealthKitReader.kt`)**:
     - Add `HKQuantityTypeIdentifierHeartRateVariabilitySDNN` → map into `DailyHealthSummary.hrvRmssdMs` (note: document SDNN vs RMSSD normalization in `RecoveryEngine` baseline comparison — since `RecoveryEngine` compares against the user's own 30-day rolling baseline, SDNN works cleanly without cross-metric distortion!).
     - Add `HKQuantityTypeIdentifierRunningStrideLength` / running cadence (`stepCount` rate during run workouts or WatchOS cadence) into `ActivityStreams.cadenceSpm`.
     - Read `HKMetadataKeyWorkoutBrandName` / workout metadata title/notes where available into `HcExercise.title`/`notes`.
  3. **Re-enable iOS Share Extension (`MyHealthShare`)**: Resolve provisioning/signing in `.github/workflows/ios.yml` so TestFlight builds ship with `share_extension=true`, enabling *"Share YouTube video / `.fit` file → MyHealth"* on iPhone.
  4. **Background refresh & Settings hygiene on iOS**:
     - Update `IosBackground.kt` to read `settings.syncIntervalHours` instead of hardcoding `6 * 60 * 60.0`, and trigger `aiPlanning.syncIfConnected()` after `HKObserverQuery` workout/sleep wakes.
     - Hide Android-only `"Use wallpaper colours"` switch on iOS (`PlatformUi.supportsDynamicColor = false` on iOS) and clarify iOS background refresh wording in Settings.
- **Tests**:
  - `AppleHealthMappingTest`: HRV SDNN baseline mapping, workout title/notes extraction, running cadence mapping; iOS simulator XCUITest for EventKit calendar import and Settings visibility.

### Task 8.6 — Guided Onboarding Step 4 & Documentation Refresh
- **Reasoning**: Eliminates the confusing Day-1 error banner for fresh installs and brings repository documentation back in sync with reality.
- **Changes**:
  - **Onboarding Step 4 — Connect & Setup (`OnboardingScreen.kt`)**:
    - After saving profile, offer a clean optional final step: *"Connect Health Connect / Apple Health"* (one-tap permission grant + initial 30-day sync) and quick links to *"Set my equipment"* or *"Skip to Today"*.
  - **Settings Cleanup**:
    - Move `"Open Food Facts contact"` under *Advanced*; add an **About** section showing app version (`0.16.0 (217)`), DB schema version (`v16`), and diagnostic copy/export button (sanitized).
    - Optional **Units** toggle (`Metric` / `Imperial`) in `AppSettings` (display-layer conversion only; DB stays strictly SI/metric).
  - **Docs Refresh**:
    - Rewrite `README.md` to accurately reflect `v0.16.0+` (KMP Android + iOS, Apple Health, Family Sharing, AI MCP Relay, Calendar Import, Live Session Screen, My Weights, updated repo layout).
    - Bring `docs/STATUS.md` up to date through P31 (DB v16, releases 0.10.0–0.16.0).

---

## Verification Plan
- `bash tools/verify.sh` green on Android + `ios.yml` simulator CI green on iOS.
- Device smoke tests:
  1. Android & iOS home-screen widgets render Today's macros/water/plan and `+250 ml` increments water immediately.
  2. Background rest timer fires notification at zero; evening meal reminder suppresses itself when dinner is already logged.
  3. Health Connect / HealthKit write-back writes a logged meal & manual weight without duplicating them on the next read sync.
  4. iPhone TestFlight build imports an EventKit calendar, reads Apple Health HRV, and accepts a shared YouTube link via `MyHealthShare`.
