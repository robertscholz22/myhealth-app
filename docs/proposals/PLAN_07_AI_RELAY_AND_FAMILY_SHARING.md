# Plan 07 — AI Coach Relay v2 & Seamless Family Sharing (P2)

Priority: **P2 (Connected ecosystem & collaboration)** · Estimated DB impact: **None or minor additive columns (sync metadata / planned meals)** · Target workflows: `UF-6`

---

## Why This Plan Is Necessary

MyHealth's two cloud-adjacent features—the **Cloudflare MCP AI Relay** and **Firebase Family Sharing**—are thoughtfully engineered and privacy-preserving, but both currently stop just short of feeling effortless and holistic:

1. **The AI Coach only sees half the athlete**: In `relay/src/mcp.ts`, Claude/ChatGPT can design strength workouts down to the exact barbell plate, yet has **zero visibility into Nutrition** (no targets, no logged meals, no templates, no water), cannot prescribe **structured interval steps** (`WorkoutStructure`), cannot see **granular sleep, HRV, PRs, VDOT, FTP, HR zone bounds, or muscle load**, and cannot manage goals or calendar events. An athlete asking *"Plan my match week including pre-match carb dinners from my templates"* hits a wall.
2. **AI sync feels manual and opaque**: Sync runs on cold process start and periodic background intervals, **not** when resuming the app after chatting with Claude on the same phone—so the user still has to navigate to `More → AI planning → Sync now`. Undo is all-or-nothing per batch rather than per individual change.
3. **Family Sharing requires constant manual polling**: `shareRepo` never checks for updates in the background or on startup, gives zero indication outside `ShareLibraryScreen` when a partner adds a recipe, cannot share weekly meal plans or family schedules, silently substitutes local barcode matches even if macros differ, lacks optimistic version checks on upload, and leaves orphan Firestore docs on `leave()`.

---

## Scope & Detailed Tasks

### Task 7.1 — AI Relay: Opt-In `NUTRITION` Data Group & Meal-Planning Tools
- **Reasoning**: Turns the MCP connector from a strength/running scheduler into a full nutrition + training coach while keeping strict per-group privacy toggles.
- **Data Group (`domain/ai/AiModels.kt`, `AiSnapshot.kt`, `AiSyncService.kt`)**:
  - Add `AiDataGroup.NUTRITION` (opt-in toggle, off by default, shown in `AiPlanningScreen.kt`).
  - When enabled, include in `AiSnapshot` (budgeted well inside the 1 MB `MAX_SNAPSHOT_BYTES` cap):
    - `nutrition.targets`: daily targets (`day`, `dayType`, `kcal`, `proteinG`, `carbsG`, `fatG`, `fiberG`, `waterMl`) for `[today - 14 .. today + 7]`.
    - `nutrition.intake`: per-day totals + slot breakdown (`kcal`, `P`, `C`, `F`, `waterMl`) for `[today - 14 .. today]`.
    - `nutrition.templates`: active `MealTemplate` summaries (id, name, servings, defaultSlot, per-serving macros, ingredient names).
    - `nutrition.ingredients`: compact top/favorite/recent ingredients list (id, name, basis, kcal/P/C/F) so the AI reuses existing ingredients.
- **MCP Tools (`relay/src/mcp.ts`, `relay/src/rules.ts`, `domain/ai/AiOpPlanner.kt`)**:
  - Read tools:
    - `get_nutrition_status(from?, to?)`: targets vs logged intake, water, averages, and day types.
    - `list_meal_templates(query?, slot?)` and `list_ingredients(query?)`.
  - Write tools (with full Undo + owner-authority validation on phone):
    - `create_meal_template` / `update_meal_template` (`byAi` only, reusing existing ingredients or creating missing ones via `create_ingredient`).
    - `plan_meals` / `log_meal` (schedules `PLANNED` meals—or logs a meal template/quick-add to a slot on a day—marked with an AI badge and undoable).
- **Tests**:
  - `AiSnapshotBuilderTest` (group off → `"Not shared"`, group on → bounded payload under 1 MB), `AiOpPlannerTest` (create template + plan meals + undo restores clean state), `relay/test/relay.test.ts` (vitest MCP tool validation & isolation).

### Task 7.2 — AI Relay: Richer Training Context & Structured Intervals
- **Reasoning**: Gives the AI the same physiological signals MyHealth's built-in suggester uses (HR zones, VDOT/PRs, FTP, muscle load, sleep/HRV, wellness/disruptions) and lets it write real structured interval sessions instead of free-text descriptions.
- **Snapshot Enhancements (`AiSnapshot.kt`, `AiSyncService.kt`)**:
  - `BODY` group: actually include resolved **HR zone bounds + LTHR** (already promised by `AiModels.kt:14`!), **FTP watts**, **per-night sleep duration/stages** (last 14 nights), **HRV & Resting HR trend**, and active **daily wellness / disruption status** (from Plan 05).
  - `LOAD` group: include **16-group Muscle Load state**, **Running PRs & VDOT**, **Ride Bests**, and **RPE / HR zone split** on `AiActivityDto` (last 28 days).
  - `BASICS` group: export full `AiGoalDto` targets (including weight, FTP, consistency, strength lift exercise/load—not just `distanceKm`/`timeSec`).
- **MCP Write Enhancements (`relay/src/mcp.ts`, `relay/src/types.ts`, `AiOpPlanner.kt`)**:
  - Add optional `structure` (`WorkoutStructure`: warmup, repeat blocks with work/recovery duration or distance & zone/pace/power target, cooldown) to `schedule_sessions` and `update_session` so AI-planned intervals render identically to native structured workouts.
  - Add `supersetGroup` support on `create_workout` / `update_workout` (matching Plan 04).
  - Add optional `create_calendar_event` / `update_goal` tools (strictly undoable, never touching imported device-calendar events).
- **Tests**:
  - `AiRelayFixture` regenerated + `relay` vitest suite + `AiOpPlannerTest` for `structure` validation & round-trip.

### Task 7.3 — Foreground-Resume AI Sync, Arrival Alerts & Per-Change Undo
- **Reasoning**: Removes the awkward "open Claude → plan week → open MyHealth → dig into More → AI planning → tap Sync now" dance.
- **Changes**:
  - **Foreground-resume sync**: Trigger debounced `aiPlanning.syncIfConnected()` (e.g., if `> 2 minutes` since last sync) on Android `ProcessLifecycleOwner` / `MainActivity.onResume` and iOS `sceneDidBecomeActive` (`MainViewController.kt`).
  - **Post-edit snapshot push**: After finishing a workout, editing weights/equipment, or modifying the calendar, schedule a debounced background snapshot push (e.g. 60 s debounce, network-available constraint) so Claude always sees fresh data.
  - **Arrival notification & Today banner**: When a background/resume sync applies `>= 1` AI changes, show a dismissible banner on `TodayScreen` / `TrainingScreen` (`"AI coach updated 3 sessions · Review / Undo"`) and an optional local notification (Plan 08).
  - **Per-change Undo**: Allow undoing a single `AiChange` row in `AiPlanningScreen.kt` (dependency-checked: e.g., can't undo a workout while a session still references it, or offer cascading undo) in addition to whole-batch Undo.
- **Tests**:
  - `AiSyncServiceTest`: per-change undo restores only that entity and reports clean error if depended on; debounce prevents redundant relay calls.

### Task 7.4 — Family Sharing: Background Refresh, Richer Sharing & Safety Guards
- **Reasoning**: Makes sharing recipes and workouts between partners/family genuinely effortless and prevents subtle data-integrity surprises.
- **Changes**:
  - **Automatic refresh + badge**: Run a lightweight metadata-only refresh on app start (and periodic background sync, debounced every ≥ 6 h) to update local `updatableCount` and `changedCount` caches → display a badge on `More → Family sharing` (Plan 02). Add an opt-in switch *"Auto-upload edits to my shared items"*.
  - **Safe conflict & barcode handling**:
    - Include `expectedVersion` (or `updatedAtMillis` precondition) on Firestore `putItem` writes so two devices sharing the same restored UID cannot silently clobber each other; surface a clear `"Updated on another device — Refresh first"` prompt.
    - When importing a shared meal whose ingredient barcode matches a local ingredient with `> 10%` calorie or macro divergence, show a quick conflict dialog (`"Use my local version"` vs `"Import Anna's version as separate"`) instead of silently substituting.
    - On `leave()`, best-effort delete the member's own membership doc (and offer *"Keep my shared items in the library"* vs *"Remove my shared items"*).
  - **Expanded sharing scope (Phase 2 of Family Sharing)**:
    - Support sharing **Planned Meals / Weekly Dinner Plan** (`ShareKind.MEAL_PLAN`: a named multi-day recipe schedule that another family member can import straight into their diary/shopping list) and optional **Family Calendar Events** (matches, shared races, family trips).
    - For forked items (`"Based on X by Anna"`), show a subtle `"Author updated original"` badge when upstream changes, letting the user inspect the diff without auto-overwriting their fork.
- **Tests**:
  - `SharePlannerTest`: barcode macro-divergence detection, optimistic version conflict handling, upstream-update detection on forks, `MEAL_PLAN` payload round-trip.

---

## Verification Plan
- `bash tools/verify.sh` green + `cd relay && npm test && npx tsc --noEmit` green.
- End-to-end verification against `tools/relay-dev.sh` + `tools/firestore-emu.sh`:
  1. Enable `NUTRITION` group → MCP `get_nutrition_status` returns targets/intake; `create_meal_template` + `plan_meals` syncs automatically on app resume → Today banner shows applied changes → undo a single change.
  2. Schedule an interval run via MCP with `structure` → renders full warmup/repeats/cooldown steps on `SessionScreen`.
  3. Family member edits a recipe → reopen app → `More → Family sharing` shows `"1 update available"` automatically; barcode macro mismatch prompts user instead of silently substituting.
