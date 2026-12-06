# Plan 02 — Today Command Center & Grouped Navigation (P1)

Priority: **P1 (High-impact UX)** · Estimated DB impact: **None (schema v16)** · Target workflows: `UF-1`

---

## Why This Plan Is Necessary

`TodayScreen` is the screen the user opens **most often**, yet right now it behaves like a passive read-only status sheet with two glaring blind spots:
1. **Context blindness on key days**: On a match day or race day, `TodayScreen` shows your carb-loaded nutrition target and a modified training plan, **without ever showing the match or race itself**—because `TodayViewModel` does not observe today's calendar events.
2. **Wasted data & extra taps**: `TodayUiState` already fetches `DailyHealthSummary` (steps, active calories, resting HR), but throws it away on render. Meanwhile, the four most common morning/daytime micro-actions (`+250 ml water`, `+ Log food`, `+ Log weight`, `Start workout`) all require navigating away to another tab or deep inside `More`.
3. **Unscalable `MoreScreen`**: As features grew from 11 to 20 destinations (Body, Sleep, Cycle, Running PRs, Bike, Zones, Workouts, Exercises, Load, Ingredients, Templates, Goals, Import, Family Sharing, AI Planning, Backup, Settings, Integrations, Calendar Import, Activities), the flat, icon-less list became hard to scan and hides whether AI Planning or Family Sharing has pending updates.

Turning `Today` into an actionable daily hub and organizing `More` into clear sections drastically reduces daily tap count without adding any cognitive clutter.

---

## Scope & Detailed Tasks

### Task 2.1 — Surface Today's Calendar Events on `TodayScreen`
- **Reasoning**: A match, team training, race, or blocked day is the anchor of an athlete's day; seeing it alongside Today's planned session explains *why* the plan and nutrition targets look the way they do.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/ui/today/TodayViewModel.kt` & `TodayUiState.kt`:
    - Observe `calendarRepo.observeDay(today)` (or `observeRange(today, today)` for events) and expose `todayEvents: List<EventOccurrence>` in `TodayUiState`.
  - `shared/src/commonMain/kotlin/com/myhealth/ui/today/TodayPlanCard.kt` (or new `TodayScheduleCard.kt`):
    - Render today's fixed events at the top of the **"Today's schedule"** (formerly "Today's plan") card with time (or `"All day"`), `EventType` chip, key-event badge, and linked-activity checkmark. Tapping an event opens `EventEditRoute` or `DayDetailRoute(today)`.
    - If there is an upcoming key event within the next 48 hours (e.g., match tomorrow), show a compact one-line countdown banner (`"Tomorrow 15:00 · Soccer match (Pre-match fueling)"`).
- **Tests**:
  - `TodayUiStateTest`: verifies today's events appear ahead of planned sessions and tomorrow's key event triggers the countdown hint.

### Task 2.2 — Quick-Action Strip & Daily Activity/Hydration Summary on `TodayScreen`
- **Reasoning**: Cuts the 4 most frequent micro-interactions from 3–4 taps down to 1 tap, and renders the `DailyHealthSummary` data already loaded in `TodayViewModel`.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/ui/today/TodayScreen.kt` & `TodayViewModel.kt`:
    - Add a compact horizontal **Quick Actions** row (scrollable `LazyRow` of `AssistChip` / tonal buttons) directly beneath the Sync banner:
      - `+250 ml` (calls `nutritionRepo.logWater(today, 250)` with instant snackbar + Undo)
      - `+ Food` (opens `AddFoodRoute(today, defaultSlotForCurrentTime())`—e.g., `<10:30` Breakfast, `10:30–14:30` Lunch, `14:30–17:30` Afternoon snack, `17:30–21:00` Dinner, else Evening snack)
      - `+ Weight` (opens lightweight inline `LogWeightDialog` right on Today)
      - `Start workout` (if a planned strength/mobility session exists today, jumps straight into `PlannedSessionRoute(id)`; otherwise opens `WorkoutsRoute`)
    - Add a compact **Daily Vitals & Activity** card rendering `state.healthSummary` + today's `waterMl`:
      - Steps (formatted e.g. `8,420`), Active kcal, Water (`1.5 / 2.8 l` with mini bar), and Resting HR (when present). Hide any metric that is null rather than showing dashes.
    - Observe `nutritionRepo.observeWater(today)` in `TodayViewModel` so Today's nutrition/vitals card reflects live water intake immediately.
- **Tests**:
  - `TodayUiStateTest`: `defaultSlotForMinuteOfDay` boundary tests; vitals tile visibility when partial metrics are null; `+250 ml` water action updates state.

### Task 2.3 — Structured, Status-Aware `MoreScreen`
- **Reasoning**: Improves discoverability and gives glanceable health/sync awareness across all 20 secondary screens.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/ui/more/MoreScreen.kt` & `MoreViewModel.kt`:
    - Replace the flat list with 6 grouped sections with Material 3 section headers and leading icons:
      1. **Training & Performance**: Activities, Goals, Strength workouts, Exercises, Running PRs, Bike & power, Zones & paces, Load & Recovery
      2. **Health & Body**: Body & Health, Sleep, Cycle *(when enabled)*
      3. **Nutrition Library**: Ingredients, Meal templates
      4. **Connected & Sharing**: AI planning, Family sharing, Calendar import, Integrations (Health Connect / Apple Health)
      5. **Data & App**: Import files, Backup & restore, Settings
    - Enrich `MoreViewModel` to observe lightweight status summaries for the **Connected & Sharing** group:
      - Integrations: `"Synced today 08:15"` or `"Needs permission"` (error tint)
      - AI planning: `"Connected · Paired"` or `"Not connected"`
      - Family sharing: `"Connected · N updates"` (if cached) or `"Not connected"`
      - Calendar import: `"N calendars active"`
- **Tests**:
  - `MoreEntriesTest`: verifies every non-bottom-bar route is present exactly once across sections and `CycleRoute` visibility still follows `cycleTrackingEnabled`.

---

## Verification Plan
- `bash tools/verify.sh` green.
- Visual check (Android emulator + iOS simulator): Today fits Quick Actions + Schedule + Nutrition cleanly above the fold on 6.1" screens without cramped cards or clipped text at large font scale (`X8`).
- `MoreScreen` renders all sections cleanly in light and dark themes.
