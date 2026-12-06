# Plan 05 — Real-Life Disruptions, Subjective Wellness & Activity Completeness (P1)

Priority: **P1 (Real-world athlete adaptability)** · Estimated DB impact: **Schema v18 (additive tables: `daily_wellness`, `training_override`, `gear_item`; additive columns on `goal` & `activity_session`)** · Target workflows: `UF-4`, `UF-5`

---

## Why This Plan Is Necessary

Wearables measure objective heart rate and sleep duration, but they **miss half of real athletic life**:
1. **No concept of illness, injury, soreness, or travel**: When an athlete wakes up with a sore hamstring, a cold, or is away in a hotel without barbells, MyHealth's `SuggestionEngine` keeps proposing hard runs and heavy leg days (unless the user manually creates `BLOCKED` calendar events and edits equipment in Settings). Meanwhile `RecoveryEngine` already designed an `extraComponents` extension point (`RecoveryEngine.kt:58`) that sits unused.
2. **Watch-less sports are unloggable**: Official soccer matches forbid watches; gym sessions or swims sometimes happen without a tracker. Today there is **zero UI** to manually log an activity, leaving glaring holes in training load (CTL/ATL), nutrition TDEE, and match history.
3. **Activities lack analytical rollups, route maps & gear tracking**: `ActivitiesScreen` caps unfiltered views at 500 rows with no text search, no monthly/weekly mileage/hours rollups, no shoe/bike mileage tracking, and no GPS route visualization—even though `ActivityStreams.latLngE7` and `cadenceSpm` are already stored in the database.
4. **Strength & Soccer goals are disconnected from data**: `GoalType.STRENGTH_LIFT` cannot reference an `exerciseId`, and `GoalType.SOCCER_AVAILABILITY` ignores recorded soccer matches—leaving both goals permanently manual with zero progress tracking.
5. **Single-week myopia & slow rescheduling**: `TrainingScreen` shows one week at a time with no visual multi-week race-build roadmap, and moving/swapping a planned session takes 4 taps.

---

## Scope & Detailed Tasks

### Task 5.1 — Daily Subjective Wellness Check-In & `RecoveryEngine` Integration
- **Reasoning**: Captures how the body actually feels (local soreness, mood, illness symptoms) and closes the gap when wearable HRV/sleep data is missing or misleading (e.g., Garmin watches often score "good sleep" on the first night of a cold).
- **Data Model (additive table `daily_wellness`)**:
  - `day: Long` (PK), `soreness: Int?` (`1..5`), `fatigue: Int?` (`1..5`), `stress: Int?` (`1..5`), `mood: Int?` (`1..5`), `status: WellnessStatus` (`HEALTHY`, `SICK`, `INJURED`, `TRAVELLING`), `affectedMusclesJson: String?` (list of `MuscleGroup`s for localized soreness/injury), `note: String?`, `updatedAtMillis: Long`.
- **Engine (`RecoveryEngine.kt`)**:
  - Wire a pure `WellnessRecoveryComponent` into `RecoveryEngine.extraComponents`:
    - When `status == SICK`, emit flag `ILLNESS_ACTIVE` and cap `RecoveryBand` at `STRAINED` (or apply strong negative component).
    - When `soreness`/`fatigue` are logged, fold a weighted subjective score (weight ~15, renormalized cleanly when absent so existing `rec01`–`rec10` tests remain byte-identical when `wellness == null`).
- **UI**:
  - Compact `"Check-in"` quick action on `TodayScreen` (from Plan 02) and `"Wellness"` card on `LoadScreen` / `DayDetailScreen`: 10-second bottom sheet with 1–5 icon chips for Soreness / Energy / Mood, Status selector (`Healthy / Sick / Injured / Travelling`), tappable mini `BodyFigure` to mark sore/injured muscles, and optional note.
- **Tests**:
  - `RecoveryEngineTest`: existing tests unchanged with `wellness = null`; `SICK` forces strained/flag; high soreness lowers recovery score proportionally.

### Task 5.2 — Disruption Mode, Manual Deload, Quick Reschedule & Macrocycle Roadmap
- **Reasoning**: Makes the training planner genuinely responsive to life instead of forcing the user to fight generated weeks by hand.
- **Data Model (additive table `training_override`)**:
  - `id`, `startDay`, `endDay`, `kind: OverrideKind` (`SICK`, `INJURED`, `TRAVEL`, `MANUAL_DELOAD`), `blockedSportsJson: String?`, `blockedMusclesJson: String?`, `equipmentOverrideJson: String?`, `note: String?`.
- **Suggester Engine (`SuggestionEngine.kt`, `Constraints.kt`, `Periodization.kt`)**:
  - Add pure rules (inert when `overrides` is empty, preserving `sug01`–`sug43` and `sug28_baseline.txt` byte-identical):
    - `SICK`: suppress all training sessions on `[startDay..endDay]` (rest only, with rationale `"Sick / recovery override"`), plus optional gentle ramp-back (no `HIGH`/`MAX` intensity for 3 days after `endDay`).
    - `INJURED`: exclude `blockedSports` and any strength exercise targeting `blockedMuscles` (automatically steering strength toward uninjured muscle groups!).
    - `TRAVEL`: temporarily swap `availableEquipment` to `equipmentOverride` (e.g., `BODYWEIGHT` + `BAND`) and `TrainingPlace.HOME`/travel defaults.
    - `MANUAL_DELOAD`: force `TrainingPhase.RECOVERY_WEEK` (`reason = USER_REQUESTED`) for the specified week.
- **UI (`TrainingScreen.kt`, `SuggestionReviewScreen.kt`)**:
  - **"Adjust week / Status"** menu on `TrainingScreen`: set Sick / Injured / Travelling / Request Recovery Week.
  - **Quick session move/swap**: Add `"Move to another day"` and `"Swap with…"` to `PlannedSessionCard`'s overflow menu (and allow swapping/removing individual sessions on `SuggestionReviewScreen` before accepting).
  - **Macrocycle / Race-Build View**: Add a `"Roadmap"` toggle on `TrainingScreen` showing a scrollable multi-week timeline from today to the primary goal's race/target date—displaying each week's phase pill (`Base → Build → Peak → Taper → Race`), projected weekly AU target bar, key calendar events, and planned deload weeks.
  - Allow creating/editing structured intervals (`WorkoutStructure`) inside `PlannedSessionEditScreen` (add warm-up / repeat block / cool-down rows) and optionally exporting structured sessions as `.fit` / `.zwo` workout files for Garmin/Zwift.
- **Tests**:
  - `SuggestionDisruptionTest`: sick week produces rest + gentle return; hamstring injury blocks running & lower-body lifting while scheduling upper body; travel mode picks bodyweight substitutes; manual deload triggers recovery week.

### Task 5.3 — Manual Activity Logging, Full Activity Editing & Search/Volume Rollups
- **Reasoning**: Ensures watch-less workouts (especially soccer matches!) count accurately toward training load, nutrition, and sport history, and makes browsing years of activities effortless.
- **UI & Repository (`ActivitiesScreen.kt`, `ActivityDetailScreen.kt`, `ActivityEditScreen.kt`)**:
  - **Manual Activity Logging**: Add a FAB `"+ Log activity"` on `ActivitiesScreen` (and `DayDetailScreen`) opening `ManualActivityScreen` / dialog: Sport type, Title, Date, Start time, Duration, optional Distance, optional Elevation, optional Avg HR, RPE (1–10), optional Calories, Notes, and optional link to a calendar event / planned session. Saves with `ActivitySource.MANUAL`, triggers `requestLoadRecompute(day)` and `requestTargetRecompute()`.
  - **Edit existing activity fields**: Allow editing `sportType` (Task 1.5), `durationSec`, `distanceMeters`, `elevationGainMeters`, and `activeCaloriesKcal` (pinning edited fields into `userEditedFields` so future HC/FIT re-syncs never overwrite user corrections).
  - **Search, multi-filter & volume rollups**:
    - Add text search (title + notes), multi-select sport chips, sub-sport filter (`SOCCER_MATCH` vs `SOCCER_TRAINING`, `RUN_TRAIL` vs `RUN_TREADMILL`), and date-range filter (removing the 500-row hard cap via paged/windowed queries).
    - Upgrade `MonthHeader` in `ActivitiesScreen.kt` (plus add a toggleable Weekly/Monthly/Yearly summary card) to display **Session count · Total duration · Total distance · Total elevation · Total TRIMP** for the active filter.
- **Tests**:
  - `ActivityIngestorTest`: edited duration/distance/sportType survive subsequent HC/FIT re-merge via `userEditedFields`; `ActivitiesUiStateTest`: monthly volume rollup sums accurately per filter.

### Task 5.4 — Route Map, Cadence/Lap Detail, Soccer Stats & Gear Mileage
- **Reasoning**: Unlocks already-captured GPS/cadence/lap data and delivers genuine soccer-specific and runner/cyclist gear tracking.
- **Changes**:
  - **GPS Route Preview (`ActivityChartCards.kt`)**: When `streams.latLngE7` is non-empty, render a lightweight offline-safe **Route Card** drawing the normalized GPS polyline on Compose `Canvas` (start/finish markers, km/mile split ticks, optional color-coding by pace or HR zone—zero Google Maps SDK dependency, works 100% offline on both Android and iOS!). Also add `"Export GPX"` share action.
  - **Cadence chart & richer `LapsCard`**: Add a Cadence `LineChartCard` when `streams.cadenceSpm` is present; add lap pace/speed, max HR, and calories columns to `LapsCard`; add touch-scrubbing tooltips to `LineChartCard` and `BarChartCard` (`ui/common/charts/`).
  - **Soccer Match Stats** (optional JSON metadata column `sportStatsJson` on `activity_session`): For `SOCCER_MATCH` / `SOCCER_TRAINING`, show an optional collapsible **Match details** card (minutes played, position, surface: grass/turf/indoor, scoreline, goals, assists) and a season summary card (matches played, minutes, availability %).
  - **Shoe / Bike Gear Tracking** (`gear_item` table + `gearId: Long?` on `activity_session`):
    - Manage running shoes and bikes (name, brand, sport group, purchase date, max km threshold e.g. `700 km`, default-for-sport flag, retired toggle).
    - Auto-assign default gear to newly ingested runs/rides (editable on `ActivityDetailScreen`) and show cumulative distance + warning when approaching retirement mileage.
- **Tests**:
  - Pure `RouteProjectionTest` (Mercator/aspect normalization of `latLngE7` to Canvas coordinates), `GearMileageTest` (cumulative km across activities, retirement warning threshold).

### Task 5.5 — Auto-Tracked Strength & Soccer Goals + Goal Detail Charts
- **Reasoning**: Eliminates the awkward split where running/bike/weight goals track automatically while strength and soccer goals do nothing.
- **Data Model (additive column on `goal`)**:
  - Add `linkedExerciseId: String?` on `goal` (for `GoalType.STRENGTH_LIFT`: pick any exercise from catalog/custom library + target load kg & target reps, e.g., *"Barbell back squat: 100 kg × 5"* or *"Est. 1RM 120 kg"*).
  - Allow `linkedEventId` on `GoalType.BIKE_EVENT` as well (currently restricted to `RACE_TIME`).
- **Engine (`GoalProgress.kt`)**:
  - `STRENGTH_LIFT`: read `StrengthSetLog` / `ExerciseProgress` for `linkedExerciseId` → compute current best load / est. 1RM vs target, automatic progress bar & `onTrack` rate.
  - `SOCCER_AVAILABILITY`: compute attended/completed `SOCCER_MATCH` (and/or `SOCCER_TRAINING`) count vs scheduled calendar occurrences over the goal window (e.g., *"11 of 12 matches played · 92%"*).
  - Compute **projected completion date** and **required weekly improvement** across all auto-tracked goal types.
- **UI (`GoalsScreen.kt`, new `GoalDetailScreen.kt`)**:
  - Tapping a goal opens `GoalDetailScreen` with a historical trend chart (weight vs target trajectory line, VDOT / predicted time trend, FTP trend, exercise est. 1RM trend, or weekly consistency bars) and milestone projections.
- **Tests**:
  - `GoalProgressTest`: `STRENGTH_LIFT` auto-progress from `StrengthSetLog`, `SOCCER_AVAILABILITY` ratio against calendar matches, projected date math.

---

## Verification Plan
- `bash tools/verify.sh` green, including migration chain 1 → 18 and backup round-trip.
- Emulator verification:
  1. Log daily check-in (`INJURED`, `HAMSTRINGS`) → generate suggestions → confirm no runs or lower-body strength proposed, upper body scheduled.
  2. Log a manual 90-min soccer match → appears in Activities, adds TRIMP to Load, updates `SOCCER_AVAILABILITY` goal.
  3. Open a FIT run with GPS → Route polyline card, cadence chart, and full lap pace/maxHR display offline.
  4. Assign running shoes as default for `RUN` → mileage increments automatically across runs.
