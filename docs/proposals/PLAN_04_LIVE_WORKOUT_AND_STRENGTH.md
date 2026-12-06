# Plan 04 — Live Strength Session & Progression Depth (P1)

Priority: **P1 (Core active workout experience)** · Estimated DB impact: **Schema v17/v18 (additive: `supersetGroup`, `session_exercise_override` or ad-hoc session support, `customRepMin`/`customRepMax`)** · Target workflows: `UF-3`, `UF-5`

---

## Why This Plan Is Necessary

`v0.15.0` (Session screen) and `v0.16.0` (Set-based strength load) transformed MyHealth into a genuinely capable strength tracker. However, using it live in a gym or home setup exposes **six real-world friction points** that other dedicated lifting apps solve out of the box:
1. **Rigid pre-planning requirement**: You cannot hit **"Start now"** on a workout or launch an unplanned freestyle lifting session; everything must first be scheduled as a `PlannedSession` via a date picker.
2. **Zero in-session adaptability**: Gyms have occupied benches and home athletes tweak plans on the fly. Today, adding a bonus 4th set or swapping an exercise forces you to exit the session and permanently mutate the saved `StrengthWorkout` template.
3. **Supersets and timed holds lack real execution support**: Supersets are faked in notes (causing constant scrolling and unwanted rest timers on exercise A1), while timed planks/mobility stretches lack a hold countdown timer.
4. **No in-session performance context**: Lifting progression depends on beating last session's reps or load, yet `SessionScreen` doesn't show *"Last time"* per exercise, and `ExerciseDetailScreen` hides multi-set performance, PRs, estimated 1RM, and volume trends.
5. **Fragile rest cues**: Vibration-only foreground alerts fail the moment the user locks their phone or replies to a message during a 2-minute rest.
6. **Hardcoded progression rules**: All rep ranges (`5..8`, `8..12`, `10..15`) and default rest (`90 s`) are fixed constants, preventing hypertrophy vs strength/power customization.

---

## Scope & Detailed Tasks

### Task 4.1 — One-Tap "Start Now" & Ad-Hoc Freestyle Sessions
- **Reasoning**: Eliminates the ceremony of scheduling a session just to work out right now.
- **Changes**:
  - `WorkoutsScreen.kt` & `WorkoutsViewModel.kt`:
    - Add a primary `"Start"` button directly on each workout card (alongside `⋮ → Plan for a day`). Tapping it creates a `PlannedSession` for `today` (locked, `workoutId = workout.id`, `estimatedTrimp` from sets) and navigates straight into `PlannedSessionRoute(newId)`.
  - `TrainingScreen.kt`, `WorkoutsScreen.kt` & `TodayScreen.kt`:
    - Add `"Quick freestyle workout"` action: creates an empty `PlannedSession` (`STRENGTH_FULL`, `workoutId = null`, flagged as ad-hoc or backed by a transient session workout) and opens `SessionScreen` with an `"+ Add exercise"` button ready to go.
    - On Finish of a freestyle workout, offer an optional checkbox: *"Save as reusable workout template"*.
- **Tests**:
  - `WorkoutsViewModelTest`: `startNow` creates today's session and emits navigation to `PlannedSessionRoute(id)`.

### Task 4.2 — Mid-Session Adaptations (Add/Remove Set, Add/Swap Exercise Without Mutating Template)
- **Reasoning**: Lets the user adapt to busy equipment, extra energy, or mild fatigue during a live session without corrupting future templates.
- **Data Model**:
  - Introduce a lightweight per-session working plan snapshot (or `session_exercise_override` JSON column on `planned_session`, e.g., `sessionRowsJson: String?`, nullable — when `null`, `SessionScreen` reads live from `StrengthWorkout.rows` exactly as today).
  - The moment a user modifies a set count, adds an exercise, or swaps an exercise mid-session, `SessionViewModel` copies the template rows into `planned_session.sessionRowsJson` and mutates only that session's copy.
- **UI (`SessionScreen.kt`, `SessionViewModel.kt`)**:
  - Inside each `ExerciseCard`:
    - `"+ Add set"` button at the bottom of the set rows (copies previous set's target load/reps; warm-up toggleable in `SetEditDialog`).
    - Swipe or `⋮` on an unticked set → `"Remove set"`.
    - Card overflow `⋮`: **"Swap exercise (today only)"** → opens a curated sheet ranking best substitutes from existing [ExerciseSubstitution.kt](file:///home/robert/my_health/shared/src/commonMain/kotlin/com/myhealth/domain/engine/strength/ExerciseSubstitution.kt) (same movement pattern & primary muscles within user's equipment) plus full exercise search; **"Mark as warm-up"** toggle.
  - Bottom of `SessionScreen`: `"+ Add exercise"` button opening `ExercisePickerSheet` (prefilled via `prescriptionFor`).
  - On `SessionFinishSheet`: if the session diverged from its template (`sessionRowsJson != null`), show an opt-in checkbox (off by default): *"Update '<Workout>' template with today's changes"*.
- **Tests**:
  - `SessionSetsTest`: adding/removing sets and swapping exercises updates `StrengthLoad` AU and progression accurately while leaving the underlying `StrengthWorkout` untouched unless opt-in is checked.

### Task 4.3 — Structured Supersets & Circuits
- **Reasoning**: Supersets (A1/A2) and mobility circuits are standard in real training (even the owner's own AI workouts already approximate them with `"A1/A2"` notes!).
- **Data Model (additive)**:
  - Add `supersetGroup: String? = null` (e.g., `"A"`, `"B"`) to `strength_workout_exercise` (and AI relay `WorkoutRow` + Family Sharing payload + Backup).
- **UI & Execution**:
  - `WorkoutEditScreen.kt`: `"Group as superset with next"` toggle (or group chip `A / B / C`) visually brackets linked rows together.
  - `SessionScreen.kt`: Rows sharing a `supersetGroup` render inside a single grouped container with a round indicator (`"Superset A · Round 1 of 3"`), alternating A1 Set 1 → A2 Set 1 → rest timer (only fires after the last exercise of the round, unless the user explicitly set a non-zero transition rest on A1).
  - `ExerciseListParser.kt` (video import): preserve parsed superset/circuit groups into `supersetGroup` instead of discarding them.
- **Tests**:
  - `SessionSetsTest`: superset round ordering, rest-timer trigger only on round completion, `StrengthLoad` unchanged per set.

### Task 4.4 — Timed-Exercise Hold Countdown Timer, Audio Chime & Background Rest Notification
- **Reasoning**: Makes planks, hangs, and mobility routines hands-free, and ensures rest alerts never get missed when switching apps.
- **Changes**:
  - **Hold countdown timer** (`SessionScreen.kt`, `SessionViewModel.kt`):
    - Any set with `seconds != null` gets a `▶ 45 s` timer pill next to its checkbox. Tapping starts a live countdown (with optional 3 s `"Get ready"` lead-in and pause/reset). For unilateral timed exercises (`exercise.isUnilateral`), offers a 2-phase `"Left 45 s → 5 s switch → Right 45 s"` flow. On completion: vibrates/chimes, auto-ticks the set, and starts the rest timer.
  - **Audio cue + Background rest notification**:
    - Add `restTimerSound: Boolean = false` to `AppSettings` (`SettingsSections.kt` & `SessionScreen` menu) using a short platform tone (`ToneGenerator` / `AudioServicesPlaySystemSound`).
    - When a rest timer is running and the app moves to background, schedule a single local notification at `restOverAtMillis` (`AlarmManager`/`WorkManager` or `UNUserNotificationCenter` on iOS; cancelled immediately if the user returns or taps Skip) so the user gets alerted on lock screen / watch. (Coordinates with Plan 08 notifications infrastructure.)
  - **Live session stopwatch & Finish duration override**:
    - Track elapsed session time in `SessionScreen` top subtitle (`"Elapsed 34:12"`) and expose an editable **Duration (min)** field + optional **Session RPE (1–10)** in `SessionFinishSheet` instead of silently guessing from first-to-last tick span.
- **Tests**:
  - `SessionViewModelTest`: hold timer countdown completion auto-ticks set and triggers rest timer; unilateral 2-side flow; custom duration passed to `markSetsDone`.

### Task 4.5 — In-Session History, PRs, Estimated 1RM & Progression Analytics
- **Reasoning**: Seeing what you lifted last session and hitting new PRs is the core motivational and analytical loop of strength training.
- **Domain Engine (`domain/engine/strength/StrengthHistoryEngine.kt` — pure Kotlin)**:
  - Compute per-exercise stats from `StrengthSetLog` history (excluding `isWarmup`):
    - **Last session summary**: all working sets from the most recent prior session (`"Last: 8×60, 8×60, 7×60 kg · Hard"`).
    - **Personal Records**: Heaviest load, Best rep set at heaviest load, Best estimated 1RM (Epley `load * (1 + reps/30)`, capped at ≤12 reps for accuracy), Best single-session volume/tonnage (`Σ reps × load`), Best hold duration (for timed exercises).
    - **Time series**: Per-session max estimated 1RM and total working tonnage for charting.
- **UI**:
  - `SessionScreen.kt`: Show a compact `"Last time: 3×8 @ 60 kg (Hard)"` line under each exercise header (and per-set ghost hint if sets differed). On Finish, celebrate any new PRs in the completion summary (`"New PR: Barbell back squat 82.5 kg est. 1RM"`).
  - `ExerciseDetailScreen.kt`: Upgrade `ProgressionCard` to show PR tiles (Heaviest / Est. 1RM / Best volume), a reusable `LineChartCard` of Est. 1RM & Tonnage over time, and full per-set breakdown for each past session (instead of `sets.first()` only).
  - `SetEditDialog.kt`: Add optional per-set **RPE (6–10)** chip row (writing to existing `StrengthSetLog.rpe`) and optional **Set note**.
- **Tests**:
  - `StrengthHistoryEngineTest`: warm-up exclusion, Epley 1RM cap, pyramid-set summary, PR detection on new session.

### Task 4.6 — Customizable Progression Rules & Rest Defaults
- **Reasoning**: Lets hypertrophy-focused users train in `8–15` reps or strength-focused users train in `3–5` reps without fighting hardcoded ranges.
- **Changes**:
  - Add optional `repMin: Int?`, `repMax: Int?` overrides on `strength_workout_exercise` (defaulting to `ProgressionDefaults.repRangeFor(exercise)` when null) and configurable `defaultRestSec: Int = 90` + `restStepSec: Int = 15` in `AppSettings`.
  - Update `ProgressionEngine` to honor per-row `repMin..repMax` when present.
- **Tests**:
  - `ProgressionEngineTest`: custom `repMin..repMax` overrides default range cleanly while preserving existing `pg01`–`pg12` tests untouched.

---

## Verification Plan
- `bash tools/verify.sh` green (all existing strength/progression/load tests + new tests).
- Emulator & device verification:
  1. Tap `Start` on `Upper A` in `WorkoutsScreen` → lands directly on live `SessionScreen`.
  2. Swap an occupied exercise mid-session + add 1 extra set → Finish without updating template → verify template unchanged and set-based AU includes the extra set.
  3. Run a superset A1/A2 → rest timer fires only after A2.
  4. Run a 45 s plank hold countdown → auto-ticks on zero and starts rest.
  5. Open `ExerciseDetailScreen` after 3 sessions → verify Est. 1RM chart, PR tiles, and full multi-set history.
