# Plan 01 — Trust, Bug Fixes & Surfacing Built Capabilities (P0)

Priority: **P0 (Immediate)** · Estimated DB impact: **None (stays on schema v16)** · Target workflows: `UF-1`, `UF-2`, `UF-4`, `UF-5`, `UF-7`

---

## Why This Plan Is Necessary

Before adding large new features, the app has a cluster of **high-leverage defects, trust issues, and "last-mile" omissions** where the domain/database layer already did 90% of the work, yet the user never gets the benefit—or hits a subtle bug:

1. **Security & Trust Breach in Backups**: Both `BackupScreen.kt:51` and `BackupService.kt:27` promise that backups are plain text safe to email and contain *"no credentials"*, yet `BackupService.kt:120–121` exports Firebase `apiKey`, `joinCode`, `refreshToken`, and the AI relay's `spaceToken` bearer secret verbatim. Fixing this protects the owner's cloud/AI infrastructure immediately.
2. **Broken Core Loops**:
   - Scanning a barcode you already saved re-hits Open Food Facts and creates duplicate ingredients because `getByBarcode` is never called, and scanning from `AddFoodScreen` drops you onto `RECENTS` where your newly scanned item is invisible.
   - Editing fractional food quantities (`0.5` pieces, `1.5` servings) truncates them to integers (`decimals = 0`).
   - Editing HR zones/LTHR/max HR doesn't trigger a training load recompute; deleting a weight doesn't trigger a nutrition target recompute.
3. **High ROI on Existing Data**: Fiber, sugar cap, saturated fat cap, salt, `EventOverride` (`MOVE`/`EDIT`), `ActivityRepository.setSportType`, `RunningBestRepository.delete`, `BodyMeasurement` composition fields, and `RoomPlanRepository.linkActivity` **already exist in the database and repositories**. Exposing them delivers major user value with minimal risk and zero schema migrations.

---

## Scope & Detailed Tasks

### Task 1.1 — Backup Credential Sanitization, Settings Export & Onboarding Restore
- **Reasoning**: Eliminates plaintext secret leakage while making device migration actually lossless (restoring both DB data and `AppSettings`, without forcing dummy onboarding first).
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/data/backup/BackupService.kt` & `BackupModel.kt`:
    - Strip secret fields (`apiKey`, `joinCode`, `refreshToken`, `spaceToken`, `registrationKey`) from standard JSON backups by default. Keep non-secret provenance (`ai_link`, `ai_change`, `share_link`) so badges/attribution survive restore; show a clear one-line note on `BackupScreen` that Family Sharing and AI Relay must be reconnected after restore (or offer an explicit opt-in toggle *"Include connection tokens (sensitive)"* default `false`).
    - Add an optional `settings: AppSettingsBackup?` block to `BackupFile` (backwards-compatible nullable JSON field, no Room schema bump) exporting non-secret `AppSettings` (theme, dynamic color, sync interval, horizon, treadmill-in-PRs, cycle tracking, period session kinds, rest timer/vibrate prefs, calendar import config).
  - `shared/src/commonMain/kotlin/com/myhealth/ui/onboarding/OnboardingScreen.kt` & `MyHealthNavHost.kt`:
    - Add a secondary button `"Restore from backup"` on Onboarding Step 1 (launching `BackupRoute` directly or an inline restore dialog that imports a backup and navigates straight to `TodayRoute` if a profile is restored).
- **Tests**:
  - `BackupSerializerTest`: verify default export JSON contains zero occurrences of `spaceToken`, `refreshToken`, `apiKey`, `joinCode`; verify `AppSettings` round-trip on `REPLACE` and backwards compatibility with v16 backups lacking `settings`.

### Task 1.2 — Local-First Barcode Lookup & Direct-to-Diary Scan Flow
- **Reasoning**: Barcode scanning is the #1 fastest way to log packaged food. Today it creates duplicates for repeat products and forces users to search for the item they *just* scanned.
- **Changes**:
  - `app/src/main/java/com/myhealth/ui/camera/ScanViewModel.kt` & `shared/src/iosMain/kotlin/com/myhealth/ui/camera/IosScanViewModel.kt`:
    - Inject `IngredientRepository`. On barcode decode, call `ingredientRepo.getByBarcode(barcode)` **first**.
    - If found (and not archived): emit `ScanNav.ExistingIngredient(ingredient.id)` without hitting Open Food Facts.
    - If opened from `AddFoodRoute(epochDay, slot)`, pass `returnToAddFood = true` through `ScanRoute` → `IngredientEditRoute` / `OcrReviewRoute`:
      - Existing barcode → immediately pop back to `AddFoodScreen` with `selectedIngredientId = id` (opening `QuantityEditor` automatically).
      - Newly saved scanned/OCR ingredient → set `savedStateHandle[CREATED_INGREDIENT_ID]` → `AddFoodScreen` immediately opens `QuantityEditor` for that new ingredient instead of showing empty `RECENTS`.
    - Fix shared ML Kit error message when in `BARCODE` mode (`VERIFICATION.md:122`) so it says *"Barcode scanner model is still downloading"* instead of *"Text recognition model..."*.
- **Tests**:
  - Unit tests in `ScanViewModelTest`: existing barcode returns local ingredient without invoking `OffLookup`; unknown barcode falls back to `OffLookup`; archived local barcode prompts restore or lookup.

### Task 1.3 — Nutrition Precision & Editor Bug Fixes + Secondary Nutrients Display
- **Reasoning**: Prevents silent data corruption on decimal food quantities, unlocks piece-based logging for per-100g packaged foods (e.g., bread slices, protein bars), and exposes the fiber/sugar/sat-fat/salt targets the engine already computes.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/ui/nutrition/NutritionScreen.kt`, `QuantityEditor.kt`, `shared/src/commonMain/kotlin/com/myhealth/ui/meals/MealTemplateEditScreen.kt`:
    - Replace hardcoded `decimals = 0` on quantity `NumberField`s with dynamic precision (up to 2 decimals, stripping trailing zeros—matching `ServingsEatenField`).
  - `shared/src/commonMain/kotlin/com/myhealth/ui/ingredients/IngredientEditCards.kt`:
    - Show the optional `pieceGrams` field for `PER_100G` and `PER_100ML` ingredients as well (with helper text *"Optional — lets you log by piece, e.g. 1 slice = 45 g"*).
  - `shared/src/commonMain/kotlin/com/myhealth/ui/nutrition/DiaryHeader.kt` & `DayDetailSections.kt`:
    - Add a collapsible/compact **"More nutrients"** strip under P/C/F showing daily intake vs target/cap for **Fiber** (`g / target g`, minimum goal), **Sugar** (`g / cap g`, ceiling), **Saturated fat** (`g / cap g`, ceiling), and **Salt** (`g / cap g`, ceiling).
    - Color over-target energy / cap-exceeded nutrients with `MaterialTheme.colorScheme.error` (or warning tint) instead of `primary`.
- **Tests**:
  - Pure UI-state unit tests for decimal formatting round-trip (`0.5`, `1.25`, `100`), secondary nutrient progress rows, and cap-exceeded visual flags.

### Task 1.4 — Recompute Wiring, Sync Date & Running PR Management Fixes
- **Reasoning**: Fixes stale derived metrics after settings/body edits, prevents misreading multi-day-old sync timestamps as today, and unblocks marathon manual PRs and fixing mistyped manual PRs.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/ui/settings/SettingsViewModel.kt`:
    - When `restingHrManual`, `maxHrManual`, `lactateThresholdHrManual`, `hrZoneBoundsJson`, or `ftpWattsManual` changes, call `syncScheduler.requestLoadRecompute(today - 365)` (or earliest affected window) in addition to target recompute where relevant.
  - `shared/src/commonMain/kotlin/com/myhealth/ui/body/BodyViewModel.kt`:
    - Call `syncScheduler.requestTargetRecompute()` after `delete(id)` (matching `logWeight`).
  - `shared/src/commonMain/kotlin/com/myhealth/ui/today/TodayUiState.kt`:
    - Update `lastSyncedLabel` to show `"Last synced today 14:05"`, `"Last synced yesterday 14:05"`, or `"Last synced 3 Dec, 14:05"`.
  - `shared/src/commonMain/kotlin/com/myhealth/ui/running/RunningPrsScreen.kt` & `RunningPrsViewModel.kt`:
    - Add an **Hours** input field to `AddManualPrDialog` (`h : m : s`, hours defaulting to `0` or hidden only for `< 10 km`? Better: always show `h / m / s` cleanly).
    - Expose delete action (with `ConfirmDelete` dialog) on manual PR rows (`activityId == null`), calling existing `runningBestRepo.delete(id)`.
- **Tests**:
  - `TodayUiStateTest` (same-day / yesterday / older sync labels), `RunningPrsUiStateTest` (hours parsing + delete manual PR), `SettingsViewModelTest` (HR edit triggers load recompute), `BodyViewModelTest` (delete triggers target recompute).

### Task 1.5 — Unlock Existing DB Capabilities (Event Overrides, Sport Type Edit, Manual Session Linking, Body Fields & Day Detail Actions)
- **Reasoning**: Five high-value user actions already have complete data-layer support but no UI wiring—including resolving the v0.16.0 gap where manually completed strength sessions fail to link to late-syncing watch recordings.
- **Changes**:
  - **Single-occurrence recurring event Move/Edit** (`EventEditScreen.kt`, `EventEditViewModel.kt`, `DayDetailSections.kt`):
    - When editing an occurrence of a recurring event (`recurrenceRule != null`), prompt `"Edit this occurrence"` (writes `EventOverride` with action `"EDIT"` or `"MOVE"` if date changed) vs `"Edit whole series"`.
  - **Edit `sportType` on Activity Detail** (`ActivityDetailScreen.kt`, `ActivityDetailViewModel.kt`):
    - Add a `DropdownField` (or tap-to-change chip) for `SportType` calling existing `activityRepo.setSportType(id, newType)` + `syncScheduler.requestLoadRecompute(activity.day)` and `requestTargetRecompute()`.
  - **Manual `PlannedSession` ↔ `Activity` linking** (`SessionScreen.kt`, `DayDetailSections.kt`, `ActivityDetailScreen.kt`):
    - Add `"Link recording…"` / `"Unlink recording"` in `SessionScreen` overflow menu and `DayDetailSections` Planned menu (reusing a lightweight picker of same-day ±1d activities). Calls `planRepo.linkActivity(sessionId, activityId)` + triggers `requestLoadRecompute(session.day)` so strength set load (`STRENGTH_SETS`) attaches to the linked watch recording even if the session was marked done before sync.
  - **Body measurement backdating, edit & extra composition fields** (`BodyScreen.kt`, `BodyViewModel.kt`):
    - Add `DatePickerField` (defaulting to today), optional expandable composition fields (`muscleMassKg`, `bodyWaterPercent`, `boneMassKg`, `note`), and tap-to-edit on existing manual rows in `LogWeightDialog`.
  - **DayDetail quick-add & clickability** (`DayDetailScreen.kt`, `DayDetailSections.kt`, `AgendaList.kt`):
    - Add section-level `+` action buttons on `EventsSection`, `PlannedSection`, and `MealsSection` (opening `EventEditRoute(epochDay)`, `PlannedSessionEditRoute(epochDay)`, `NutritionDayRoute(epochDay)`).
    - Make `MealsSection` clickable even when empty, make `SleepSection`/`LoadSection`/`CycleSection` navigate to `SleepRoute`/`LoadRoute`/`CycleRoute`, and make `AgendaList` event & meal rows clickable in Calendar Week view.
- **Tests**:
  - Unit tests for `EventEditViewModel` single-occurrence MOVE/EDIT override creation, `ActivityDetailViewModel.setSportType`, `SessionViewModel.linkActivity` + load recompute, `BodyViewModel` backdated/edited entries.

---

## Verification Plan
- `bash tools/verify.sh` — all existing 1,514+ unit tests + new P0 unit tests green, 0 lint errors, release APK clean.
- Manual / emulator verification:
  1. Export backup → grep exported JSON for `spaceToken`, `refreshToken`, `apiKey` → **0 matches**.
  2. Fresh install → Onboarding → *"Restore from backup"* → lands on Today with data + theme/settings intact.
  3. Scan existing barcode from Breakfast → opens `QuantityEditor` directly, 0 new duplicate ingredients.
  4. Edit `0.5` pieces in diary → reopen dialog → still displays `0.5`.
  5. Move one occurrence of weekly soccer training to Wednesday → only that week shifts.
  6. Mark strength session done → sync watch recording → manually link recording → TRIMP shows `"from your sets"`.
