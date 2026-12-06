# MyHealth — User Workflow Hypotheses & Gap Map

Date: 2026-12-06 · Codebase baseline: `v0.16.0` (DB schema v16, Android + iOS KMP + Cloudflare MCP Relay)

This document maps the core real-world workflows a dedicated athlete/health-tracker executes across **MyHealth**. For each flow, it states the **user hypothesis** (trigger, mental model, and goal), traces the **ideal end-to-end journey**, compares it against **what the app currently does** (grounded in code), identifies **exact friction points and missing capabilities**, and links each gap to its dedicated implementation plan in `docs/proposals/`.

---

## Workflow Map

| # | User Workflow | Frequency | Primary Screens / Systems | Dedicated Plans |
|---|---|---|---|---|
| **UF-1** | Morning Check-In & Daily Command Center | Daily (morning) | `TodayScreen`, `MoreScreen`, `DayDetailScreen` | [PLAN_01](PLAN_01_TRUST_BUGS_AND_SURFACING.md), [PLAN_02](PLAN_02_TODAY_AND_NAVIGATION.md) |
| **UF-2** | Daily Food, Beverage & Restaurant Logging | 3–6× / day | `NutritionScreen`, `AddFoodScreen`, `ScanScreen`, `MealTemplatesScreen` | [PLAN_01](PLAN_01_TRUST_BUGS_AND_SURFACING.md), [PLAN_03](PLAN_03_NUTRITION_WORKFLOW.md) |
| **UF-3** | Live Strength & Mobility Workout (Gym / Home) | 2–5× / week | `SessionScreen`, `WorkoutsScreen`, `WorkoutEditScreen`, `ExerciseDetailScreen` | [PLAN_04](PLAN_04_LIVE_WORKOUT_AND_STRENGTH.md) |
| **UF-4** | Handling Real-Life Disruptions (Sick, Injured, Travel, Watch-less, Schedule Change) | Weekly / ad-hoc | `TrainingScreen`, `CalendarScreen`, `DayDetailScreen`, `ActivitiesScreen` | [PLAN_01](PLAN_01_TRUST_BUGS_AND_SURFACING.md), [PLAN_05](PLAN_05_DISRUPTIONS_WELLNESS_AND_ACTIVITIES.md) |
| **UF-5** | Weekly & Monthly Health, Performance & Goal Review | Weekly / monthly | `LoadScreen`, `SleepScreen`, `BodyScreen`, `CycleScreen`, `GoalsScreen`, `RunningPrsScreen`, `BikeScreen`, `ZonesScreen` | [PLAN_01](PLAN_01_TRUST_BUGS_AND_SURFACING.md), [PLAN_05](PLAN_05_DISRUPTIONS_WELLNESS_AND_ACTIVITIES.md), [PLAN_06](PLAN_06_HEALTH_INSIGHTS_AND_CORRELATIONS.md) |
| **UF-6** | AI Coaching & Family Library Collaboration | 1–3× / week | `AiPlanningScreen`, `relay/src/mcp.ts`, `ShareLibraryScreen` | [PLAN_07](PLAN_07_AI_RELAY_AND_FAMILY_SHARING.md) |
| **UF-7** | First Launch, Phone Migration, Backups, Glanceable Access & iPhone Parity | Occasional / passive | `OnboardingScreen`, `BackupScreen`, `IntegrationsScreen`, `SettingsScreen`, iOS shell | [PLAN_01](PLAN_01_TRUST_BUGS_AND_SURFACING.md), [PLAN_08](PLAN_08_PLATFORM_WIDGETS_IOS_PARITY.md) |

---

## UF-1: Morning Check-In & Daily Command Center

### User Hypothesis
Right after waking up (or stepping off the scale with coffee in hand), the user opens MyHealth for 20–30 seconds to answer four questions:
1. *"How did I recover overnight?"* (sleep, recovery score, resting HR, subjective feel)
2. *"What is fixed or planned today?"* (soccer match at 19:00? race? strength session?)
3. *"What are my fuel and hydration targets today, and did my watch sync?"*
4. *"Let me log my morning weight / first glass of water / quick check-in without drilling through 3 menus."*

### Ideal Flow
1. User opens app → **Today** renders immediately with a date-aware sync status (`"Synced today 07:12"` or `"Last synced 2 days ago"`).
2. Top **Quick Actions** strip offers one-tap `+250 ml`, `+ Food`, `+ Weight`, `Check-in`, and `Start workout`.
3. **Today's Schedule** shows both fixed Calendar Events (e.g., *"19:00 Soccer Match · Key event"*) and Planned Sessions in one coherent timeline, with a direct `Start` button for strength/mobility.
4. **Daily Vitals & Activity** card shows steps, active kcal, water progress, sleep duration, and latest weight vs goal.
5. When navigating beyond the 5 tabs, **More** is organized into scannable sections (*Performance*, *Training*, *Nutrition*, *Health*, *Sync & Sharing*, *System*) with icons and live status badges (e.g., *"AI planning · 2 changes applied"*, *"Family sharing · 1 update available"*).

### Current Reality & Gaps
- **Calendar events missing from Today**: `TodayViewModel.kt` never observes today's `CalendarEvent`s; match days and races are invisible on the home dashboard even though they drive `DayType` and nutrition targets.
- **Health summary fetched but discarded**: `TodayUiState.healthSummary` (steps, active kcal, floors, HRV) is loaded in `TodayViewModel.kt` and never rendered in `TodayScreen.kt`.
- **No quick actions on Today**: Logging weight requires `More → Body & Health → FAB`; logging water requires switching to `Nutrition`; starting an ad-hoc workout is impossible.
- **Sync timestamp hides stale days**: `lastSyncedLabel` in `TodayUiState.kt` prints only `HH:mm` without a date.
- **Flat 20-item `MoreScreen`**: `MoreScreen.kt` renders 20 ungrouped text-only rows without icons, categories, or status indicators.

---

## UF-2: Daily Food, Beverage & Restaurant Logging

### User Hypothesis
Food logging succeeds or fails on **speed under repetition** and **graceful handling of imperfect real-world meals**:
- *Home breakfast / standard lunch*: The user eats 3–5 familiar ingredients (oats, milk, whey, banana) or a saved recipe, often repeating yesterday's breakfast but eating a different dinner.
- *Supermarket packaged food*: The user scans a barcode—half the time it's a product they've scanned before; the other half it's new.
- *Eating out / cafeteria / social dinner*: The user has no nutrition label and no barcode, only a rough estimate (~750 kcal, 35g protein) and doesn't want to pollute their permanent ingredients catalog.
- *Health-conscious review*: Besides calories and P/C/F, the user wants to see if they hit their fiber target or blew past their sugar, saturated fat, or salt cap.

### Ideal Flow
1. **Repeat meal**: Tap Breakfast `+ Add` → tap 3 items in a multi-select basket (each prefilled with last-used quantity/unit, supporting decimal values like `0.5` pieces or `1.5` servings) → tap `Log 3 items` once. Or tap a slot's `Copy yesterday's Breakfast` / `Save as template`.
2. **Barcode scan**: Tap `Scan` from Breakfast → scan yogurt → if barcode exists in local catalog, skip network lookup and jump straight to `QuantityEditor` to log directly into Breakfast; if new, fetch Open Food Facts → review → save → land directly in `QuantityEditor` for Breakfast (not back on `RECENTS` where it's hidden!).
3. **Restaurant / ad-hoc meal**: Tap `+ Quick add` → enter `"Canteen curry"`, `750 kcal` (optional P/C/F) → logs cleanly without creating a fake reusable `Ingredient`.
4. **Search without barcode**: Search local catalog first; if not found, tap *"Search Open Food Facts"* by name.
5. **Nutrition header**: Compact water bar + kcal/P/C/F + expandable (or secondary strip) **Fiber / Sugar / Sat Fat / Salt** progress vs the engine's already-computed targets, with over-target color feedback. Empty snack/pre/post slots stay collapsed until tapped.

### Current Reality & Gaps
- **No quick-add / ad-hoc logging**: `MealLogWriter` requires an `ingredientId` and all 4 macros (`kcal`, `P`, `C`, `F`) are mandatory.
- **Barcode ignores local catalog**: `ScanViewModel` / `IosScanViewModel` never call `ingredientRepo.getByBarcode(barcode)` → duplicates on rescan, unnecessary network calls, and post-save navigation drops the user onto `AddFoodScreen`'s `RECENTS` tab where unused items are filtered out.
- **One item per round trip + double title**: `AddFoodScreen` pops back after every item and wraps each single ingredient in its own `MealLog` named after the ingredient, causing duplicate names in `MealSlotSection`.
- **Decimal truncation & hidden `pieceGrams`**: `QuantityDialog`, `QuantityEditor`, and `MealTemplateEditScreen` pass `decimals = 0` to `NumberField` (corrupting `0.5`/`1.5` on edit); `IngredientEditCards` hides `pieceGrams` unless `basis == PER_PIECE` even though `AddFoodUiState` supports `PIECE` logging for `PER_100G`/`PER_100ML`.
- **Zero UI for secondary nutrients**: `fiberG`, `sugarCapG`, `satFatCapG`, and `saltG` are computed by `NutritionTargetEngine` and summed in `MacroTotals`, yet never shown anywhere in UI.
- **Rigid copy/edit/search**: Only whole-day "Copy yesterday" (no single-slot copy, no duplicate guard); cannot move logged items across slots/days or edit meal time/notes; no OFF text search; no template search; all 8 slots always expanded.

---

## UF-3: Live Strength & Mobility Workout (Gym / Home)

### User Hypothesis
Strength and mobility sessions happen **in real time with sweaty hands and unpredictable gym environments**:
- Sometimes the user follows today's planned session; other times they decide spontaneously *"I have 30 minutes, let's run Upper A right now"* or *"let me do an improvised kettlebell session."*
- Mid-workout, the squat rack is occupied (need to swap Back Squat → Goblet Squat for today only), or they feel great and add a 4th set, or they alternate A1/A2 supersets.
- Before lifting, they glance at *"What did I lift last time?"* to beat their previous reps or load.
- For timed holds (planks, 45 s pigeon stretch), they need a countdown timer so they don't stare at a wall clock.
- Between sets, they might switch apps (music/messages) and still want a chime or notification when rest ends.

### Ideal Flow
1. **Start anytime**: Tap `Start` on Today's planned session, OR tap `Start now` directly on any workout in `WorkoutsScreen`, OR tap `Quick freestyle workout` to build sets on the fly.
2. **Guided execution**:
   - Each exercise card displays `"Last time: 3 × 8 @ 60 kg (Easy)"` + PR badge / est. 1RM.
   - Superset pairs (A1/A2) render grouped together so the user ticks A1 → A2 without scrolling, and rest starts only after the round completes.
   - Timed exercises include an inline `Start 45 s` countdown timer (with optional L/R side switch for unilateral holds) that auto-ticks the set on completion.
   - Mid-session actions allow `+ Add set`, `Remove set`, `Swap exercise (today only)` powered by `ExerciseSubstitution`, and `+ Add exercise`—without mutating the saved template unless the user opts in on Finish.
3. **Reliable rest cue**: Configurable vibration + optional audio chime + foreground/lock-screen notification when the user backgrounds the app during rest.
4. **Finish cleanly**: Live session stopwatch (editable on Finish), rate working exercises, see `"Next time: …"` + any new PRs, and manually link/re-link to a watch recording whenever it syncs.

### Current Reality & Gaps
- **No ad-hoc start**: `SessionScreen` strictly requires an existing `PlannedSession`; `WorkoutsScreen` only has `⋮ → Plan for a day` (DatePicker → snackbar, no launch).
- **Zero mid-session editing**: Cannot add/remove a set, add an exercise, or swap an exercise without leaving `SessionScreen` to permanently mutate the reusable `StrengthWorkout` template.
- **No structured supersets**: Only faked via free-text notes (`"A1/A2"`).
- **No hold countdown timer, no audio cue, no background rest notification**: Timed exercises are plain checkboxes; rest alert is foreground vibration only.
- **No in-session history, PRs, or 1RM**: No "last time" comparison; `ExerciseDetailScreen` only displays `sets.first()` as plain text with no PRs, 1RM, or volume chart.
- **No manual link to watch recording & no manual duration**: Duration is guessed from first-to-last tick span; no UI to manually link/unlink a `PlannedSession` to an activity (leaving the v0.16.0 done-before-sync gap unresolved).

---

## UF-4: Handling Real-Life Disruptions & Schedule Changes

### User Hypothesis
Training rarely goes according to a static textbook week. Users frequently encounter:
- **Illness / minor injury**: *"I have a mild cold"* or *"my left hamstring is tight — no sprinting or heavy legs for 5 days, upper body & mobility are fine."*
- **Travel / no gym**: *"I'm at a hotel for 4 days with only bodyweight."*
- **Watch-less sessions**: Played a 90-minute soccer match (watches forbidden in official matches!) or forgot to charge the watch before a gym session.
- **One-off schedule shifts**: Weekly Tuesday soccer training moved to Wednesday this week only, or shifting Thursday's tempo run to Friday.

### Ideal Flow
1. **Daily wellness & status**: Quick check-in logs soreness/fatigue/mood/stress (1–5) and optional **Active Status** (*Healthy*, *Sick*, *Injured [body region]*, *Travelling [equipment preset]*, *Manual Deload*). `RecoveryEngine` folds subjective wellness into recovery score (via `extraComponents`) and `SuggestionEngine` automatically respects active injury/illness/travel constraints.
2. **Watch-less activity logging**: Tap `+ Log activity` on `ActivitiesScreen` or `DayDetailScreen` → pick sport (e.g., `SOCCER_MATCH`), date/time, duration, distance, RPE, optional match stats (minutes played, surface, goals/assists), notes → creates a `MANUAL` activity that earns TRIMP, updates weekly load, and links cleanly to the match event.
3. **Fix imported activities**: Change misclassified `sportType` (e.g., Garmin recorded `OTHER` instead of `SOCCER_TRAINING`) or adjust duration/distance directly in `ActivityDetailScreen`.
4. **Effortless rescheduling**:
   - Editing/moving a single occurrence of a recurring event offers *"This occurrence only"* (writing an `EventOverride` `MOVE`/`EDIT`) vs *"Whole series"*.
   - Planned sessions offer one-tap `Move to another day` / `Swap with…` directly from `TrainingScreen` and `DayDetailScreen`.
   - `DayDetailScreen` acts as a full day workbench with `+ Event`, `+ Session`, `+ Meal`, and `+ Activity`.

### Current Reality & Gaps
- **No wellness check-in or disruption mode**: Neither `RecoveryEngine` nor `SuggestionEngine` models illness, injury, travel, subjective soreness/fatigue, or user-requested deload weeks.
- **No manual activity logging & locked fields**: No UI exists to create a `MANUAL` activity; `ActivityDetailScreen` only edits `title`, `note`, and `rpe` (ignoring existing `ActivityRepository.setSportType`).
- **`EventOverride` MOVE/EDIT unused**: Domain/DB already supports single-occurrence `MOVE` and `EDIT`, but the UI only ever writes `SKIP`.
- **Slow rescheduling & read-only Day Detail**: Moving a session takes 4 taps; `DayDetailScreen` has no `+ Add` buttons and empty Meals / Sleep / Load / Cycle cards are non-interactive; `CalendarScreen` Week agenda events/meals aren't clickable and there is no calendar search.

---

## UF-5: Weekly & Monthly Health, Performance & Goal Review

### User Hypothesis
Once a week (e.g., Sunday evening) and before key races or check-ups, the user zooms out to answer:
1. *"How much did I run / ride / play soccer / lift this week and month?"*
2. *"Are my calories actually matching my weight change, or is my TDEE estimate off?"*
3. *"Am I on track for my 5k race, bench press goal, and soccer availability?"*
4. *"Why did my recovery dip—was it sleep debt, bedtime drift, HRV drop, cycle phase, or training strain?"*

### Ideal Flow
1. **Performance & Volume**:
   - `ActivitiesScreen` shows monthly/weekly rollups (count, hours, km, elevation, TRIMP) by sport, supports search + multi-sport/date filters, displays GPS route maps (`latLngE7`) and cadence/full-lap detail, and tracks running shoe / bike mileage.
   - `TrainingScreen` offers a multi-week **Macrocycle / Race Build** timeline (Base → Build → Peak → Taper → Race Week) alongside the weekly board.
   - `GoalsScreen` tracks `STRENGTH_LIFT` automatically via linked `exerciseId` (from `StrengthSetLog`/`ExerciseProgress`) and `SOCCER_AVAILABILITY` automatically from matches, with a goal detail trend chart and projected completion date.
   - `RunningPrsScreen` lets users delete manual PRs and enter `hh:mm:ss`; `BikeScreen` shows W/kg, FTP trend, and Coggan power zones.
2. **Nutrition Analytics**: 7d / 30d average kcal & macros, adherence %, weekly calorie balance, and an **Adaptive TDEE Calibration** indicator comparing logged intake against 14–28d smoothed weight change.
3. **Health & Correlations**:
   - `SleepScreen` supports 14d/30d/90d ranges, manual entry/editing, a **Sleep Debt** counter, **Bedtime Consistency** chart, target line, and nightly stage hypnogram.
   - `BodyScreen` supports backdating/editing measurements, body composition (`muscleMassKg`, `bodyWaterPercent`), optional circumferences, and charts for stored wearable vitals (**HRV**, **VO2max**, **Steps**, **SpO2**).
   - `CycleScreen` logs daily symptoms, flow, pain, mood, and notes, and allows editing past period entries.
   - A **Trends / Correlations** view overlays two signals (e.g., Sleep vs Recovery, Load vs Weight/Intake, Cycle Phase vs Resting HR).

### Current Reality & Gaps
- **Zero volume rollups, search, route maps, or gear tracking** on Activities; `latLngE7` and `cadenceSpm` are stored in DB and unused.
- **Zero multi-day nutrition trends or adaptive TDEE calibration**.
- **`STRENGTH_LIFT` and `SOCCER_AVAILABILITY` goals are 100% manual** with no progress bar; no goal has a history chart; `RunningPrsScreen` can't delete manual PRs and lacks an Hours field.
- **Stored wearable metrics invisible**: `hrvRmssdMs`, `vo2Max`, `steps`, `floors`, `avgSpo2Percent`, `avgRespiratoryRate`, `bodyBattery`, `stressAvg` are persisted in `DailyHealthSummary` without any charts.
- **Sleep, Body, Cycle depth**: Sleep locked to 14 nights and read-only (no sleep debt/consistency UI despite `RecoveryEngine` computing them); Body ignores stored composition fields and can't backdate; Cycle has no daily symptom/flow/note logging and can't edit past entries.

---

## UF-6: AI Coaching & Family Library Collaboration

### User Hypothesis
- **AI Coach (Claude / ChatGPT via MCP Relay)**: The user talks to their AI coach like a real human coach: *"My legs are cooked after Sunday's match, adjust this week's runs, prescribe structured intervals, and suggest high-carb dinners for Friday pre-match using ingredients I already have."* They expect the changes to appear on the phone automatically with a gentle notification.
- **Family Sharing (Household)**: Partners/family members cook together and share workouts—when one creates a recipe or edits macros, the other sees it smoothly without remembering to manually press Refresh/Upload every time, and they can share a weekly dinner plan.

### Ideal Flow
1. **Holistic AI Coach**:
   - Opt-in `NUTRITION` data group exposes targets, recent diary intake, water, templates, and ingredients to the MCP relay, plus write tools to create templates/ingredients and propose/log planned meals.
   - Existing training tools gain structured interval steps (`WorkoutStructure`), granular sleep/HRV, running PRs/VDOT, FTP, muscle-load heat map, and optional goal/event management.
   - Phone syncs AI automatically on **foreground resume** (debounced) and shows a local notification (*"AI coach updated 3 sessions — tap to review or undo"*), with per-change Undo alongside batch Undo.
2. **Effortless Family Sharing**:
   - Background/startup refresh checks for family updates and shows a subtle badge on `More → Family sharing` (optional auto-upload of own edits).
   - Supports sharing **weekly meal plans / daily meals** and **family calendar events** (matches, schedules).
   - Warns before barcode-reusing a local ingredient with significantly different macros, protects against multi-device overwrite with version checks, and cleans up remote member/share metadata on `leave()`.

### Current Reality & Gaps
- **AI Relay is training-only**: 0% nutrition visibility or write capability; `AiActivityDto` drops RPE/zones/power/laps; `AiBodyDto` omits HR zones despite docstrings claiming them; sleep is reduced to a single 7-day scalar; intervals can only be written as plain-text descriptions; no foreground sync, no arrival notification, and Undo is all-or-nothing per batch.
- **Family Sharing is 100% manual**: Never runs in background/startup; no badges; limited to 4 static library kinds; silent barcode macro mismatch; no optimistic concurrency on `putItem`; orphan Firestore data on `leave()`.

---

## UF-7: First Launch, Phone Migration, Backups, Glanceable Access & iPhone Parity

### User Hypothesis
- **Phone upgrade / reinstall**: The user exports a backup from their old phone, installs MyHealth on the new phone, taps *"Restore from backup"* on the welcome screen, grants Health permissions, and is back to normal in 2 minutes—without leaking API keys if they email/cloud-save the backup file.
- **Passive daily touchpoints**: Without opening the app, the user glances at a home-screen widget (remaining kcal/protein, water, today's workout) and gets optional gentle reminders (e.g., weigh-in, water, evening meal check, backup due).
- **Ecosystem interoperability**: Meals, water, weight, and strength workouts logged in MyHealth can optionally sync *back* to Health Connect / Apple Health so Garmin / Apple Fitness / Google Fit stay consistent.
- **iPhone parity**: A family member on iPhone (via TestFlight) expects calendar import, HRV recovery, running cadence, and "Share YouTube video → MyHealth" to work just like Android.

### Ideal Flow
1. **Guided Onboarding + Migration**: Welcome step offers **"Start fresh"** or **"Restore from backup"**; fresh setup flows cleanly into Health Connect / Apple Health permission grant (avoiding an immediate error banner on Today).
2. **Safe, Complete, Automated Backups**: Plaintext JSON backups **exclude** secrets (`shareConfig` tokens, `aiConfig.spaceToken`) unless explicitly exported via an encrypted/passphrase option; `AppSettings` (theme, sync interval, calendar rules, cycle/rest-timer prefs) *are* preserved; optional weekly auto-backup to a user-chosen folder (SAF / Files) with last-backup indicator.
3. **Glanceable Widgets & Optional Reminders**: Home-screen widget (Android Glance / iOS WidgetKit) showing kcal/P/water/next session + quick `+250 ml`; opt-in local notifications (off by default, granular per category).
4. **Optional Health Write-Back**: Opt-in toggles to write Nutrition, Hydration, Weight, and Strength Workouts back to Health Connect / HealthKit.
5. **Full iOS Parity**: EventKit calendar import, Apple Health HRV (`SDNN`), running cadence, workout titles/metadata, enabled `MyHealthShare` extension in TestFlight, honoring `syncIntervalHours`, and hiding Android-only settings on iOS.

### Current Reality & Gaps
- **Plaintext credential leak in backups**: `BackupService.kt:120–121` exports `shareConfig` (Firebase `apiKey`, `joinCode`, `refreshToken`) and `aiConfig` (`spaceToken`) into plain JSON despite `BackupScreen.kt:51` and `BackupService.kt:27` stating credentials are never backed up. Meanwhile `AppSettings` are lost on restore.
- **Onboarding dead-end on migration**: No "Restore from backup" entry; no Health permission prompt.
- **Zero widgets, zero local notifications, zero scheduled backups, strictly read-only HC/HealthKit**.
- **iOS gaps**: `NoDeviceCalendarReader`, no HRV/running-cadence/workout-title reads, hardcoded 6h background refresh, Android-only Settings rows visible on iOS, and TestFlight ships with `-f share_extension=false`.
- **Docs drift**: `README.md` and `docs/STATUS.md` are significantly behind `v0.16.0`.

---

## Index of Dedicated Improvement Plans

1. **[PLAN_01 — Trust, Bug Fixes & Surfacing Built Capabilities](PLAN_01_TRUST_BUGS_AND_SURFACING.md)** *(P0 — immediate)*
2. **[PLAN_02 — Today Command Center & Grouped Navigation](PLAN_02_TODAY_AND_NAVIGATION.md)** *(P1 — daily entry point)*
3. **[PLAN_03 — Frictionless Daily Nutrition & Analytics](PLAN_03_NUTRITION_WORKFLOW.md)** *(P1 — highest-frequency daily loop)*
4. **[PLAN_04 — Live Strength Session & Progression Depth](PLAN_04_LIVE_WORKOUT_AND_STRENGTH.md)** *(P1 — active gym/home loop)*
5. **[PLAN_05 — Disruptions, Subjective Wellness & Activity Completeness](PLAN_05_DISRUPTIONS_WELLNESS_AND_ACTIVITIES.md)** *(P1 — real-world adaptability)*
6. **[PLAN_06 — Sleep, Body, Cycle & Cross-Metric Health Insights](PLAN_06_HEALTH_INSIGHTS_AND_CORRELATIONS.md)** *(P2 — long-term insight)*
7. **[PLAN_07 — AI Coach Relay v2 & Seamless Family Sharing](PLAN_07_AI_RELAY_AND_FAMILY_SHARING.md)** *(P2 — connected ecosystem)*
8. **[PLAN_08 — Platform Lifecycle, Widgets, Notifications, Write-Back & iOS Parity](PLAN_08_PLATFORM_WIDGETS_IOS_PARITY.md)** *(P2 — polish & parity)*
