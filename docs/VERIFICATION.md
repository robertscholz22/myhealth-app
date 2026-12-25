# Runtime verification log (emulator myhealth_api35, Android 15)

Build under test is recorded per session. Findings are triaged as BUG (must fix), POLISH (nice to fix), NOTE (informational).

## Session 1 — 2026-09-12 (build after P6.1–P6.4, tests 554)

| Step | Result | Evidence |
|---|---|---|
| Install + first launch → Onboarding step 1 | PASS | screenshots/01_first_launch.png |
| Onboarding step 1 validation blocks Next without birth date | PASS | 02_onboarding_step2.png (stayed on step 1) |
| Date picker text-input mode, birth date accepted | PASS | 02_datepicker_input.png |
| Onboarding steps 2–3, Finish → Today | PASS | 03_step2_filled.png, 04_step3_filled.png, 05_today_first.png |
| Today: nutrition target computed (2320 kcal / 120 P / 265 C / 85 F for 76 kg, 180 cm, light active, maintain) | PASS (matches Mifflin: BMR 1720 × 1.35) | 05_today_first.png |
| Bottom tabs Calendar / Nutrition / Training / More | PASS (Training = placeholder until P6.6) | 06_tab_*.png |
| Nutrition diary: target header, water target 2.7 l, empty state | PASS | 06_tab_Nutrition.png |
| More → Integrations / Settings / Body / Goals / Ingredients / Meal Templates / Activities / Load & Recovery / Running PRs | PASS, no crashes | 07_more_*.png |
| Integrations: Health Connect "Available", all permissions granted | PASS (granted by `install -g`; real grant sheet retested later) | 07_more_Integrations.png |
| Green theme applied (light) | PASS | all screenshots |

Findings:
- POLISH-1: Ingredient editor shows validation warnings ("Fewer than 3 nutrient fields…", "No energy value…") on a completely empty new form. Show warnings only once any nutrient field has been touched.
- NOTE-1: uiautomator does not expose Compose text-field placeholders (e.g. "Birth date"); automation taps by coordinates there. Not a user-facing issue.
- BUG-1 (backend, Health Connect): with zero records in Health Connect, `aggregateGroupByPeriod(TotalCaloriesBurnedRecord.ENERGY_TOTAL)` still returns ~1564.5 kcal per day (the platform synthesises a basal-metabolic baseline). `HcAggregates`/`HcSyncService` stored 30 rows in `daily_health_summary` with `totalEnergyKcal = 1564.5`, source HEALTH_CONNECT, everything else null. `NutritionTargetEngine` then treated yesterday as "measured (Health Connect total)" → TDEE clamped to BMR (1720) → target 2060 with CLAMPED_TO_FLOOR instead of the 2320 estimate. On a phone this would under-feed every day Garmin did not write calories. **Fix:** in the daily aggregate reader, use `AggregationResult.dataOrigins`: when it is empty (or contains only the platform origin) treat every metric of that bucket as absent (null) and do not create a summary row for a day with no real data; keep the ≥ 0.9·BMR plausibility check in the engine as a second guard. Add a fake-reader test: bucket with a value but no data origins → no summary row. Evidence: DB dump session 1, snapshot day 20707.
- BUG-2 (UI/data, Ingredients list): a newly created ingredient does not appear in the Ingredients list (empty query) — only via search. Cause: `IngredientDao.observeRecent` filters `lastUsedAtMillis IS NOT NULL`, and `RoomIngredientRepository.search("")` delegates to it. **Fix:** empty query → all active ingredients ordered by `lastUsedAtMillis DESC NULLS LAST` (SQLite: `ORDER BY lastUsedAtMillis IS NULL, lastUsedAtMillis DESC, name ASC`), keep `observeRecent` (used-only) for the Add-food "Recents" tab. Add a fake-DAO test: never-used ingredient is listed for an empty query. Evidence: 12_after_save.png ("No ingredients yet") vs DB row id 1; 12_search_haf.png finds it.
- NOTE-2: `install -g` on the emulator pre-grants all health permissions, so the in-app "Grant permissions" button never showed; the real grant sheet is tested in a later session with a plain install.
| Ingredient editor: create by hand, decimals (13.5 / 58.7 / 0.02) persisted, edit + re-save | PASS | 09_ingredient_filled.png, DB row id 1 |
- POLISH-2 (UI, insets): `MealTemplateEditScreen` draws its top bar under the status bar (title "New template" overlaps the clock) — missing `Scaffold` content padding / `statusBarsPadding()`. The ingredient editor is correct. Audit every screen with its own top bar (templates list/edit, add-food, scan, OCR review, goal edit, planned-session edit, event edit, day detail, import, backup) and use the same Scaffold pattern as IngredientEditScreen. Evidence: 13_template_filled.png.
| Meal template: create with ingredient picker, quantity 80 g → totals 298 kcal / 11 P / 47 C / 6 F (matches MealMath), save | PASS | 13_template_filled.png, 14_templates_list.png |
- POLISH-3 (wording): the Water card's empty text "Nothing logged yet today." reads as if no meals were logged; change to "No water logged yet today."
| Template "Log now" → diary: meal under Lunch, item 80 g, totals 298/2320 kcal + macro bars updated | PASS | 16_diary_with_meal.png, 16_diary_meals.png |
| Add food: Recents tab lists used ingredient, quantity editor live preview (50 g → 187 kcal / 6.8 P), Add → Breakfast row in diary | PASS | 17_add_food.png, 17_quantity_editor.png, 18_diary_after_add.png |
| Water: +250 / +500 → 0.8 / 2.7 l (rounded from 0.75), entry list with time; header totals 485 kcal | PASS | 19_water.png |
- NOTE-3: water total is shown with one decimal (0.75 l → "0.8 l"); consider showing millilitres below 1 l or two decimals.
- BUG-4 (UI, all dropdowns): `ui/common/DropdownField.kt` puts no `Modifier.menuAnchor(...)` on the `OutlinedTextField` inside `ExposedDropdownMenuBox` and uses `DropdownMenu` instead of `ExposedDropdownMenu`, so tapping only focuses the field and the menu never opens. Affects every enum picker (onboarding sex/activity level, settings, ingredient basis, event type, meal slot, goal type, planned-session sport/type, quantity unit picker if it uses the same component). **Fix:** `modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()` (M3 1.4 API) and `ExposedDropdownMenu(expanded, onDismissRequest)`; then re-test one dropdown on the emulator. Evidence: 21_type_dropdown.png / 21_type_dropdown2.png (focused, no menu).
| Sync now with 45 seeded days: 38 activities (19 runs, 6 matches "Spiel"→SOCCER_MATCH, 6 trainings, 7 strength), HR streams on all, 45 sleep sessions with stages, 23 body rows, resting HR/HRV/SpO2 daily, 5k PR 20:29 + 10k PR, daily_load 29 rows, recovery 73 GOOD on Today | PASS (with BUG-5/6 below) | 24_today_after_sync.png, DB dump |
- BUG-5 (backend, load): after the initial sync only activities within the last 28 days got a TRIMP (24 of 38; `loadMethod` null on the 14 older ones) and `daily_load` starts 28 days back, so CTL warm-up ignores older history. `HealthSyncWorker`/`HcSyncService` trigger `requestLoadRecompute(today)` instead of the earliest ingested day. **Fix:** compute `minAffectedDay` from the ingested/changed records (and from backfill windows) and pass it; `LoadRecomputeService.recompute(fromDay)` must then TRIMP every activity ≥ fromDay − 28 (already does) — verify with a fake test where an activity 40 days old gets a TRIMP after sync.
- BUG-6 → NOTE-4 (resolved, emulator artifact): daily `steps/activeEnergy/floors/distance` were null after the first sync because the seeder had been granted via `adb pm grant`, which does not register it in Health Connect's data-source priority list, so aggregates excluded its data (raw reads still worked). After granting the seeder through the real Health Connect sheet and re-seeding, a second "Sync now" filled 29/30 days of steps, 28 active-kcal, 28 floors, 12 distance. On the phone Garmin Connect is granted through the sheet, so this does not occur; the raw-read fallback from fix batch 1 stays as a robustness measure.
| Clear + re-seed in Health Connect (new record ids) then Sync now: deletions + re-insertions handled, still 38 activities / 38 source records, no duplicates | PASS | DB dump |
| Activity detail (match "Spiel"): duration, calories, avg/max HR, TRIMP 226.2 (HR samples), time-in-zone table, linked-event card, title/notes edit | PASS | 27_activity_detail.png, 27_activity_detail2.png |
| Load & Recovery: ATL 65 / CTL 86 / ACWR 0.76 (Detraining) / TSB, daily TRIMP list, monotony/strain, flags with explanations, 28/90/365 d ranges | PASS | 28_load.png |
| Running PRs: 5 km 20:29, 10 km 56:30, Riegel predictions for all canonical distances, VDOT | PASS | 29_prs.png |
- POLISH-4 (running): Riegel/VDOT source effort = "largest distance ≤ 180 d" per §3.4, so a slow 10 km (56:30, VDOT 34.7) outranks a fast 5 km (20:29, VDOT ≈ 48). Prefer the effort with the highest VDOT among efforts ≥ 3 km.
| Calendar month with synced data; tap day 6 → Day detail shows the match activity (TRIMP 226) and sleep 7h14m with stages | PASS | 30_calendar_with_data.png, 31_day_detail_sep6.png |
| Body & Health: latest weight 76.0 kg (manual), last-90-days list with HC weights 77.4–78.0 kg and body-fat rows | PASS | 32_body.png |
- POLISH-5 (Body list): body-fat-only measurements render as "—, 17.4% fat"; show "Body fat 17.4 %" without the dash when weight is null.
| Calendar month: activity dots on training days, kcal bar + meal dot on today, event dot on tomorrow, today highlighted | PASS | 30_calendar_with_data.png |
| Integrations: per-channel last-sync times, "Start backfill" (365 d) completes → "Backfilled back to 2025-09-12", no errors | PASS | 33_integrations_bottom.png, 33_backfill_running.png |
- BUG-1 evidence 2: after the 365-day backfill `daily_health_summary` holds 366 rows although seeded data covers 45 days — every empty day got a row carrying only the platform's synthetic total-calorie baseline. Fix (a) in batch 1 (empty `dataOrigins` → no row) must also purge/avoid these rows; add a one-off cleanup on next sync: delete summaries whose only non-null value is `totalEnergyKcal` and whose day has no activity/steps/vitals.

## Fix batch 1 — 2026-09-12 (build after fixes, tests 579)

| Item | Status | Change | Evidence |
|---|---|---|---|
| BUG-4 (dropdowns never open) | FIXED | `ui/common/DropdownField.kt`: `Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()` on the `OutlinedTextField` + `ExposedDropdownMenu` instead of `DropdownMenu`. The only other `ExposedDropdownMenuBox` users were `OnboardingScreen`'s sex/NEAT pickers; both now delegate to `DropdownField`, so there is one anchor implementation left in the tree. | `screenshots/fix1_dropdown.png` (Calendar → New event → Type menu open, "Soccer match" selected → header shows it); meal-template "Default slot" menu lists all 9 slots |
| BUG-2 (new ingredient invisible) | FIXED | New `IngredientDao.observeAllActive(limit)` (`ORDER BY lastUsedAtMillis IS NULL, lastUsedAtMillis DESC, name ASC`); `RoomIngredientRepository.search("")` uses it, so the Ingredients list, the Add-food **Search** tab and the template-editor picker all list every active ingredient. `observeRecent` is untouched and still backs Add-food **Recents**. | `RoomIngredientRepositoryTest.search_with_a_blank_query_lists_a_never_used_ingredient`; `screenshots/fix1_ingredients.png` ("Haferflocken" with an empty query) |
| BUG-1 (synthetic basal baseline) | FIXED | `HcAggregates.totalsOf` returns empty totals when `AggregationResult.dataOrigins` is empty; `readDailyTotals` drops days whose five totals are all null (`HcDailyTotals.isAbsent()`), so no `daily_health_summary` row is written for them. | `HcAggregatesTest.bucket_with_a_value_but_no_data_origins_is_treated_as_absent`, `…bucket_with_a_data_origin_keeps_every_metric` |
| BUG-1 evidence 2 (366 rows after backfill) | FIXED | `HealthDao.deleteEmptySummaries()` deletes rows whose only non-null metric is `totalEnergyKcal`; exposed as `HealthRepository.deleteEmptySummaries()` and run once at the end of every `HcSyncService.syncIncremental()` (reported as `SyncSummary.emptyDaysRemoved`). | `HcSyncServiceTest.sync_deletes_daily_rows_that_only_carry_the_synthetic_energy_baseline` |
| BUG-6 → NOTE-4 (aggregates empty for an adb-granted source) | FIXED (robustness) | New `data/healthconnect/HcRawTotals.kt`: per metric, when any day's aggregate is null the raw records (`StepsRecord`, `TotalCaloriesBurnedRecord`, `ActiveCaloriesBurnedRecord`, `DistanceRecord`, `FloorsClimbedRecord`) are read once over the range and summed per local day. Dedup: one origin per day per metric (the one with the most records), and inside it whole-day records (span ≥ 20 h) win over the partial ones, so a source writing both session and day totals is not double counted. A metric the aggregates already cover is never read. | `HcAggregatesTest.raw_fallback_sums_two_step_records_of_the_same_day`, `…keeps_local_days_apart`, `a_whole_day_record_wins_over_the_partial_records_of_the_same_origin`, `only_the_origin_with_the_most_records_of_a_day_is_summed` |
| BUG-5 (old activities without TRIMP) | FIXED | `SyncSummary.minAffectedDay` / `BackfillResult.minAffectedDay` carry the earliest ingested or changed exercise day (first run, incremental changes and every backfill window); `HealthSyncWorker` passes `loadRecomputeDay(outcome, backfillFromDay, today)` to `requestLoadRecompute` instead of always `today`. `LoadRecomputeService.recompute(fromDay)` already widens by 28 days. | `HcSyncServiceTest.first_run_reports_the_oldest_ingested_activity_day_as_min_affected` (activity 40 days old → `today − 40`), `…sync_without_any_activity_reports_no_min_affected_day`; `HealthSyncWorkerTest.load_recompute_starts_at_the_oldest_ingested_activity_day`, `…falls_back_to_today_when_no_activity_was_touched`, `backfill_load_recompute_never_starts_later_than_its_own_start_day` |
| POLISH-1 (warnings on an empty form) | FIXED | `IngredientDraft.hasAnyNutrient()`; `IngredientEditViewModel.warningsFor` returns no warnings until at least one nutrient field carries a value. | `screenshots/fix1_ingredient_no_warnings.png` (new ingredient editor, no warning lines) |
| POLISH-2 (top bars and status-bar insets) | FIXED | Audit result: all 17 screens with their own top bar (templates list/edit, add-food, scan, OCR review, goal edit, planned-session edit, suggestion review, training, event edit, day detail, calendar, activity detail, ingredients list/edit, meal templates, goals, nutrition) already use the `IngredientEditScreen` pattern — `Scaffold(topBar = { TopAppBar(…) }) { innerPadding -> Body(Modifier.fillMaxSize().padding(innerPadding)) }` — and none ignores `innerPadding`. Body, Running PRs, Load, Settings, Integrations, Activities, Today, More have no top bar at all. The real defect was in the shell: `MyHealthNavHost`'s root `Scaffold` padded the `NavHost` with the system-bar insets but never consumed them, so every nested `TopAppBar` applied the status-bar inset a **second** time. Fixed with `Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)`. | `screenshots/fix1_template_insets.png` (title clear of the clock, no double gap), `fix1_template_keyboard.png`, `fix1_dropdown.png`, `fix1_ingredients.png` |
| POLISH-3 (water empty text) | FIXED | `WaterCard`: "No water logged yet today." | code |
| NOTE-3 (water total below 1 l) | FIXED | `waterAmountLabel(ml)` — millilitres under a litre, one decimal from a litre up; used by `waterLabel` and `waterRemainingLabel`. | `screenshots/fix1_water.png` ("750 ml / 2.7 l", "2.0 l left") |

Notes:
- `bash tools/verify.sh` → VERIFY OK, APK 84.6 MB, **579 unit tests**, 0 failures, lint clean.
- NOTE-5 (new, cosmetic): the original POLISH-2 evidence `13_template_filled.png` showed the top bar *overlapping* the clock because the window had panned for the soft keyboard (focused Quantity field far down the page), not because of the inset bug. With the keyboard on a field near the top the bar now stays put (`fix1_template_keyboard.png`). No `windowSoftInputMode` is declared, so Android still picks panning for deeply scrolled fields; switching the activity to `adjustResize` + `imePadding` would need its own pass over every screen and was left out of this batch.

## Session 2 — 2026-09-12 (build after fix batch 1, tests 579)

| Step | Result | Evidence |
|---|---|---|
| Training tab: week board with fixed sessions (synced activities), weekly load bar (Planned/Target/Actual), phase badge "Base", "Generate suggestions" | PASS | 40_training_empty.png |
| Suggestion review: Base phase, target 696 AU, 7 sessions (709 AU) each with rationale lines (phase, budget, recovery 67/100, sport cap), select all / accept / regenerate | PASS | 41_suggestion_review.png |
| Accept selected → Training shows "My plan", Planned 213 AU vs Target 696 vs Actual 505; Day detail 13 Sep lists planned "Strength full 54 min" | PASS | 42_training_after_accept.png |
- POLISH-6 (navigation): re-selecting the "Today" bottom tab restores the tab's saved stack (e.g. Load & Recovery opened from Today's card) instead of showing the dashboard. Make the Today tab pop to `TodayRoute` (no `restoreState` for the home tab, or pop-to-root on reselect) — the other tabs may keep restore semantics.
| Dropdowns after fix: event Type opens (7 options), "Soccer match" selected and saved; Day detail shows "90 min · Soccer Match" | PASS | 45_type_menu.png |
| Adaptive targets: match tomorrow → today's diary shows "Pre match", target 3180 kcal, carbs 500 g (6.5 g/kg), fat 71 g (20 %), protein 135 g (1.8 g/kg); BMR via Katch-McArdle (HC body fat); "Why this target?" explanation lists BMR/TDEE/day type/goal | PASS | 46_diary_prematch.png |
| New event on a past match day (date picker text mode, type Soccer match) → Day detail → "Link activity" sheet proposes the synced "Spiel" activity at 90 % | PASS | 48_link_sheet.png |
| Link accepted: event row shows "Linked to activity", snackbar "Activity linked.", DB `linkedActivityId = 11`, `linkMethod = AUTO_ACCEPTED` | PASS | 49_day6_linked.png |
- POLISH-7 (Day detail): linked-event label reads "Linked to activity #11"; show the activity's title/time (e.g. "Linked: Spiel, 15:00 · 1h 35m") instead of the id.
| Settings "Use wallpaper colours": on → dynamic palette (blue-grey on the emulator), off → green theme again; setting persists | PASS | 50_settings_dynamic_on.png, 51_today_dynamic.png, 52_today_green_again.png |
- BUG-8 (Goals): "Create goal" does nothing for a Race-time goal unless the Distance dropdown is re-selected: `GoalDraft.targetDistanceMeters` defaults to null while the picker displays "5 km", validation adds a DISTANCE error, and `GoalEditScreen` renders errors only for TITLE/TIME/WEIGHT/VALUE — so the failure is silent. **Fix:** initialise the draft with the displayed default (5000 m) whenever type = RACE_TIME (and on type change), render `errors[GoalField.DISTANCE]` under the picker, and show `saveError` prominently. Evidence: 53_goal_filled.png, DB empty until distance re-selected.
| Goal created after selecting distance: "5 km in 19:59 · Current best 20:29 · predicted 27:05 — behind", actions Make primary / Achieved / Abandon | PASS (see POLISH-4: the prediction comes from the slower 10 km effort and contradicts the 20:29 best) | 54_goals_list.png |
| Barcode lookup: enter EAN 3017620422003 → "Look up barcode" → Open Food Facts fills name "Nutella", 539 kcal, 6.3 P / 57.5 C / 30.9 F / 56.3 sugar per 100 g, hint "Filled in from Open Food Facts — check the values." | PASS | 55_barcode_lookup.png |
| Scan screen: camera preview, modes Nutrition label / Barcode, "Capture label" | PASS (opens; capture tested below) | 56_scan_screen.png |
| Capture label with the ML Kit model not yet downloaded → clear message "Text recognition model is still downloading, try again in a moment." + Retry, no crash | PASS | 57_after_capture.png |
- NOTE-6: on the emulator (google_apis image) the unbundled ML Kit text model download via Play Services is slow/uncertain; on the Pixel it downloads once on first use. OCR parsing itself is covered by 34 unit tests over label fixtures; a real-camera OCR run is re-attempted below and on the phone.
- NOTE-6 update: three retries over ~2 min still reported the model downloading → the google_apis emulator image cannot fetch the unbundled ML Kit text model. Plan: add "Scan from photo" (pick an image file → same recognition pipeline) — useful for users too — and verify the OCR path on the emulator with a one-off bundled-model test build against docs/testassets/label_haferflocken_de.png; the phone uses the unbundled model.
| Real Health Connect grant flow for MyHealth (permissions revoked first): Integrations shows ✕ per permission → "Grant permissions" → system sheet "Allow MyHealth to access Health Connect?" → Allow all → Allow → 17 record permissions granted | PASS | 60_integrations_revoked.png, 61_hc_sheet_myhealth.png, 62_integrations_granted.png |
| Health Connect second sheet "Allow additional access" (past data + background) is shown by the same request — the app asks for the history and background permissions correctly | PASS | 63_hc_additional.png |
| After Allow on both sheets: 19/19 health permissions granted (17 record types + history + background) | PASS | 64_integrations_all_granted.png |

## Session 3 — 2026-09-12 (build after P7, tests 620)

| Step | Result | Evidence |
|---|---|---|
| Import screen: pick `run_5k.fit` via the system document picker → "Import finished · 1 parsed · 1 saved · 0 duplicates · 0 errors", history row; DB: RUN_OUTDOOR 5000 m / 1500 s with streams, 2 laps, TRIMP from HR samples, best splits 1 km / 1 mile / 3 km / 5 km (BEST_SPLIT) | PASS | 65_import_screen.png |
| Today's plan card: accepted "Long run · 77 min · 116 AU · Planned" with Done / Plan actions | PASS | 69_after_start.png |
| Today plan card "Done" → session shows "Completed" | PASS | — |
| Running PRs after FIT import: best splits appear (1 km 5:00, 1 mile 8:03, 3 km 15:00 from the 5 km FIT stream) alongside the HC-derived 5 km 20:29 / 10 km 56:30 | PASS | 67_prs_after_fit.png |
| CSV import via the document picker (German-locale Garmin export fixture): "3 parsed · 3 saved · 0 duplicates", rows RUN 10.52 km / CYCLING 30.25 km / STRENGTH, history shows both imports | PASS | 70_csv_import.png |
- NOTE-7: sending a documents-provider URI to the app from the adb shell fails with a SecurityException in the shell (uid 2000 has no grant) — a shell limitation, not an app issue; the share-sheet path is verified on the phone.
| Re-import of the same CSV → "Already imported" (checksum short-circuit), no new rows | PASS | 71_reimport.png |
| Planned-session editor opens from Training "+ Session" (sport, type, intensity, targets, date) | PASS | 72_planned_session_edit.png |
| Manual planned session (Run outdoor / Easy run / Low / 45 min) saved from the editor; weekly Planned AU updates (213 → 151 after the long run moved to Completed and +54 AU easy run) | PASS | 73_training_after_manual.png |
- POLISH-8 (suggestions): the generated week placed "Strength full" on two consecutive days (13/14 Sep) and "Soccer training" on 17/18 Sep; §3.5.3 C11 only spaces STRENGTH_LOWER/HIGH runs/long runs. Add a rule: no identical session type on consecutive days and ≥ 48 h between any two strength sessions. Also: the batch was generated while the 13 Sep event was still an Appointment; after an event's type/date changes, mark the PROPOSED batch stale and show a "Regenerate" hint on Training/Today.
- POLISH-9 (suggestions): `suggestion_batch.status` stays PROPOSED after "Accept selected"; set it to ACCEPTED (or SUPERSEDED) so the review screen and the Today card do not keep offering the same batch.
| Diary item edit: tap quantity "80 g" → dialog (Quantity/Unit) → 100 → Save → row shows "100 g · 373 kcal · 14 g P" (snapshot recomputed, DB kcal 373) | PASS | 76_qty_tap.png, 77_diary_after_edits.png |
| Diary item delete via "Item actions" → Delete: breakfast meal removed, slot shows "Nothing logged.", DB row gone | PASS | 77_diary_after_edits.png |

## Fix batch 2 — 2026-09-12 (build after the fixes + P8.4/P8.5, tests 643)

| Item | Status | Change | Evidence |
|---|---|---|---|
| BUG-8 (race goal could not be created) | FIXED | `GoalDraft.targetDistanceMeters` now defaults to `CanonicalDistances.FIVE_KM` — the value the picker already displayed — and the new `GoalDraft.withType(type)` restores it whenever the type changes back to `RACE_TIME`. `GoalEditScreen` renders `errors[GoalField.DISTANCE]` in the error colour directly under the distance picker, and `saveError`/`loadError` are now `ErrorBanner`s at the top of the form instead of an unstyled line below the fold. | `GoalDraftTest.a_fresh_race_draft_with_a_time_validates_without_touching_the_distance_picker`, `…switching_back_to_a_race_goal_restores_the_default_distance`; emulator: Goals → New goal → title "Sub19 5k", 18/59, **Create goal** → goal saved without ever opening the Distance menu (`screenshots/fix2_goal.png`, `fix2_goal_created.png` shows "5 km in 18:59") |
| POLISH-4 (Riegel/VDOT source effort) | FIXED | `RiegelPredictor.pickSource` now ranks the qualifying efforts (≥ 3 km, ≤ 180 d) by **VDOT** — `maxWithOrNull(compareBy { vdotOf(it) }.thenBy { it.distanceMeters })`, so a tie goes to the longer distance — instead of "largest distance, then fastest time". `RunningPrsViewModel` (predictions + VDOT) and `GoalProgress.predictedSec` (the on-track check) both go through it, so both were fixed by the one change. `pr10` is untouched: `predictSec` still gives 5 k → 10 k = 2501.9 s. | `RiegelPredictorTest.pr13_source_effort_prefers_best_vdot` (20:29 5 km beats 56:30 10 km, and the 10 km prediction drops below 56:00), `…a_stale_effort_is_never_the_source_even_when_it_is_the_best`, `pr10_riegel_5k_to_10k` unchanged; emulator: the 5 km goal now reads "Current best 20:29 · predicted 20:29 — behind" instead of the self-contradicting "predicted 27:05" |
| POLISH-5 (body-fat-only rows) | FIXED | New pure `measurementValueLabel(weightKg, bodyFatPercent)` in `ui/body/BodyUiState.kt`: weight + fat → "78.0 kg, 17.4 % fat", weight only → "78.0 kg", fat only → "Body fat 17.4 %", neither → "—". `BodyScreen.MeasurementRow` delegates to it. | `screenshots/fix2_body.png` — the last-90-days list shows "Body fat 17.4 / 17.5 / 18.0 %" with no leading dash |
| POLISH-7 (linked-event label) | FIXED | New pure `linkedActivityLabel(activityId, activities, zone)` + `shortDuration(seconds)` in `ui/calendar/DayDetailUiState.kt`; `EventsSection`/`eventSubtitle` take the day's `CalendarDay.activities` (already loaded) and resolve the link to title + start time + duration, falling back to `#id` only when the activity is not on that day. | `screenshots/fix2_daydetail.png` — 6 Sep event subtitle reads "Soccer Match · Linked: Spiel, 15:00 · 1h 35m" (was "Linked to activity #11") |
| POLISH-6 (Today tab did not show the dashboard) | FIXED | `navigateToBottomDestination` keeps `popUpTo(TodayRoute) { saveState = true }` and `launchSingleTop`, but uses `restoreState = !isHome` — the Today tab never restores its own saved stack, the other four tabs still do. `MyHealthBottomBar` now also handles a tap on the already-selected tab: `popToBottomRoot(destination)` (`popBackStack(route, inclusive = false)`). ArchitectureTest still green. | emulator: Today → "Recovery" card → Load & Recovery → Calendar → **Today** → dashboard (`screenshots/fix2_today_tab.png`); before the fix the Load screen came back |
| NOTE-6 (Scan from photo) | DONE | `ScanSources` gained `recognizeLabel(uri, cacheDir)` and `scanBarcode(uri)`; `MlKitScanSources` now holds the app `Context` and uses `InputImage.fromFilePath(context, uri)` (EXIF rotation included), with `FrameImages.copyToCache(context, uri, dir)` keeping a copy for the OCR review screen. `ui/` still imports no `com.myhealth.data.*` — the picked `android.net.Uri` crosses the same `di/` seam the `ImageProxy` does. `ScanScreen` offers "From photo" twice (a top-bar `PhotoLibrary` action, always enabled — it needs no permission, so it works even when the camera was denied — and an outlined button next to "Capture label"), in **both** modes. `ScanViewModel.onPhotoPicked(uri)` runs the same pipeline: LABEL → recognise → `NutritionLabelParser` → `DraftStore` → `OcrReviewRoute`; BARCODE → scan → OFF lookup → ingredient editor, with "Enter it manually" on a miss. The model-download message is the existing `ScanMessages.of(MODEL_NOT_READY)` text. | `ScanUiStateTest` (5 cases over the pure `photoStarted/photoCancelled/photoFailed/reviewReady` transitions); emulator: `screenshots/fix2_scan_photo.png` (both actions visible), picker opens, the label PNG is accepted and the pipeline reports **"Text recognition model is still downloading, try again in a moment."** with a Retry (`fix2_scan_model.png`) — i.e. the from-photo path is wired end to end and fails only at ML Kit itself |
| NOTE-6 follow-up | OPEN | Four more attempts over ~2 min, in both LABEL and BARCODE mode, still returned `MODEL_NOT_READY`: the `google_apis` emulator image genuinely cannot fetch either unbundled ML Kit model, exactly as session 2 concluded. OCR parsing stays covered by the 34 label-fixture unit tests; a real recognition run is a **phone-only** check. Cosmetic: in BARCODE mode the shared message still says "Text recognition model", left unchanged so the session-2 evidence string stays stable. | — |
| P8.4 JSON backup (new) | DONE | See `docs/STATUS.md` P8.4. | Emulator: Backup → **Export backup** → picker (Downloads, typed name kept) → SAVE → "1005 rows over 25 tables written", `/sdcard/Download/myhealth-backup-2026-09-12.json` = 1 099 978 B, valid JSON, `schemaVersion 2`, `appVersion 0.1.0`, no settings/credential keys (`fix2_backup_export.png`). Then **Import backup** in **Merge** mode on the same file → "1005 rows … in the file · **0 merged**" (`fix2_backup_import.png`); `run-as com.myhealth sqlite3 databases/myhealth.db` before/after: `activity_session` 42 → 42, `ingredient` 1 → 1, `goal` 2 → 2, `body_measurement` 24 → 24, `meal_log_item` 1 → 1 — no duplicates. |
| P8.5 ingredient FTS (new) | DONE | See `docs/STATUS.md` P8.5. | Installed over the existing v1 database **without clearing app data**: `pragma user_version` 1 → 2, `activity_session` still 42, `sqlite_master` holds `ingredient_fts` + its 4 shadow tables + the 4 `room_fts_content_sync_*` triggers, `select count(*) from ingredient_fts` = 1 and `MATCH 'hafe*'` returns "Haferflocken" (the rebuild worked on pre-existing rows). Logcat shows no migration or SQLite error. In the app: More → Ingredients lists "Haferflocken", and typing "hafe" (≥ 3 chars → the FTS path) still finds it. |

Notes:
- `bash tools/verify.sh` → **VERIFY OK**, APK 86.1 MB, **643 unit tests**, 0 failures, lint clean; `./gradlew :app:compileDebugAndroidTestKotlin` → BUILD SUCCESSFUL.
- NOTE-7 (new, informational): `sync_state` is part of a backup, so a REPLACE restore also restores the Health Connect `changesToken`. On a different device that token is rejected as expired and `HcSyncService` falls back to one full 30-day re-read plus a fresh token (amendment A6), so this is safe — but it is the one row in a backup that is device-specific.

## Session 4 — 2026-09-12 (bundled-ML-Kit test build of the fix-batch-2 tree, on the emulator)

| Step | Result | Evidence |
|---|---|---|
| Scan → "From photo" → Android photo picker → label_haferflocken_de.png → ML Kit text recognition → parser → "Check the scan": Calories 373, Fat 7.0, saturates 1.2, Carbs 58.7, sugars 1.1, Fibre 10.0, Protein 13.5, "Values are per 100 g", per-serving column detected (toggle offered), one field flagged "check this value" | PASS | 82_ocr_review.png, 83_ocr_review_values.png |
| Accept → Ingredient editor prefilled with the recognised values (name left for the user) | PASS | 84_editor_prefilled.png |
- NOTE-8: this run used a one-off build with the bundled `com.google.mlkit:text-recognition` model because the emulator cannot download the unbundled model; the shipped build uses the unbundled Play-Services model (same API), which downloads once on the Pixel. Camera capture on the phone follows the same code path as "From photo".

## Charts — 2026-09-12 (P8.2 + P8.3, build after the chart layer, tests 684)

`bash tools/verify.sh` → **VERIFY OK**, APK 86.1 MB, **684 unit tests**, 0 failures, lint clean.
Installed with `bash tools/emu.sh install` over the existing `emulator-5554` data (no clear, no
reboot) and driven through the UI; every chart below is drawn with Compose `Canvas` only
(amendment A2 — no chart library) and takes all of its colours from `MaterialTheme.colorScheme`.

| Screen | What the screenshot shows | Status | Evidence |
|---|---|---|---|
| Body & Health | 30/90/365 d selector (90 d); **Weight** card with the weight line, the dashed 7-day average and the legend — y ticks 76.0…80.0, x "15 Jun / 29 Jul / 12 Sep"; **Body fat** line 17.0–19.0 % | PASS | `p8_body_chart.png` |
| Body & Health (scrolled) | **Resting heart rate** line 50–60 bpm over the same 90-day x domain; **Sleep (last 14 nights)** bars with per-bar value labels (7.1 … 8.3 h, ≤ 14 bars so the labels are drawn) and `30/8 · 5/9 · 12/9` x labels; the range-aware "Last 90 days" list below | PASS | `p8_body_chart_2.png` |
| Load & Recovery | **Acute vs chronic load**: ATL (primary) and CTL (tertiary) lines with the legend, ticks 50/100/150 AU; the ATL/CTL/ACWR/TSB tiles above are unchanged | PASS | `p8_load_chart.png` |
| Load & Recovery (scrolled) | **ACWR** with the §3.2.3 zones shaded — 0.8–1.3 green tint, 1.3–1.5 amber (the > 1.5 error band is off-scale because the data tops out at 1.4); **Daily TRIMP** 28 bars (no value labels above 14 bars, today highlighted); **Recovery score** line 60–100 | PASS | `p8_load_chart_2.png` |
| Activity detail (run "Lauf", 12.36 km) | **Heart rate over time** 120–180 bpm against elapsed minutes (`0:00 / 34:00 / 68:00`); the existing HR min/avg/max + time-in-zone table is untouched below it | PASS | `p8_activity_chart.png` |
| Activity detail (scrolled) | **Pace over time** on an inverted axis — 5:00 at the top, 6:20 at the bottom, so a faster kilometre sits higher | PASS | `p8_activity_chart_2.png` |
| Running PRs | **PR progression**: one line per canonical distance with ≥ 2 efforts (here 5 km: 25:00 → 20:29 → 20:43), y labels formatted as race times, x as months, legend forced on so the single distance is named | PASS | `p8_prs_chart.png` |

Fixes made while reviewing the screenshots:

- Body weight/body-fat lines were a dot cloud: both quantities are *sampled* irregularly, so a day
  without a reading is "not weighed", not "nothing happened". The daily grid is still used to
  compute the 7-day average, then `dropGaps()` joins the sampled points. Sensor streams (HR, pace)
  keep the gap semantics.
- A Health Connect run rendered "Speed over time" instead of pace: HC exercise sessions carry
  `speedMps` but no cumulative distance stream, so `paceSeriesFromSpeed` was added as the fallback
  (FIT imports still use the distance channel).
- The single-series PR chart had no legend and the title does not name the distance →
  `LineChartCard(alwaysShowLegend = true)`.

Notes:

- NOTE-9: PLAN P8.3 says "ATL/CTL lines with ACWR zone shading". ATL/CTL are in AU (50–150 here)
  and ACWR is a ratio around 1.0, so shading ACWR zones on the AU axis would be meaningless; the
  zones are shaded on their own ACWR chart instead and ATL/CTL get a plain two-series chart.
- NOTE-10: PR progression plots absolute finishing time, as the plan specifies. With efforts at
  very different distances (1 km and a marathon) the short-distance line would flatten against the
  bottom of the axis; a per-distance y axis or a pace axis would be the fix if that ever happens.
- Navigation note for future runtime checks: the More tab remembers its own back stack, so tapping
  "More" while already on a More sub-screen does nothing. Press Back once to return to the More hub
  (this is safe — Body/Load/PRs are nested destinations, not the app root).

## Polish batch — 2026-09-12 (P8.1 + P8.6 + P8.7 + POLISH-8 + POLISH-9)

`bash tools/verify.sh` → **VERIFY OK**: **691 unit tests**, 0 failures, lint clean with
`HardcodedText` as an **error**, and `:app:assembleRelease` now part of the script.

| Artifact | Size |
|---|---|
| Debug APK (unminified) | **87.2 MB** (91,440,511 bytes) |
| Release APK (R8 + `shrinkResources`) | **13.9 MB** (14,569,988 bytes) — **6.3× smaller**, well under the ≤ 40 MB budget of §6.6 |

### POLISH-8 — `C13` and the staleness hint

- `Constraints.C13` (`domain/engine/suggest/Constraints.kt`): no identical `SessionType` on two
  adjacent grid days, and ≥ 48 h between any two `STRENGTH_*` sessions (the three variants are
  spaced as one family, so `STRENGTH_UPPER` the day after `STRENGTH_FULL` is now rejected). Both
  halves look at **every** grid item, fixed or suggested, so a soccer training already on the
  calendar blocks a suggested one the next day — the exact 13/14 and 17/18 Sep case from session 3.
  `MOBILITY` is exempt from the same-type half, because post-pass 7c deliberately puts one on every
  rest day (`sug18`).
- Tests `c13_no_same_session_type_on_consecutive_days` and `c13b_strength_sessions_48h_apart` in
  `ConstraintsTest`. **No `sug01…sug20` fixture needed changing** — C13 only removes candidates the
  greedy loop could have chosen, and every named case still asserts the same outcome.
- Staleness: `SuggestionRepository` gained `markProposedStale()` / `observeStale()`.
  `RoomCalendarRepository` takes an `onPlanChanged: suspend () -> Unit` hook, fired from
  `upsertEvent` / `deleteEvent` / `upsertOverride` / `deleteOverride`; `AppGraph` wires it to
  `suggestionRepo.markProposedStale()`. The flag is `AppSettings.suggestionsStale` in DataStore —
  **no schema change**, as the brief requires — and `observeStale()` only reports `true` while the
  latest batch is still `PROPOSED`. `generate()` and a completed review clear it.
- Tests: `RoomCalendarRepositoryTest.every_event_write_notifies_the_plan_changed_hook`,
  `RoomSuggestionRepositoryTest.a_calendar_change_marks_an_open_proposed_batch_stale_until_it_is_regenerated`
  and `…marking_stale_does_nothing_when_no_batch_is_awaiting_review`.

### POLISH-9 — the batch closes when the review is saved

`RoomSuggestionRepository.closeBatches()` runs after `accept`/`reject`: a batch with at least one
`ACCEPTED` session becomes `ACCEPTED`, one whose sessions are all `REJECTED` becomes `REJECTED`, and
a partly-reviewed batch (still holding `PROPOSED` rows) is left alone so the rest can be reviewed.
`observeLatestBatch()` still returns the row — the Training phase badge reads it — but
`SuggestionReviewViewModel` and `TodayViewModel` now only propose from a `PROPOSED` batch. Tests:
`a_partly_reviewed_batch_stays_proposed_until_every_session_is_decided`,
`a_batch_whose_sessions_are_all_rejected_becomes_rejected`, and the extended
`accept_copies_suggestions_into_planned_sessions_and_creates_the_default_plan`.

### Release smoke test (R8 build on `emulator-5554`, existing data kept)

`adb install -r -g app/build/outputs/apk/release/app-release.apk` over the debug install (same debug
signature ⇒ no data loss, no `pm clear`, no reboot).

| Step | Result | Evidence |
|---|---|---|
| Launch → Today: nutrition card, plan card, recovery 70/100, "Last synced 19:38" | PASS | `screenshots/rel_today.png` |
| Calendar (month grid), Nutrition (diary with meals + water 750 ml / 3.2 l), Training (week board, 7–13 Sep, 505/696 AU) | PASS | — |
| More → Activities (6 rows, source badges) → activity "Lauf" detail: 12.36 km, HR/pace charts, laps | PASS | `screenshots/rel_activity.png` |
| More → Ingredients, Import (history with 2 records), Backup, Integrations (all HC permissions listed) | PASS | — |
| Integrations → **Sync now**: `HealthSyncWorker` → SUCCESS, `LoadRecomputeWorker` → SUCCESS, every channel timestamp advanced to 21:51 | PASS | logcat `WM-WorkerWrapper` |
| Training → Generate suggestions → review (6 sessions, 395 AU, "In season · target 600 AU") | PASS | `screenshots/rel_suggestions.png` |
| **C13 in the field**: the generated week places Soccer training on Wed **and Fri** with a mobility day between them — previously two in a row | PASS | `rel_suggestions.png` |
| **POLISH-8 in the field**: creating a calendar event under the open batch → "Calendar changed — regenerate" on both Training and the Today card; "Regenerate" reruns the suggester and clears it | PASS | `screenshots/rel_today_stale.png`, `rel_training_stale.png` |
| **POLISH-9 in the field**: "Accept selected" → the Today card stops offering the batch and shows the accepted sessions instead, while the Training phase badge still reads "In season" | PASS | — |
| `adb logcat -d \| grep -E "FATAL\|AndroidRuntime"` after the whole walkthrough | **clean** — 0 `FATAL`, no `ClassNotFoundException` / `NoSuchMethodException` / serialization errors | — |

No keep rule had to be added after the fact: `app/proguard-rules.pro` was written up front for
kotlinx-serialization (`@Serializable` classes + `$$serializer` + `Companion.serializer()`), Room
(`*_Impl`, entities, converters), the type-safe navigation routes, DataStore's protobuf,
`ListenableWorker` subclasses, Health Connect, ML Kit / Play Services, CameraX, `com.garmin.fit.**`
and OkHttp. The debug APK was reinstalled afterwards (`bash tools/emu.sh install`).

### P8.1 — string extraction

`res/values/strings.xml` went from **43** to **778** `<string>` entries; `HardcodedText` is now
`error` in `app/lint.xml` and `lintDebug` is clean. ViewModel/UiState text that used to be a `String`
now travels as `com.myhealth.ui.common.UiMessage` (`@StringRes` + args) and is resolved in the
composable, so `domain/` stays Android-free and no ViewModel holds a `Context`.

**Deliberately left as literals (68 strings, listed in the run's `skipped_*.txt` notes):** the pure,
non-`@Composable` label helpers that unit tests assert verbatim — `goalTypeLabel`/`goalStatusLabel`/
`goalHeadline` (`GoalDraftTest`), `permissionLabel`/`syncChannelLabel` (`IntegrationsUiStateTest`),
`flagExplanation`/`recoveryBandLabel` (`LoadUiStateTest`), `distanceLabel` (`RunningPrsUiStateTest`),
`validatePlannedSession` (`PlannedSessionDraftTest`), `validateTemplate` (`MealTemplateDraftTest`),
`OcrReviewUiState.basisNote` (`OcrReviewUiStateTest`), the `targetProgressRows` macro labels and
`formatSleepDuration` (`DayDetailUiStateTest`), and the number-glued unit suffixes (`" min"`,
`" AU"`, `" g"`) and `" · "` separators inside those same helpers. Moving them would mean rewriting
the §3/§4 named tests that pin their exact output, which R8 (rule R8 of §0.1) forbids doing
casually. They are single-language English constants in an English-only app, so nothing is lost
today; a follow-up could convert them together with their tests.

### P8.6 — visual polish

- New `ui/common/Dimens.kt` (`SCREEN_PADDING` 16 dp, `CARD_CORNER_RADIUS` 12 dp) and
  `ui/common/LoadingBox.kt`; every screen root list now uses `PaddingValues(SCREEN_PADDING)` and
  every card surface `RoundedCornerShape(CARD_CORNER_RADIUS)`.
- `PullToRefreshBox` (M3 1.4) on **Today** and **Activities**, both triggering `syncNow()`; the
  spinner is driven by the real `SyncScheduler.observeState()`, and Activities gained a retryable
  `ErrorBanner` for a failed sync plus a `LoadingBox` for its first load.
- Body & Health's history list gained the standard icon + title + message + action empty state
  (`EmptyState`), and its "Last N days" header/empty text now follows the 30/90/365-day selector
  instead of being hard-coded to 90.
- Launcher icon: the P0 flat square is replaced by a diagonal green gradient background, a white
  heart carrying a pulse trace with a leaf on its top-right lobe (`ic_launcher_foreground.xml`), and
  a dedicated `ic_launcher_monochrome.xml` (heart + pulse as one `evenOdd` path) for themed icons.
  All vector, no external assets.
- `TodayScreen.kt` (415 lines) and `ActivityDetailScreen.kt` (402) were split by moving their
  `@Preview`s into `TodayScreenPreviews.kt` / `ActivityDetailPreviews.kt`, back inside R10's budget.

Notes:

- NOTE-11: lint now reports 21 `PluralsCandidate` warnings against the new strings (e.g. "%1$d
  logged"). English-only app, so they stay warnings; converting them to `<plurals>` is a tidy-up for
  whenever a second language appears.
- NOTE-12: P8.8 (Glance home-screen widget) is **skipped** — it is the one task PLAN §5 marks
  optional, and Glance would need a dependency addition that R4/R5 forbid outside a task that lists it.

## Session 5 — 2026-09-12 (final debug build e461e57, tests 691)

| Step | Result | Evidence |
|---|---|---|
| Regression pass: Today (plan card with completed + planned sessions, recovery 70, targets), Training (phase "In season" now that the match event is typed, planned/target/actual bar), Nutrition diary, Ingredients (empty query lists the ingredient — BUG-2 fixed), Body charts; no crashes in logcat | PASS | 90_final_*.png |

## Instrumented tests (PLAN P10.2)

`JAVA_HOME=~/jdk/current ANDROID_HOME=~/android-sdk ./gradlew :app:connectedDebugAndroidTest`
on `emulator-5554` (Android 15, `myhealth_api35`): **10/10 pass** —
`MyHealthDatabaseTest` (4), `BottomNavTest`, `CalendarEventTest`, `IngredientTest`,
`MealTemplateAndDiaryTest`, `OnboardingFlowTest`, `SettingsPersistenceTest`. Two consecutive full
runs were both 10/10 green (no flakiness observed); no test was `@Ignore`d.

Starting state was 6/10 (the same 4 UI tests failing); all 4 failures were test-code bugs, not
product bugs, and were fixed without touching production code except reading the two pre-existing
`Modifier.testTag("settings_dynamic_color_switch")` uses already in `SettingsSections.kt` — no new
`testTag` was added anywhere.

- **`IngredientTest`** ("Calories" not found) and **`MealTemplateAndDiaryTest`** ("Save template"
  not found): both screens' energy/macro fields and the Save button sit in `item {}`s below the
  fold of a `LazyColumn`. A `LazyColumn` only composes items near the viewport, so a plain
  `performScrollTo()` fails outright (there is no node yet to scroll to) — fixed with
  `onNode(hasScrollAction()).performScrollToNode(hasText(label))`, which scrolls the list by index
  until the target composes, then acts on it. `MealTemplateAndDiaryTest` additionally needed
  `Espresso.closeSoftKeyboard()` after the quantity-field edit so the keyboard did not intercept
  the Save click.
- **`OnboardingFlowTest`** ("found 2 nodes that satisfy SetText"): `onNode(hasSetTextAction())`
  matched both the read-only birth-date `OutlinedTextField` (which still carries a SetText
  semantics action despite `readOnly = true`) and the `DatePickerDialog`'s real text-input field.
  Scoped the matcher to `hasSetTextAction() and hasAnyAncestor(isDialog())`.
- **`SettingsPersistenceTest`** (10 s `waitUntil` timeout): a `printToLog` semantics-tree dump
  showed two separate issues. First, the same below-the-fold problem — `ProfileSection` (the
  Settings `LazyColumn`'s first item) is by itself taller than the viewport, so
  `AppPreferencesSection` (item 2, holding the "Use wallpaper colours" switch) never composes from
  a plain `waitUntilTextExists` on its label; fixed with the same `performScrollToNode` pattern,
  scrolling to the switch's existing test tag. Second, the dump showed that after
  `scenario.recreate()` (which restores the NavController's saved back stack straight back onto
  Settings, not Today), re-tapping the bottom-nav "More" tab is a **dead click**: Settings is
  reached from the More list by a plain `navigate()` push, not through the bottom bar's own
  save/restore machinery, and tapping "More" from it left the app on Settings with no navigation
  at all. The fix does not re-navigate after the second `recreate()` — it scrolls and asserts on
  the screen that is already showing.
- **`MealTemplateAndDiaryTest`** (diary total right, but the logged item never found): the new
  template is created with no default slot, so `defaultSlotFor` falls back to `MealSlot.LUNCH`;
  the diary's `LazyColumn` renders "Breakfast" first, so the logged item row is further down the
  list than the fold — same `performScrollToNode` fix, applied to the diary screen.

## Scope decision — P9 (direct Garmin Connect client)

Not built, deliberately. Garmin offers no personal API; the only route is the reverse-engineered SSO flow used by community Python libraries, which Garmin broke in March 2026 and can break again at any time, and which requires storing the Garmin password on the device. Everything the owner asked for (activities, HR, sleep, steps, calories, weight, body fat, HRV, VO2max) arrives through Health Connect, which is the supported path. The isolation seam (`GarminMetricsProvider`, PLAN P9.1) remains available should Garmin's Body Battery / stress / training readiness ever be wanted; it would be a self-contained, optional, default-off module.

## Session 6 — 2026-09-13 (P11 cycle tracker, build ef19d44, 734 unit + 12 instrumented tests)

| Step | Result | Evidence |
|---|---|---|
| Onboarding as FEMALE: step 3 shows "Track menstrual cycle" (default on) | PASS | c01_onboarding_step3.png |
| Cycle screen (More → Cycle): empty state → "Log period start" (date picker, default today) → status "Menstrual · Day 1 of ~28 · Next period in 28 days (11 Oct) · Ovulation ~27 Sep · Fertile window 22–28 Sep · default-cycle confidence note", forecast of 6 cycles with period ranges and ovulation dates, history row "13 Sep 2026 · Ongoing", "Period ended" action | PASS | c03_cycle_empty.png, c05_cycle_status.png, c06_cycle_forecast.png |
| Today: "Cycle" card (Menstrual · Day 1 of ~28 · next period) | PASS | c07_today_scrolled.png |
| Calendar: period days 13–17 (red), fertile window 22–24/28 (olive), ovulation window 25–27 (rings), predicted next period 11 Oct (light red) | PASS | c08_calendar_markers.png |
- POLISH-10 (suggestions, new users): right after the first sync (before `daily_load` exists) or for a user with no history, `weeklyTarget = min(ctl·7·factor, max(lastWeek·1.25, 150))` is 0, so the generated week contains only mobility. Use a starter target (150 AU) when CTL < 5 and there is no last-week load, and label it "starter week" in the rationale.
  - FIXED (2026-09-13): `Periodization.isStarterWeek(ctl, lastWeekActual)` (CTL < 5 AU and no load logged last week) now makes `weeklyTarget` return `STARTER_TARGET_AU` = 150 instead of the near-zero `ctl*7*factor` value; ACWR/recovery multipliers still apply afterwards (never raises the budget, only lowers it, per R13). `PeriodizationResult.isStarterWeek` carries the flag to `SuggestionEngine`, which adds a new `Rationale.RULE_STARTER_WEEK` ("Starter week: no training history yet, so this is a gentle first week.") entry to every session `forSession` places and to rest-day `forMobility` fillers. Files: `domain/engine/suggest/{Periodization,Rationale,SuggestionEngine}.kt`. Tests: `PeriodizationTest.per04_starter_target_when_no_history` (old `per04` acwr test renamed to `per07`, `per05`/`per06` unchanged), `SuggestionEngineTest.sug26_starter_week_rationale`; `sug09`–`sug20`/`per01`–`per03` untouched and still green. **Discrepancy**: the task note asked for the STARTER_WEEK text to be "a string resource in the UI layer like the other rule ids", pointing at how `CYCLE_*` ids were wired in `ui/training`/`strings.xml` — but no such wiring exists anywhere in the codebase; every rule id's display text (including all `CYCLE_*` ones) is a literal string built in `domain/engine/suggest/Rationale.kt`, and `ui/common/RationaleList.kt` renders `entry.text` verbatim with no ruleId→string-resource lookup. Implemented STARTER_WEEK the same way as every existing rule id (domain-literal text) rather than inventing a new, one-off UI wiring mechanism; `res/values/strings.xml` and `ui/training/*` were left untouched.
| Cycle-aware suggestions (after sync, CTL 83, target 473 AU, 11 sessions): rationale lines per day — day 1/2 "keeping the intensity moderate for the first two days", day 3–5 "quality work is fine now, rated a little more cautiously", follicular "intervals and strength work are usually best tolerated now", each with "Based on a default 28-day cycle — log your period to improve this" | PASS | c13_review_1.png … c13_review_6.png |
- POLISH-11 (onboarding): the "sessions / week" fields default to 0, so a user who skips them gets sport caps of 0 and the suggester can only propose cross-training/mobility. Default to Run 2 / Strength 2 / Soccer 1 and treat 0 as "no cap" only when all three are 0.
  - FIXED (2026-09-13): `OnboardingDraft.sessionsPerWeek` now defaults to `DEFAULT_SESSIONS_PER_WEEK` (Run 2 / Strength 2 / Soccer 1) instead of all-zero; no `OnboardingViewModel`/`OnboardingScreen` change was needed since both already flow the draft's default through unchanged. `SportPreferences.capsOf` (`domain/engine/suggest/DayPlan.kt`) now returns `emptyMap()` (= no cap on any sport, C10 never fires) when the parsed caps map is non-empty and every value is 0; a single sport left at 0 alongside a non-zero one is still a real, deliberate cap on just that sport. Settings/an explicitly-cleared profile keep whatever the user set (the all-zero case simply means "no caps configured", handled identically for onboarding and settings since both go through the same `capsOf`). Files: `ui/onboarding/OnboardingDraft.kt`, `domain/engine/suggest/DayPlan.kt`. Tests: `ConstraintsTest.c10b_all_zero_caps_means_no_cap`, `OnboardingDraftTest` (new file: `default_draft_has_the_starter_sessions_per_week`, `default_sessions_per_week_encodes_to_non_zero_caps`, `a_user_can_still_choose_all_zero_explicitly`); existing `c10_per_sport_weekly_cap_counts_fixed_sessions` and `sport_preferences_decode_caps_and_long_run_weekday` still green.
  - `bash tools/verify.sh` (both POLISH-10 and POLISH-11 together): `BUILD SUCCESSFUL`, `Unit tests : 740 executed, 0 failures, 0 errors, 0 skipped`, lint clean, `VERIFY OK`, exit 0.
| Settings shows "Track menstrual cycle" switch; Cycle → "Period ended" (date dialog, default today) sets `periodEndDay` on the current entry (DB: start 20709, end 20709) | PASS | c14_settings_cycle_switch.png, c15_period_ended.png |
- POLISH-10 → FIXED: `Periodization` uses a 150 AU starter target when CTL < 5 and the previous week has no load; every suggested session then carries the `STARTER_WEEK` rationale ("Starter week: no training history yet, so this is a gentle first week"). Tests `per04_starter_target_when_no_history`, `sug26_starter_week_rationale`.
- POLISH-11 → FIXED: onboarding defaults Run 2 / Strength 2 / Soccer 1 sessions per week; C10 treats all-zero caps as "no cap" (`c10b_all_zero_caps_means_no_cap`, `OnboardingDraftTest`).

## Session 7 — 2026-09-13 (Pixel 7a, Android 17 / SDK 37, Garmin Connect 5.29)

| Step | Result | Evidence |
|---|---|---|
| Install debug build on the Pixel 7a; first launch shows onboarding, no crash | PASS | (screenshot kept private) |
- NOTE-12 (Garmin → Health Connect on the phone): Garmin Connect 5.29 declares exactly these Health Connect write permissions: ACTIVE_CALORIES_BURNED, BODY_FAT, DISTANCE, ELEVATION_GAINED, EXERCISE, FLOORS_CLIMBED, HEART_RATE, RESTING_HEART_RATE, SLEEP, SPEED, STEPS, TOTAL_CALORIES_BURNED, WEIGHT — and no HRV, VO2max, SpO2 or respiratory rate. None were granted before this session (Health Connect sync not enabled in Garmin Connect yet). Consequence: the recovery score runs on sleep + resting HR + load (HRV component absent, weights renormalise); VO2max stays the app's own VDOT estimate.
| Onboarding completed by the owner; all 19 Health Connect permissions granted through the system sheets during onboarding; dark theme renders with green accents | PASS | (screenshot kept private) |
| Sync now + backfill (to 2023-08-01): the owner's recent activities with HR streams and TRIMP, about a week of daily summaries (total kcal, resting HR, steps), sleep sessions with stages, a recovery score, ACWR flagged INSUFFICIENT_HISTORY | PASS | (screenshot kept private) |
- NOTE-13 (Garmin data depth): Garmin Connect only wrote the last ~7 days into Health Connect after the integration was enabled (nothing older exists in HC despite the 365-day backfill). Older history, PRs and CTL warm-up therefore come from a Garmin export (FIT/CSV/ZIP) via More → Import, as documented in DELIVERY.md.
- BUG-9 (sync status): `sync_state.lastError` ("Health Connect permission denied", from the worker run before permissions were granted) is not cleared by a later successful sync, so Today shows "Sync failed: Health Connect permission denied" although all four channels synced at 13:20. **Fix:** `recordSuccess` clears `lastError`/`lastErrorAtMillis`; Today's banner only shows an error whose timestamp is newer than the last success.
- POLISH-12 (formatting): decimals are locale-formatted in some places (a decimal comma on a German phone) and dot-formatted in others (ratios, kg values); pick one convention (locale-aware everywhere).
  - FIXED (2026-09-13): added `ui/common/Numbers.kt` — `fmtDecimal`/`fmtInt`/`fmtKg`/`fmtKm`/`fmtPercent` built on `NumberFormat`/`DecimalFormat` for `Locale.getDefault()`, and `parseDecimal` which accepts either "," or "." as the decimal separator. `NumberField` (the only place `ui/**` parses user-typed numeric text) now displays through `fmtDecimal` and parses through `parseDecimal`, and now also accepts a typed "," while entering a number — every quantity/goal/plan/ingredient/body/onboarding numeric field is built on `NumberField`, so this one change covers all of them. Replaced every ad-hoc `"%.Nf".format(...)` / `String.format(Locale.US, ...)` / round-then-`toString()` decimal display across `ui/**` (today, load, activities, running, body, calendar, nutrition, ingredients, camera OCR review, training, calendar link sheet, chart axis labels in `ui/common/charts`) with the new helpers — 59 call sites in 22 files. Left untouched, deliberately: clock-style `%02d:%02d`/`%d:%02d` padding (pace, duration, time-of-day — same in every locale, not a decimal-separator bug) and `stringResource(...)`/`String.format(raceOptionFormat, ...)` calls, which Android already formats through the device's configured locale. `domain/` formats nothing and was not touched. Where a named unit test asserted a formatted string verbatim without pinning a locale (`TodayUiStateTest`, `NutritionUiStateTest`, `RunningPrsUiStateTest`), added `@Before Locale.setDefault(Locale.US)` / `@After` restore so the assertions stay locale-independent. Files: `ui/common/Numbers.kt` (new), `ui/common/NumberField.kt`, plus the 22 files above. Tests: `NumbersTest` (new: `fmtDecimal`/`fmtInt` under `Locale.GERMANY` vs `Locale.US`, `fmtKg`/`fmtKm`/`fmtPercent`, `parseDecimal` comma/dot equivalence and garbage → `null`).
- POLISH-13 (load): the backfill created ~1 170 `daily_load` rows of zeros back to 2023 (recompute from `fromDay − 28`); start the series at the first activity day instead.
  - FIXED (2026-09-13): `ActivityDao.getFirstActivityDay()` (new: `SELECT MIN(day) FROM activity_session`) gives the earliest activity day, or `null` when there are none. `LoadRecomputeService.recomputeInternal` now clamps the series window to `max(fromDay − 28, firstActivityDay)`, and with no activities at all writes no rows and returns early (after clearing any stale cache). Every recompute also calls the new `LoadRepository.deleteBefore(firstActivityDay)` (→ `LoadDao.deleteBefore`: `DELETE FROM daily_load WHERE day < :beforeDay`) to prune any `daily_load` rows left over from before the first activity. The EWMA seed is unchanged (`ATL_{-1} = CTL_{-1} = 0`), since it now simply seeds at the (later) clamped start day instead of at `fromDay − 28`. Files: `data/db/dao/ActivityDao.kt`, `data/db/dao/LoadDao.kt`, `domain/repository/LoadRepository.kt`, `data/repository/RoomLoadRepository.kt`, `data/repository/LoadRecomputeService.kt`, plus test doubles `data/repository/FakeActivityDao.kt` and `data/repository/LoadRecomputeFakes.kt`. Tests (new, in `LoadRecomputeTest`): `backfill_starts_at_the_first_activity_day_not_fromDay_minus_28`, `rows_before_the_first_activity_are_deleted_on_recompute`, `no_activities_means_no_rows`; existing `load09`…`load17` and `four_hundred_days_of_history_recomputes_quickly` still green.
| Activity detail with real Garmin data: duration · distance · avg / max HR · TRIMP (HR samples) · calories, HR-over-time and speed-over-time charts, link-to-event card | PASS | (screenshot kept private) |
| Load & Recovery: ATL / CTL / ACWR (Caution) / TSB, monotony, strain, charts, flags (insufficient history, sleep debt) | PASS | (screenshot kept private) |
| Body: latest weight and the distance to the weight goal, weight/body-fat/resting-HR sections | PASS | (screenshot kept private) |
| Calendar + Day detail of a training day: activity dot, sleep with stages, TRIMP | PASS | (screenshot kept private) |
| Nutrition: kcal and macro targets; "Why this target?" = BMR (Mifflin, from the profile's weight, height and age), TDEE estimated, REST, the weight goal's daily deficit, "raised to the safety floor", protein g/kg (deficit) | PASS | (screenshot kept private) |
| Training → Generate suggestions on one week of history: Base, a low target from the short history, long run + mobility fillers with rationale | PASS | (screenshot kept private) |
| Scan → From photo on the phone (unbundled ML Kit model, Google Photos picker): all label values recognised (373 kcal / 1560 kJ, fat 7.0, saturates 1.2, carbs 58.7, sugars 1.1, fibre 10.0, protein 13.5, salt 0.02), per-100 g basis, per-serving column detected; camera permission prompt handled | PASS | (screenshot kept private) |
| BUG-9 fix verified on the phone: after reinstall + Sync now, no "Sync failed" banner, `sync_state.lastError` null on all channels | PASS | (screenshot kept private) |
| Final state: release build (14 MB, R8) installed over the debug data; Today renders with the synced data | PASS | (screenshot kept private) |
- BUG-10 (reported by the owner on the phone, 2026-09-13): accepting a generated week adds the new sessions on top of the existing **unlocked** planned sessions in the same horizon instead of replacing them. Expected: on accept, every unlocked `PLANNED` session within the batch horizon (`horizonStartDay..horizonEndDay`) is deleted (`PlanRepository.getReplaceableSessions` exists for this and is unused), locked sessions and COMPLETED/SKIPPED sessions stay; the review screen states how many unlocked sessions will be replaced; generation seeds the grid only with locked sessions (already the case) so the proposal does not double-count unlocked ones.
- BUG-10 → FIXED: `RoomSuggestionRepository.accept` now deletes every unlocked `PLANNED` session inside each accepted batch's horizon before inserting the accepted suggestions (locked, COMPLETED and SKIPPED sessions and sessions outside the horizon stay); the review header states "N unlocked planned session(s) will be replaced" via `countReplaceableSessions`. Test `accept_replaces_unlocked_planned_sessions_in_the_horizon_and_keeps_locked_and_completed_ones`.
| The owner's Garmin activities CSV (German headers, English numbers, a few weeks of rows) imported on the phone: every row parsed and saved, 0 duplicates | FAIL → BUG-11 | (screenshot kept private) |
- BUG-11 (CSV import, real export): the owner's `Activities.csv` has **German column headers** ("Aktivitätstyp, Datum, Distanz, Kalorien, Zeit, Ø Herzfrequenz, …") but **English number formatting** ("7.20", "1,057", "00:09:53.7"). `GarminCsvParser` chose the German number format (decimal comma / thousands dot), so every distance was read ×100 and calories with a thousands comma were mis-parsed. Consequences: the sessions already synced from Health Connect were not matched by `ActivityMatcher` (distance predicate) and now exist twice; a 5 km run produced no 5 km PR. **Fix:** decide the number format from the numeric cells, not the headers: count cells matching `^\d{1,3}(,\d{3})*(\.\d+)?$` (English) vs `^\d{1,3}(\.\d{3})*(,\d+)?$` (German) across distance/calories/speed columns; ties → the decimal separator that appears with 1–2 trailing digits; fractional-second durations (`hh:mm:ss.s`) must parse. Add a fixture `garmin_de_headers_en_numbers.csv` built from the owner's header line + representative rows and tests `csv09_german_headers_with_english_numbers`, `csv10_fractional_seconds_duration`.
- FEATURE (needed to recover from BUG-11 on the phone, and useful in general): **Undo import** — `activity_source_record.importRecordId` (DB v4, `MIGRATION_3_4`), set by `ImportService`; Import history rows get "Undo" which removes that import's source records (re-merging or deleting the canonical activities via `ActivityIngestor.removeSourceRecord`), deletes the `import_record` (so the file can be re-imported) and triggers a load recompute.
- BUG-11 → FIXED: the CSV number format is now voted on by the numeric cells (distance, calories, speeds, elevation; `1,057` → English, `1.057` → German, integers abstain, ties → header guess); `Ø Herzfrequenz`/`Maximale Herzfrequenz` aliases added (avg HR was silently dropped before); sport lookup is case/diacritic/punctuation-insensitive and covers all German activity types of the owner's export. The owner's small set now parses with the right sport types and distances; the full export parses with 0 errors. Tests `csv09…csv12`.
- FEATURE Undo import → DONE: DB v4 (`activity_source_record.importRecordId`, `MIGRATION_3_4`), `ImportService` stamps every arrival, `RoomImportRepository.undo()` removes the import's source records (re-merging or deleting canonical rows), forgets the file's checksum and triggers a load recompute; Import history rows have an "Undo" action with confirmation. Tests: `ImportServiceTest.undo_…`, `RoomImportRepositoryTest` (3), `migration_3_to_4`.

## Session 8 — 2026-09-13 (Pixel 7a, v1.0.2)
| Step | Result | Evidence |
|---|---|---|
| Import history → "More actions" → Undo import → confirmation ("Removes the N activities that only came from this file; activities also known from Health Connect are kept…") → history empty, CSV-only duplicates removed | PASS | (screenshot kept private) |
- POLISH-14 (Import screen): after an undo the previous "Import finished · N parsed…" result card stays visible until the next import; clear it when its import is undone.
| Full CSV import on the phone: every row parsed and saved, 0 duplicates · 0 errors; sessions also known from Health Connect merged (rows carry HC + CSV, correct distances); Running PRs filled from the imported history | PASS | (screenshot kept private) |
- BUG-12 (Undo import, migration gap): the rows of the first (mis-parsed) import were ingested before DB v4, so their `activity_source_record.importRecordId` is null; "Undo import" reported "removes N activities" but deleted nothing (it selects by `importRecordId`) and only removed the `import_record` row. The ×100-distance rows remain as CSV-only duplicates. **Fix (hotfix 1.0.3 from tag v1.0.2):** (a) `RoomImportRepository.undo` falls back, when an import has no stamped records, to source records of the import's source kind received within ±15 min of `importedAtMillis` — and stamps them first; (b) Settings → Advanced → "Remove orphaned import data" deletes source records of kind CSV_IMPORT/FIT_IMPORT with `importRecordId == null` and no matching `import_record`, re-merging/deleting canonical rows and recomputing load; (c) tests for both. Evidence: (screenshot kept private) (×100-distance rows next to the correct rows after the undo).
- BUG-12 → FIXED (hotfix 1.0.3, this worktree): `RoomImportRepository.undo` now falls back to `ActivityDao.getUnstampedSourceRecordsInWindow` (unstamped records of the import's source kind — `GARMIN_CSV`→`CSV_IMPORT`, `FIT_FILE`/`GARMIN_ZIP`→`FIT_IMPORT` — within ±15 min of `importedAtMillis`) when the primary `importRecordId` lookup finds nothing, stamping the matches before removing them; `ImportRepository.removeOrphanedImportData()` sweeps every remaining unstamped `CSV_IMPORT`/`FIT_IMPORT` record regardless of when it arrived, via the new Settings → Advanced → "Remove orphaned import data" action (confirmation dialog, then a result snackbar). Tests: `RoomImportRepositoryTest.undo_falls_back_to_unstamped_records_in_the_import_time_window`, `undo_fallback_ignores_records_outside_the_window_and_other_sources`, `remove_orphaned_import_data_removes_only_unstamped_file_imports`.

## Session 9 — 2026-09-13 (Pixel 7a, v1.0.3 hotfix)
| Step | Result | Evidence |
|---|---|---|
| Installed v1.0.3 from the GitHub release (`versionName=1.0.3`); Settings → Advanced → "Remove orphaned import data" → confirmation dialog → snackbar "Removed N activities, 0 kept" | PASS | (screenshot kept private) |
| Activities after the cleanup: no ×100-distance rows left; the merged sessions still carry both Health Connect and CSV chips with correct distances; the full CSV import intact | PASS | (screenshot kept private) |
- BUG-12 → VERIFIED on the phone. Hotfix commit cherry-picked into main (0a12cfc) so 1.1.0 carries it.

## Session 10 — 2026-09-13 (emulator myhealth_api35, P12 cycling, debug build of 1.1.0)
Seeder extended (`tools/hc-seeder`, `SeederRides.kt`): every Tuesday a 60-min `BIKING_STATIONARY` ride with 5-s `PowerRecord` + `CyclingPedalingCadenceRecord` samples (220 W ±3, exactly 300 W from minute 20 to 40) and **no** heart rate; every Saturday a 40.2 km `BIKING` ride in 1 h 15 min with HR, distance and speed. 45 days → Exercise=51, Power=6, PedalCadence=6.

| Step | Result | Evidence |
|---|---|---|
| Upgrade path 1: 1.0.3 debug build synced the seed (rides listed as `Trainer · 1h 00m · TRIMP 90` = RPE estimate, `Rennrad · 40.20 km · TRIMP 105`) | PASS | emu_p12_01_activities_103.png |
| Upgrade path 2: 1.1.0 debug installed over it (`adb install -r -d`, DB 4→5 on populated data), launched, "Sync now" without the new Power permission → no error, all rides still there, trainer detail still "90.0 (RPE estimate)", no power card | PASS | emu_p12_02_trainer_detail_nopower.png |
| Integrations lists "Power" as the only not-granted row, "Workouts and cycling cadence" relabelled; "Grant permissions" sheet asks for Power only | PASS | emu_p12_03_integrations.png |
| After granting Power, "Sync now" did **not** bring power in (changes token reports nothing for unchanged sessions) — a backfill did (trainer row → TRIMP 121). Fix committed: a newly granted `OPTIONAL_DETAIL` permission enqueues `HealthSyncWorker` with `KEY_REREAD_DAYS = 90` → `HcSyncService.rereadExerciseDetail` re-ingests the last 90 days of sessions (BUG-13, see below) | PASS after fix | — |
| Trainer ride detail: TRIMP "121.0 (from power (TSS))", cadence "88 rpm", power card avg 247 W / NP 256 W / max 300 W / IF 0.90 / TSS 81, "Power over time" chart with the 300 W block, HR and speed cards report no stream | PASS | emu_p12_07_trainer_detail_power.png, emu_p12_08_trainer_detail_scrolled.png, emu_p12_09_trainer_detail_chart.png |
| Bike & power screen: FTP 285 W "20-minute best from a ride on 4 Aug", power bests 5 min 300 W / 20 min 300 W / 60 min 247 W, time best 40 km 1:14:38 (est.) = 4478 s, hint about the indoor trainer | PASS | emu_p12_06_bike_screen.png |
| Settings: Cycling section with FTP override (hint "Estimated 285 W from a 20-minute best on 4 Aug."), "Indoor trainer available" switch (turned on), "Rides / week" cap set to 2 (label renamed to "Ride sessions / week cap" afterwards, POLISH-15) | PASS | emu_p12_10_settings_cycling.png, emu_p12_11_settings_rides.png, emu_p12_13_settings_trainer_on.png |
| Goals: New goal → type list has Bike FTP / Bike volume / Bike event; Bike FTP 300 W created; list shows "285 W (from a 20-minute best) · target 300 W — on track." | PASS | emu_p12_14_goal_bike_ftp_form.png, emu_p12_15_goals_list.png |
| Training → Generate suggestions: Base phase, two "Trainer session" rides (cap 2 → "Cycling: 2 of 2 sessions this week"), rationale "the trainer keeps the intensity controlled indoors for FTP 300" and "Towards your FTP target: threshold and steady riding are what raise it", mobility on the other days; Accept selected → next week shows "Trainer session · 59 min · 106 AU · Planned" | PASS | emu_p12_16_suggestions.png … emu_p12_24_next_week_planned.png |

- BUG-13 (found in this session, fixed before release): after granting a *new* per-session Health Connect permission (`READ_POWER`), neither the incremental sync (changes token: unchanged sessions are not reported) nor a backfill (never revisits windows below its watermark) re-reads the already-synced rides, so their power never arrived. Fix: `IntegrationsViewModel.onPermissionsResult` detects a newly granted `HcIntegration.optionalDetailPermissions` entry and calls `SyncScheduler.rereadExerciseDetail(90)`; `HealthSyncWorker` runs `HcSyncService.rereadExerciseDetail(days)` (plain window read + merge). Tests `IntegrationsUiStateTest.a_newly_granted_power_permission_is_reported_as_new_detail`, `no_re_read_when_the_granted_set_was_not_loaded_yet_or_nothing_detail_changed`.
- POLISH-15: the cap field was labelled "Rides / week" next to "Run sessions / week cap" → "Ride sessions / week cap" (Settings) / "Ride sessions / week" (onboarding); goal headline "300.0 W FTP" → "300 W FTP" (whole watts, also for the consistency goal's sessions/week).
- NOTE-14: on the emulator the Bike screen dates a tied best (all six trainer rides hold 300 W for 20 min) by its first occurrence (4 Aug); acceptable.
- NOTE-15: "Weekly load target 773 AU; 667 AU still unallocated." in a session's rationale is the running allocation *at that candidate*, not the week's final state — pre-existing wording, unchanged.

- **INCIDENT-1 (2026-09-13 17:34):** the P12.5 instrumented run (`./gradlew :app:connectedDebugAndroidTest`, delegated to an agent without `ANDROID_SERIAL`) targeted every attached device. On the owner's Pixel the install failed (`INSTALL_FAILED_VERSION_DOWNGRADE`, debug 1.0.2 build vs installed 1.0.3) but the task's uninstall step still removed `com.myhealth` — logcat "ACTION_PACKAGE_FULLY_REMOVED pkg=com.myhealth" — and with it all app data (profile, the full activity CSV import, settings, goals; no JSON backup existed). Recovery: 1.1.0 installed from the release, onboarding to be redone by the owner, Health Connect grant + backfill + CSV re-import from `/sdcard/Download/Garmin_Activities_full.csv` afterwards. Guard: `tools/connected.sh` (rule R13) is now the only way to run instrumented tests.

## Session 11 — 2026-09-13 (Pixel 7a, v1.1.0 from the GitHub release, after INCIDENT-1)
Owner redid onboarding, re-imported the full CSV and ran the Health Connect backfill; then:

| Step | Result | Evidence |
|---|---|---|
| Activities → Cycle filter lists the re-imported rides | PASS | (screenshot kept private) |
| Settings → Cycling: "Indoor trainer available" switched on; "Ride sessions / week cap" set next to the run/strength/soccer caps; FTP override field present, no estimate hint | PASS | (screenshot kept private) |
| Bike & power: "No FTP estimate yet — ride with a power meter, or set the override in Settings." and "No ride bests yet" — correct: the owner's last ride with power was outside the 90-day window; the outdoor rides carry HR only and none is within 1 % of a canonical distance | PASS (expected) | (screenshot kept private) |
| Integrations: "Power" row listed (not granted — Garmin Connect writes no power to Health Connect) | PASS | (screenshot kept private) |
| Training → Generate suggestions: Base phase, a very low target, week = long runs + mobility, **no ride** — the target is far too low because most of the history has no TRIMP (below) | FAIL → BUG-14 | (screenshot kept private) |
| Load & Recovery: low CTL and ACWR, "Not enough training history yet"; older activities show no TRIMP at all | FAIL → BUG-14 | (screenshot kept private) |
| Backup → Export backup → picker (Downloads, `myhealth-backup-<date>.json`) → "Export finished · … rows over … tables written"; copied to the workstation (`~/my_health_backups/`) | PASS | (screenshot kept private) |

- BUG-14 (load recompute cancelled): `SyncScheduler.requestLoadRecompute` enqueued with `ExistingWorkPolicy.REPLACE`, which cancels a run that is already executing. The full CSV import requested a recompute from the start of the history; the Health Connect backfill that followed requested one from its own (recent) `fromDay` and cancelled the historical run, so every activity before the backfill window kept `trimp = null` and the weekly target collapsed to a starter level. Fix (1.1.1): `APPEND_OR_REPLACE` (the new request chains behind the running one), plus Settings → Advanced → "Recompute training load" (`requestLoadRecompute(0)`, clamped to the first activity) as the manual repair.
| 1.1.1 installed over 1.1.0 (data kept); Settings → Advanced → "Recompute training load" → snackbar "Training load recompute scheduled…"; ~3 min later the older activities carry TRIMP and Load & Recovery shows a higher CTL | PASS | (screenshot kept private) |
| Load note "Not enough training history yet for a reliable ACWR" persists — legitimate: fewer than `MIN_DAYS_WITH_DATA` of the last 28 days carry a session (the owner's real training frequency), not a data gap | PASS (expected) | — |
| Training → Generate suggestions after the recompute: "Base · target … · … suggested" (target = CTL × 7), week = long run, strength full, mobility — still **no ride**: with the ride cap at 2 rides are *eligible*, but in the BASE phase the run/strength rows outscore them and the budget is spent before a ride is placed; a `BIKE_*` goal switches to the cycling phase table (verified on the emulator, session 10). Owner can add a bike goal (Goals → New goal → Bike FTP / Bike volume / Bike event) to get rides planned | PASS (by design) | (screenshot kept private) |
- NOTE-16: consider a "rides per week" *floor* (not only a cap) or letting a non-zero ride cap count as a soft preference, so a rider without a bike goal still sees a ride in a run-dominated base week.

## Session 12 — 2026-09-13 (emulator, 0.3.0 debug build: active recovery on rest days)
Fresh profile (onboarding: run 2 / strength 1 / ride 2 sessions per week, mobility on rest days on), no sync → starter week.

| Step | Result | Evidence |
|---|---|---|
| Training → Generate suggestions: "Base · target 150 AU · 304 AU suggested", 11 items: Sun long run, Mon strength full, Tue **recovery spin** + mobility ("Active recovery: an easy 30-minute spin keeps the legs moving without adding load."), Wed **recovery run** + mobility, the remaining rest days alternate the same way with one mobility-only true rest day | PASS | emu_p13_03_active_recovery.png, emu_p13_04_active_recovery_2.png |
- The fillers show the mobility-style nominal score and 30 min; the header's "304 AU suggested" includes them (they are real minutes on the calendar), while the budget lines ("150 AU still unallocated") only count the greedy loop's sessions — by design (§3.5.6 step 7c).
- NOTE-17: with both sports available the first filler's sport is decided by the epoch-day parity (deterministic, but arbitrary); a "preferred recovery sport" setting could replace it.
- 0.3.0 was published (GitHub release v0.3.0, private archive repository) but **not yet installed on the Pixel** — the phone was unplugged when the build finished.
| 0.3.0 installed on the Pixel over 0.2.1 (data kept); owner generated a week and confirmed the active-recovery fillers ("Works on the phone") | PASS (owner) | — |

## Session 13 — 2026-09-13 (emulator, 0.4.0 debug build: zones, paces, intervals, strength)
Upgrade path: the emulator carried the 0.3.0 build with a fresh profile, an accepted week and the 45-day Health Connect seed; the 0.4.0 debug build was installed over it (`install -r`, DB 5 → 6 in place).

| Step | Result | Evidence |
|---|---|---|
| Launch after the in-place upgrade: no crash, Today shows the previously planned long run; Health Connect permissions granted and "Sync now" delivers 6 activities and daily data (recovery 98/100) | PASS | — |
| More → **Zones & paces**: Z1 · Recovery · 54–132 bpm … Z5 open-ended; "Heart-rate reserve (Karvonen)"; pace per zone with "Measured from 13 runs" / "Measured from 4 runs" / "Modelled from your VDOT"; Daniels paces; polarisation "Easy 39 % · Moderate 28 % · Hard 33 %" with the < 70 % hint; session-type table with n/a for strength | PASS after fix | emu_p14_05_zones.png, emu_p14_06_zones_bottom.png |
| More → **Strength workouts**: the six seeded templates with kind chip, exercise count and minutes ("Upper A · 6 exercises · about 44 min") | PASS | emu_p14_07_workouts.png |
| More → **Exercises**: list with equipment chips and primary muscles; "Barbell bench press" detail: body figure, equipment, movement pattern, cue, "Add to workout…" | PASS | emu_p14_08_exercises.png, emu_p14_09_exercise_detail.png |
| **Load & Recovery** → Muscle load card: heat-map figure, legend, "Legs are loaded — an upper-body day fits today" | PASS | emu_p14_10_load_muscle.png |
| Settings → **Heart-rate zones**: live preview "Z1 · Recovery · 60–133 bpm … Z5 · VO2max · 171+ bpm" | PASS | emu_p14_11_settings_zones.png |
| Training → Generate: sessions carry zone chips ("Z2 · 134–145 bpm"), "Target pace 5:27/km, zone 2."; bike intervals "4 × 8:00 @ 271–299 W with 4:00 recovery — from an FTP of 285 W."; "Strength full" with "Workout: Full body A — 6 exercises, about 44 min." and "Legs are fresh and nothing hard is due in the next 48 h — a leg day fits here." | PASS | — |

- POLISH-16 (fixed): the Zones screen showed its empty state whenever there were no runs and no VDOT, hiding the zone table that follows from the profile alone → `hasAnyData` now counts a zone model.
- POLISH-17 (fixed): the polarisation hint printed "70%%" (an escaped percent in a string used without format arguments) → "70 %".
- POLISH-18 → FIXED in 0.4.1 (P15.1): jointed body model with rounded silhouette and organic muscle regions (emu_p15_01…03).

## Session 14 — 2026-09-14 (emulator myhealth_api35, P15.1 body figure v2, debug build of 0.4.0)

Fresh AVD state: onboarding completed by hand (test profile "Alex"; sex, birth date, height and weight entered by hand), then
four activities imported from a hand-written Garmin-style CSV (`/sdcard/Download/acts.csv`: a 14 km
long run 13 Sep, a 90-min soccer session 11 Sep, a 45-min gym session 12 Sep, an 8 km easy run
9 Sep) — Health Connect is not granted on this AVD, and the CSV import is the quickest way to give
the muscle-load engine a fortnight of load.

| Step | Result | Evidence |
|---|---|---|
| More → Exercises → **Barbell bench press**: both silhouettes read as a human body — rounded head, neck, sloping shoulders, tapered torso, arms held clear of the hips, hands, thighs, calves, feet — with the chest filled `primary` and the front deltoids and triceps at 35 % | PASS | emu_p15_01_figure_bench.png |
| More → Exercises → search "squat" → **Barbell back squat**: quadriceps and glutes `primary`, hamstrings, lower back and the six abdominal blocks at 35 % | PASS | emu_p15_02_figure_squat.png |
| **Load & Recovery** → Muscle load: heat map with quads/hamstrings/calves/glutes fatigued and chest/lats/traps/lower back loaded; "Quads — 42 AU · Fatigued", "Calves — 39 AU · Fatigued", "Hamstrings — 38 AU · Fatigued" | PASS | emu_p15_03_heatmap.png |
| Exercises screen muscle filter: tapping a pectoral on the front figure filters the list to chest exercises, tapping it again clears the filter (ray-cast hit test, P15.1) | PASS | — |

- POLISH-18 (fixed): the flat-rectangle figure is replaced by the P15.1 jointed model — rounded,
  spline-drawn parts unioned into one silhouette, with organic muscle regions inside each part.
- POLISH-19 (found, **not** fixed — outside P15.1's file list): `ui/strength/SetLogSheet.kt` puts its
  `LazyColumn` in the sheet's `Column` with no `weight(1f)`, so the list takes the whole sheet and the
  "Skip logging" / "Save" row is laid out below the bottom edge. Training → a strength session →
  "Mark done" therefore cannot be completed from the sheet: the session stays `Planned` whether the
  sheet is dismissed or swiped. One-line fix (`Modifier.weight(1f)` on the `LazyColumn`).
- Note: the Load screen calls `BodyFigure(modifier = Modifier.fillMaxWidth())` with no height. Before
  P15.1 that let the front figure take the whole row and pushed the back one off the edge; `BodyFigure`
  now gives each silhouette half the width itself, so every call site is safe without changing them.

## Session 14 — 2026-09-14 (emulator, 0.5.0 debug build: my equipment + progression)
| Step | Result | Evidence |
|---|---|---|
| Strength workouts → Upper A editor: rows print the prescription ("Barbell bench press · 3 × 10 @ 30 kg" — 0.40 × the 75 kg fallback weight, the template's 10 reps) | PASS | emu_p16_01_upper_a.png |
| Settings → Strength → My equipment: all chips selected by default; deselecting Barbell, Machine, Cable, Kettlebell, Band, Medicine ball → Exercises shows "Only my equipment" on and only Bodyweight/Dumbbell rows | PASS | emu_p16_02_settings_equipment.png, emu_p16_03_equipment_set.png, emu_p16_04_exercises_filtered.png |
| Strength workouts → Upper A → More actions → "Plan for a day…" → today → Training shows "Strength upper · Workout: Upper A"; More actions → Mark done → set-log sheet with per-exercise Too easy / Easy / Hard / Too hard | PASS | emu_p16_05_training_card.png, emu_p16_06_setlog_sheet.png |
| Bench press feedback "Too easy" → Save → session Completed; Exercises → Barbell bench press → Progression card: "7 reps @ 30 kg", "Last: Too easy on 14 Sep", history "14 Sep · 3 × 5 @ 30 kg" | PASS | emu_p16_07_after_save.png, emu_p16_08_progression_card.png |
- POLISH-20 (fixed): `NumberField` initialised its text once, so the set-log sheet's fields kept showing the template's "10" / empty load after the prescriptions (5 reps @ 30 kg) arrived — the saved rows were right, the fields were stale. The field now resyncs when its external value changes to something its text does not already parse to.
- After POLISH-20 (Full body A session): the sheet opens pre-filled ("Goblet squat · set 1 · 8 reps · 15.0 kg"); "Easy" for the goblet squat → Save → snackbar "Next time: Goblet squat 3 × 9 @ 15 kg; Push-up 3 × 8; Romanian deadlift 3 × 5 @ 35 kg; Inverted row 3 × 8; Overhead press 3 × 5 @ 17.5 kg; Plank 3 × 30 s" (emu_p16_09_sheet_prefilled.png, emu_p16_10_next_time.png). PASS.
- NOTE-18: the planned-session card's workout line prints the template rows ("Barbell bench press 3 × 10") rather than the current prescription; the editor, the sheet and the snackbar do. Small follow-up.

## Session 15 — 2026-09-14 (Pixel 7a, 0.5.0 installed over 0.3.0)
JSON backup exported first (`myhealth-backup-<date>.json`, copied to `~/my_health_backups/`), then `install -r`: DB 5 → 7 in place, Today shows targets and load, no errors.

| Step | Result | Evidence |
|---|---|---|
| Zones & paces with the owner's data: zones computed from the owner's resting HR (from Garmin) and observed max HR; pace bands from the CSV-only history "partly modelled" for Z2–Z4, Z5 "not enough data yet"; Daniels paces "not enough data yet" (no run best inside the VDOT window); 28-day intensity split shown | PASS | (screenshot kept private) |
| Strength workouts → Upper A: "Barbell bench press · 3 × 10 @ …" (load = 0.40 × body weight rounded down) | PASS | (screenshot kept private) |
| Load & Recovery → Muscle load: heat map with the legs loaded, "Legs are loaded — an upper-body day fits today" | PASS | (screenshot kept private) |
| Training → Generate: "Base · target … · … suggested · … rest days · N unlocked planned sessions will be replaced" and **only fillers** (recovery run/spin + mobility) — the owner's hand-planned soccer sessions sit in the horizon; the low target (after two quiet weeks) leaves almost no budget once the fixed load is counted, and the proposal would have **deleted the hand-planned sessions on accept** | FAIL → BUG-15 | (screenshot kept private) |

- BUG-15 (fixed in 0.5.1): `PlanDao.getReplaceableSessions` treated every unlocked PLANNED session as replaceable, including sessions the user planned by hand; and the engine only seeded *locked* sessions as fixed, so a hand-planned match was neither protected nor counted. Fix: replaceable = unlocked, PLANNED **and** `sourceSuggestionId IS NOT NULL`; the suggester seeds locked **or** hand-planned sessions as fixed items. Header wording: "earlier suggested sessions will be replaced". Test `accept_replaces_unlocked_planned_sessions_in_the_horizon_and_keeps_locked_and_completed_ones` extended with a manual session.
- NOTE-19 → FIXED (0.5.2): the owner's backup showed the weekly soccer sessions are **locked** hand-planned sessions whose fixed load already exceeds the weekly target, so the engine correctly adds only recovery. The review header now appends "your locked and hand-planned sessions already carry X AU of the Y AU target, so only recovery is suggested" (`SuggestionReviewUiState.fixedLoad`).
- NOTE-20 → FIXED (0.5.2): `lightweightHrZoneModel` takes the last days' resting-HR readings; Today passes the day's summary, the suggestion review reads the 7-day window — the chips now print the same bpm ranges as Zones & paces (the planned-session editor still uses the profile-only model).
| 0.5.1 → 0.5.2 installed over the data; Regenerate: header "Base · target … · … suggested · … rest days · N earlier suggested sessions will be replaced · your locked and hand-planned sessions already carry X AU of the Y AU target, so only recovery is suggested"; Z1 chip computed from the measured resting HR | PASS | (screenshot kept private) |
- NOTE-21 → FIXED (0.5.3): one `resolveHrZoneModel` (resting HR of the last 7 days + highest observed HR of the last 365 days) now serves Zones & paces, Today, the suggestion review and the planned-session editor; the Zones screen previously read the observed max from its 90-day pace window only.

## Session 16 — 2026-09-14 (emulator, 0.6.0 debug build: mobility)
| Step | Result | Evidence |
|---|---|---|
| Exercises → kind chips All / Strength / Mobility; Mobility shows rows like "Mobility · Glutes, Adductors"; Pigeon stretch detail: glutes primary + adductors secondary on the figure, "One side at a time", "Timed hold", Progression "~30 s" | PASS | emu_p17_01_exercises_mobility.png, emu_p17_02_pigeon.png |
| Strength workouts: "Mobility · lower / upper / full" kinds, "8 exercises · about 21 min", rows "Cat-cow 2 × 45 s, Thread the needle 2 × 45 s…" | PASS | emu_p17_03_workouts.png, emu_p17_04_mobility_lower.png |
| Training → Generate: the rest-day mobility session carries "Mobility: a full-body routine keeps everything moving." (muscle load present, legs not loaded → full); Accept → card "Routine: Mobility full A"; Mark done → "Mobility full A — log your sets" with Seconds pre-filled (30) and the feedback buttons | PASS | emu_p17_05_week_routine.png, emu_p17_06_mobility_setlog.png |

## Session 17 — 2026-09-14 (emulator, 0.7.0 debug build: exercise animations)
| Step | Result | Evidence |
|---|---|---|
| Exercise detail → "Animation" section above the muscle map: Goblet squat animates in profile (goblet hold, hips/knees flex and extend, quads highlighted on the moving segments) | PASS | emu_p18_squat_a.png, emu_p18_squat_b.png |
| Pigeon stretch: profile kneeling hip stretch with a held end pose, glutes highlighted | PASS | emu_p18_pigeon_a.png, emu_p18_pigeon_b.png |
| Push-up: horizontal body with the arm extending and bending — first render was tiny (a 213-unit body inside the 100-wide portrait box) → POLISH-21 fixed: the renderer takes a `BodyViewport`, `clipViewport` fits each clip to the union of its silhouettes, horizontal clips get a landscape box | PASS after fix | emu_p18_pushup_a.png (before), emu_p18_pushup2_a.png / _b.png (after) |
| Lateral raise: front view, arms sweep out to horizontal, deltoids highlighted, fills the frame | PASS | emu_p18_lateral_a.png, emu_p18_lateral_b.png |
- POLISH-21 (fixed in 0.7.0): fit-to-content viewport for animated and static figures; tests `anui04_viewport_contains_every_keyframe_silhouette`, `anui05_horizontal_clip_viewport_is_landscape`.
- NOTE-22: the pigeon pose reads as a lunge more than a floor stretch (the figure floats; no ground line). A ground line under clips with a floor contact and a slightly lower kneeling pose would help.

## Session 18 — 2026-09-14 (JVM render loop + emulator, 0.7.1 debug build: animations re-authored)
The owner reviewed the 0.7.0 animations on the review sheet and judged "most of them are pretty much off". Every one of the 44 clips was inspected on contact sheets (keyframes + in-between frames, floor line, joint dots) rendered from the app's own skeleton geometry through a JavaScript mirror of `BodyModel.kt` (fidelity check against the Kotlin export: worst deviation 0.013 units, i.e. rounding).

| Finding in 0.7.0 | Fix in 0.7.1 |
|---|---|
| Six different hip stretches (couch, pigeon, 90/90, figure-four, quad stretch, world's greatest) shared one kneeling-lunge clip; leg swings played the hamstring stretch; bird dog, cat-cow, child's pose, downward dog and thread-the-needle all played one quadruped rock; all six foam-roll drills played one prone pose; four shoulder/arm stretches shared the triceps stretch | one clip per distinct movement: 76 clips for 87 exercises (only bench/incline, pull-up/chin-up, glute bridge/hip thrust, three seated foam rolls and the two curls still share) |
| Leg curl / leg extension / Nordic played a standing knee bend that sank the whole figure by 25 units | `LEG_CURL` prone, `LEG_EXTENSION` seated, `NORDIC` kneeling with the trunk pivoting at the knee |
| Back squat swung the arms to horizontal; front squat folded the forearms over the face | hands on the bar (`shoulder 35 / elbow −150`), elbows high with the hands at the shoulders; goblet, deep-squat hold, wall sit and leg press got their own clips |
| Back extension lifted the legs with the trunk (`hip` not counter-rotated); prone figures had their toes below the floor | `hip = −2 → 22` keeps the legs down; prone clips point the toes; every lying clip is grounded on its whole outline |
| Hip thrust rotated the trunk about the hips with floating feet; jump never left the floor; step-up had no step; dip and inverted row moved the hands instead of the body | bridge pivots at the shoulders (`torso −26`, head kept level) with the feet planted; jump has an airborne keyframe 28 units up; step-up lifts the body onto a 24-unit step; hands are pinned to the bar and the body moves |
| Side plank lay flat with the arms sticking out; open book lay with the arms along the body | side plank is propped on the forearm with the top arm to the ceiling (`solve` on elbows + feet); open book sweeps the top arm from the ceiling over the head to the floor behind |
| Shoulder CARs was an up-and-down arc | a true circle in profile: three keyframes 120° apart, `CIRCLE` timing, shortest-arc interpolation |

| Step | Result | Evidence |
|---|---|---|
| Contact sheets of all 76 clips (4 keyframes + 5 in-betweens each) reviewed twice by the lead; large renders of the 12 doubtful ones (side plank, open book, hip thrust, world's greatest, couch stretch, standing quad stretch, rock-back, child's pose, leg curl, hollow, twist, thread the needle) | PASS | scratchpad `anim/new_*.png`, `anim/big_*.png` |
| Kotlin export (`TmpExportTest`, deleted before commit) matches the JavaScript authoring model frame for frame | PASS | worst deviation 0.013 |
| `bash tools/verify.sh` — `an01`…`an09`, `anui01`…`anui06` updated/added; `an07` accepts the real forearm-plank slope | see STATUS | |
| Review sheet regenerated from the Kotlin export and republished (76 clips, floor line under every figure) | PASS | artifact link in the delivery message |

- NOTE-22 (pigeon floats, no ground line): closed by 0.7.1 — every clip is planted on a floor line in the source, and the review sheet draws the floor.
- NOTE-23: the front-view 90/90 hip switch and the Russian twist are the two clips this camera cannot show faithfully (both need a top-down or three-quarter view); they read as "knees swinging side to side" and "arms sweeping side to side" respectively.
- NOTE-24: `an02`'s constant-scale rule means a clip with a very tall and a very wide keyframe (jump, world's greatest) is scaled to fit its widest frame; the viewport fit (POLISH-21) hides this.


## Session 19 — 2026-10-04 (emulator, 0.8.0 debug build: goal-driven training, workout pool)
Emulator `myhealth_api35`, today 2026-10-04. Fresh app data; Health Connect re-seeded with `tools/emu.sh seed 45` (now clears first); onboarding: soccer 1, runs 3, strength 2.

| Step | Result | Evidence |
|---|---|---|
| Goal "5k" 5 km in <goal time>, date <goal date>, **Race on this date off** → list shows "5 km in <goal time> **by** <goal date>"; before any sync "No 5 km effort in the last 6 months — run a time trial…", neutral colour, no bar | PASS | (screenshot kept private) |
| Goal "City Half" HM in <goal time>, race <race date>, primary → "half marathon in <goal time> **on** <race date>"; switch text "The plan builds towards this day and tapers before it." | PASS | (screenshot kept private) |
| After HC sync: 5k "Recent best 20:55 (26 Sep) — behind"; HM "Predicted 1:36:13 from your 5 km on 26 Sep — behind" (recent form, not the all-time table) | PASS | (screenshot kept private) |
| Training header: "Base · Build from <date> · City Half on <race date>" | PASS | |
| Generate 5–11 Oct (non-starter week): strength days name **Upper A** then **Upper B** (pool rotation); long run "13 km — building from 12 km (your longest in 4 weeks) towards 19.0 km for City Half on <race date>" at 5:27/km; no time trial (5 km effort 8 days old); no goal-pace session (Base phase) | PASS | (screenshot kept private) |
| Accept → `planned_session.workoutId` = 1 (Upper A, Tue) and 2 (Upper B, Fri); Training card shows "Workout: Upper A" and its exercises | PASS | DB pull |
| Strength workouts: uncheck Upper A + Upper B ("Use in suggestions") → generate 19–25 Oct: no upper day, one strength day with **Lower A** | PASS | (screenshot kept private) |
| Onboarding step 3: clear "Run sessions / week", type 3 | **FAIL → fixed**: field showed 14 ("0" re-inserted, "30" clamped); fixed in `NumberField`, re-tested: 3 | (screenshot kept private) |
| `bash tools/verify.sh` | PASS | 1044 unit tests, lint clean |
| `bash tools/connected.sh emulator-5554` | PASS | 25/25 (new `NumberFieldTest`, `workouts_useInSuggestions_checkbox_persists`, `migration_7_to_8_…`) |

- BUG-16 (fixed in 0.8.0): `NumberField` re-filled a field the user had just emptied when the caller maps empty to a value; see PLAN P19 "As built".
- BUG-17 (fixed in 0.8.0): Strength workouts opened scrolled to the bottom on first launch (list rendered while seeding).
- NOTE-25: the first emulator pass showed a 21.2 km run in 59 min (VDOT 83.6, "HM 58:41"). Cause: the seeder ran twice without clearing, so Health Connect held two distance records per session window; the app summed them correctly. `tools/emu.sh seed` now passes `clear=true`. Not an app bug, but a duplicate-writing source on a real phone would produce the same effect.
- NOTE-26: the Settings instrumented tests had been failing since P16.2 on an ambiguous `hasScrollAction()` node (equipment chips); fixed with `verticalScroller()`.


## Session 20 — 2026-10-04 (emulator, 0.8.1 debug build: side goal)
Emulator `myhealth_api35`; onboarding, then the owner's phone backup imported with **Replace**.

| Step | Result | Evidence |
|---|---|---|
| Goals as on the phone (5k best primary, race <goal date>): generate 4–10 Oct → recovery week, no side session (phase off) | PASS | |
| City Half → Make primary; 5k best → Race on this date **off** → "5 km in <goal time> by <goal date>"; header "Base · Build from <date> · City Half on <race date>" | PASS | |
| 4–10 Oct is a recovery week → still no side session (by design) | PASS | |
| Emulator clock moved to 11 Oct (non-recovery week) → generate: **Interval run "4 × 1000 m @ …"** (rep pace from current form) with "5k best: 5 km in <goal time> by <goal date> — one 5 km-specific interval session a week until then." and "Goal pace <goal pace> (5 km in <goal time>). Current form predicts … (+… %) — reps stay at your current paces until you are within 3 %."; only one interval run in the week | PASS | (screenshot kept private) |
| Clock restored (auto time) | PASS | |
| `bash tools/verify.sh` | PASS | 1052 unit tests (+8 `SideGoalTest`), lint clean |
| `bash tools/connected.sh emulator-5554` | PASS | 25/25 |

- NOTE-27: the "N AU still unallocated" line of a pre-placed session (benchmark or side goal) shows the budget *before* that session, as for every other session; with a low weekly target the side session alone can exceed it (the 11-Oct check had a low target because the jumped clock left a week without training).


## Session 21 — 2026-10-04 (emulator, 0.9.0 debug build: P20.1 shared module)
Emulator `myhealth_api35`; onboarding, then the owner's backups imported with **Replace**. No user-visible change is expected.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1057 unit tests (+4 `NumberFormatTest`, +1 architecture rule), lint clean, release 14.7 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 25/25 |
| Import the owner's latest backup (schema 8) → export → JSON diff | PASS | only `exportedAtMillis` and `appVersion` differ |
| Import the owner's older backup (schema 7) → export → diff | PASS | only `goal.isRace` / `strengthWorkout.useInSuggestions` defaults added (DB v8 columns) |
| Goals: recent-best and predicted-time status texts | PASS | same as 0.8.1 |
| Training → Generate (4–10 Oct): "Recovery week" header with target and suggested load, recovery runs at the owner's easy pace, mobility/spin rationale texts | PASS | identical to the 0.8.1 walkthrough (session 20) |
| Nutrition (daily target) and Calendar month view render | PASS | (screenshot kept private) |

- NOTE-28: the nutrition target was first not compared with the phone (it had disconnected). Done after the phone came back: phone backup taken (pre-0.9.0), v0.9.0 installed from the release; the Pixel and the same backup on the emulator show the same nutrition target with the v0.8.1 release and again after upgrading in place to v0.9.0. Goals and the Training phase line on the Pixel match 0.8.1.


## Session 22 — 2026-10-04 (emulator, 0.9.1 debug build: P19.6 + BUG-18)
Emulator `myhealth_api35`, date 4 Oct 2026; onboarding, then the owner's pre-0.9.0 backup imported with **Replace**.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1068 unit tests, lint clean, release 14.8 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 25/25 (phone attached, untouched) |
| After the import, `daily_load` still holds the stale 0.9.0 values (including a run of zero CTL days) | FOUND | import did not recompute → fixed: recompute after import and on app start |
| Restart the app (recompute on start) → `daily_load` via `sqlite3` | PASS | CTL over the last weeks up to today — identical to an independent EWMA over the backup's TRIMP; an older consistent row kept its old `computedAtMillis` |
| Load screen | PASS | ATL / CTL / ACWR from the recompute, continuous curve (screenshot kept private) |
| Training → Generate | PASS | "Base" week (was "Recovery week"); target = the 25 % ramp cap over last week's load (below the uncapped CTL × 7 × 1.20); long run building towards the half-marathon distance (screenshot kept private) |

- NOTE-29: the down-week paths (all four reasons, the `DOWN_WEEK` line on every budgeted session, taper protection) are covered by `dw01`…`dw09` on the engine; the owner's real history triggers none of them this week, so the emulator shows only the "no down week" path.
- NOTE-30: the Load screen's "Not enough training history yet for a reliable ACWR" stays: the rule asks for activity on ≥ 21 of the last 28 days, and the owner trains on fewer days. Pre-existing, unchanged.


## Session 23 — 2026-10-04 (emulator, 0.9.2 **release** build: P20.2 data layer in the shared module)
Emulator `myhealth_api35`, date 4 Oct 2026. Release build (R8) because P20.2 replaced libraries (OkHttp → Ktor, Garmin FIT SDK → own decoder, `ZipInputStream` → own reader). Started from the published **v0.9.1** APK: onboarding, the owner's pre-0.9.1 backup imported with **Replace**, then upgraded in place.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1091 unit tests (2 corpus tests skipped without the env vars; run locally over the owner's Garmin export: tens of thousands of FIT files / 0 differences, both ZIP exports identical), lint clean, release 14.0 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 26/26 (+ `bug19_oversized_import_errors_are_repaired_without_reading_them`); phone attached, untouched |
| v0.9.1: Today, Goals, Load → upgrade to 0.9.2 → same screens | PASS | Today's nutrition target, goal status texts and load values — identical |
| Export on 0.9.1 and on 0.9.2 → JSON diff | PASS | only `appVersion`, `exportedAtMillis` and the start-up recompute's `dailyLoad.computedAtMillis` differ |
| 0.9.2: import the 0.9.1 export (Replace) → export → diff | PASS | same three fields only |
| FIT import `ride_power.fit`, `run_5k.fit`; re-pick the ride | PASS | ride: power-only, avg 246 W / NP 255 W, power stream (screenshot kept private); run: 5.00 km, 2 laps, TRIMP from HR samples, zones (screenshot kept private); second pick → "Already imported" |
| CSV import `garmin_de.csv` | PASS | 3 parsed / 3 saved; "Feierabendrunde, flach" 11 May 17:30, 30.25 km; "Morgenlauf" 10 May 09:00, 10.52 km |
| Garmin export ZIP (owner's, over a hundred MB, tens of thousands of entries) | **FOUND** | BUG-19: Import screen crashed with `SQLiteBlobTooBigException` — reproduced identically with the published v0.9.1 (hundreds parsed, tens of thousands of "no session" errors, a several-MB `errorsJson`) |
| BUG-19 fix: v0.9.1 import crash → app stuck → upgrade to fixed 0.9.2 | PASS | Import screen opens again, the row shows "1 errors" (repaired); "Import anyway" on 0.9.2: N parsed · 0 saved · N duplicates · 0 errors in 36 s — the okio SHA-256 and the new decoder's activity ids match what 0.9.1 stored |
| Open Food Facts lookup (Ktor, R8) | PASS | 3017620422003 → Nutella, 539 kcal / 6.3 P / 57.5 C / 30.9 F per 100 g (screenshot kept private), saved; unknown code → "Product not found in Open Food Facts." + Retry |
| Settings persist (DataStore) | PASS | sync interval 6 → 12 h and "Track menstrual cycle" on survive a force-stop (Cycle entry appears in More) |
| Health Connect: grant via the sheet, seeder data, Sync now | PASS | all four streams synced 19:49; seeded "Rennrad" 3 Oct: 40.20 km, HR samples, speed stream, zones (screenshot kept private); resting HR and 14 nights of sleep on Body & Health (screenshot kept private) |

- NOTE-31: `ride_power.fit` (16:25 UTC) lands next to the owner's CSV virtual ride (16:25 local time) instead of merging with it: the fixture's instant was taken from the owner's ride as UTC. Fixture artefact; matcher and mapper unchanged, decoder output identical to the SDK.


## Session 24 — 2026-10-04 (emulator, 0.9.3 **release** build: P20.3 UI in the shared module on Compose Multiplatform)
Emulator `myhealth_api35`, date 4 Oct 2026. Release build (R8). Started from the published **v0.9.2** APK: onboarding, the owner's 0.9.2 backup imported with **Replace**, 18 screens captured as text (each from a fresh launch, scrolled to the end, union of all texts), then upgraded in place to 0.9.3 and captured again.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1093 unit tests (2 corpus tests skipped), lint clean, debug 91.0 MB, release 13.9 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 26/26 |
| String oracle (one-off instrumented test, before `strings.xml` was trimmed) | PASS | all 1003 strings and 99 format strings × 2 argument sets identical to `Resources.getString` |
| 18 screens v0.9.2 → 0.9.3 (Today, Calendar, Nutrition, Training, More, Activities, Body & Health, Running PRs, Bike & power, Zones, Strength, Exercises, Load, Ingredients, Templates, Goals, Import, Settings) | PASS | 17 text-identical; Exercises differed only at the scroll window's edge — a full scroll on 0.9.3 (153 texts) contains every 0.9.2 name. Today's nutrition target and load values identical on both |
| Export on 0.9.2 and on 0.9.3 → JSON diff | PASS | only `appVersion`, `exportedAtMillis` and `dailyLoad.computedAtMillis` |
| 0.9.3: import the 0.9.2 export (Replace, new document opener) → export → diff | PASS | same three fields only |
| FIT import via the picker (`run_5k.fit`) and via an ACTION_VIEW intent (`ride_power.fit`); CSV `garmin_de.csv` via ACTION_VIEW | PASS | 1/1, 1/1, 3/3 saved; names and "FIT file"/"Garmin CSV" in history (`p203_import_fit.png`) |
| Health Connect: permission sheet through `PlatformUi` → all granted, additional access sheet, Sync now | PASS | permissions show Granted; "Last synced 23:09" |
| "Open Health Connect settings" | **FOUND → FIXED** | BUG-20 (since P2): the button did nothing on Android 14+ — `androidx.health.ACTION_HEALTH_CONNECT_SETTINGS` only resolves to the old Health Connect APK (`am start` on the emulator: "unable to resolve"). Fix: `android.health.connect.action.HEALTH_HOME_SETTINGS` from API 34, as `HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS`. Rebuilt 0.9.3: the button opens Health Connect |
| Scan screen via the platform slot: camera permission, preview, Barcode/Label tabs | PASS | `p203_scan_camera.png` |
| Label "From photo" (bundled-model one-off build, NOTE-8) → "Check the scan" with the captured image (`loadHalfSizeImage`) → Accept | PASS | Calories 373, per 100 g, per-serving toggle (`p203_ocr_review.png`); shipped build: "Text recognition model is still downloading" + Retry, as in session 3 |
| Manual Open Food Facts lookup 3017620422003 | PASS | Nutella filled in |
| Settings → "Use wallpaper colours" on/off | PASS | nav bar colour switches to the wallpaper scheme and back to green |
| Exercise detail animation (Barbell back squat) | PASS | moves at animator scale 1, still pose at scale 0 (reduced motion) |
| Calendar month swipes; date picker in New event | PASS | Oct → Nov → Sep; picked 15 Oct → field 2026-10-15 (`p203_event_date.png`) |
| logcat | PASS | no FATAL / ANR for `com.myhealth` |


## Session 25 — 2026-10-05 (P21: iOS shell on the simulator via GitHub Actions; Android regression on the emulator)
iOS: `macos-26` runner, Xcode 26, iPhone simulator (iOS 26), debug build of the `Shared` framework + Swift shell, fresh install per run; synthetic onboarding values only. Android: emulator `myhealth_api35`, debug build.

| Step | Result | Evidence |
|---|---|---|
| iOS run 1 (Xcode 16.4) | **FAIL → fixed**: Kotlin framework built, link failed on `UIViewLayoutRegion` (CMP 1.11 needs the iOS 26 SDK) → runner `macos-26` + newest Xcode 26 | run log |
| iOS fresh launch → onboarding step 1, green theme, same layout as Android | PASS | `p21_ios_01_onboarding.png` |
| Name typed; birth date picker → text input → 01/15/1992 → OK | PASS | `p21_ios_04_date_typed.png` |
| After the date dialog the keyboard returned and covered "Next" (no back key on iPhone, no return key on the number pad) | **FOUND → fixed** (iOS shell: content above the keyboard, tap outside clears focus); re-run: "Next" above the number pad, tap on the title closes the keyboard | `p21_ios_07_step2_filled.png`, `p21_ios_07b_keyboard_closed.png` |
| Height 175, weight 72 → Next → Finish → Today: "0 / 2230 kcal", protein 115 g, carbs 260 g, fat 82 g — identical to Android with the same inputs | PASS | `p21_ios_09_today.png` |
| Calendar (October 2026, today marked), Training (5–11 Oct, Base, Generate suggestions), More (all entries) | PASS | `p21_ios_10_tab_*.png` |
| App terminated and relaunched → Today directly, same target (Room on bundled SQLite + DataStore persisted) | PASS | `p21_ios_11_relaunch_today.png` |
| iOS app log / crash reports | PASS | no exceptions, no crash report |
| Android: `bash tools/verify.sh` | PASS | 1101 unit tests (+8 `InProcessSyncSchedulerTest`), lint clean, release APK 13.9 MB |
| Android: `bash tools/connected.sh emulator-5554` | PASS | 26/26 |
| Android: launch on the `CoreGraph`-based `AppGraph` → onboarding → Today "0 / 2230 kcal"; start-up `LoadRecomputeWorker` SUCCESS; no FATAL | PASS | logcat (HC sync "permission denied" is expected after the instrumented run reset the app) |

- NOTE-27: iOS still has no HealthKit, camera scanner, document pickers or background tasks — the Health status shows "unavailable", "Sync now" does nothing and the scanner is a placeholder (P22).

## Session 26 — 2026-10-05 (P22: iOS platform layer on the simulator via GitHub Actions; Android regression on the emulator)
iOS: `macos-26` runner, Xcode 26, iPhone simulator (iOS 26), debug build, fresh install per run. Health data comes from the debug `HealthKitSeeder` (the same synthetic 45-day fixture set as `tools/hc-seeder`); the scan photos are the repo test assets (`docs/testassets/label_haferflocken_de.png`, `barcode_3017620422003.png`) added with `simctl addmedia`; `run_5k.fit` is placed in Files › On My iPhone. All four XCUITests green in run 37338210943.

| Step | Result | Evidence |
|---|---|---|
| Seeder writes the fixture set → Integrations → "Connect Apple Health" → permission sheet "Turn On All" → Allow | PASS | `p22_ios_01_integrations.png` |
| Sync: workouts, daily activity, sleep, body measurements all report a sync time; "Backfill history" runs | PASS | `p22_ios_02_synced.png` |
| Activities: seeded runs/soccer listed with duration, distance, avg HR, TRIMP and the Apple Health badge; Soccer chip present | PASS | `p22_ios_03_activities.png` |
| Run detail: 9.45 km, 52 min, avg pace 5:28 /km, HR curve from HR samples, load 98.8 (HR samples) | PASS | `p22_ios_04_activity_detail_hr.png` |
| Load & Recovery from the synced history: ATL 38, CTL 50, ACWR 0.75, chart over 28 days | PASS | `p22_ios_05_load_recovery.png` |
| Today after sync: recovery 75/100, "Last synced", nutrition targets | PASS | `p22_ios_06_today_after_sync.png` |
| iOS More screens had no way back (no back key on iPhone) | **FOUND → fixed**: `BackBar` with a back arrow on iOS only | all `p22_ios_*` More screens |
| Scan without a camera: "No camera" state, only "From photo" offered, no permission prompt | PASS | `p22_ios_07_scan_no_camera.png` |
| Label photo → Vision OCR: first run "No nutrition table was recognised" (Vision's default compute device fails in the simulator) | **FOUND → fixed**: CPU-only requests in the simulator, errors logged | run 37319020786 |
| Label OCR review: salt read as 100 (from "100% Vollkorn-Hafer"), saturated fat empty — Vision returns names and values as separate lines and they were sorted by top only | **FOUND → fixed**: lines go through the shared `OcrLineMapper` row order; JVM test `ocr20` on the recorded lines; re-run: 373 kcal, 1560 kJ, fat 7.0, sat. fat 1.2, carbs 58.7, sugar 1.1, fiber 10.0, protein 13.5, salt 0.02 | `p22_ios_08_ocr_review_values.png` |
| App crashed after OCR when logging the lines (`NSLog("%@", kotlinString)`; Kotlin/Native passes a C string) | **FOUND → fixed**: `%s` everywhere, including `PlatformLog.ios.kt` (every iOS warning would have crashed) | crash report `EXC_BAD_ACCESS` at an ASCII address |
| Barcode photo: Vision's default detector (and revisions 4, 3) found nothing in the simulator | **FOUND → fixed**: fallback through the detector revisions (revision 2 finds it) and a white-margin copy | app log |
| Barcode 3017620422003 → Open Food Facts → "New ingredient" Nutella with the barcode filled in | PASS | `p22_ios_09_barcode_result.png` |
| Import → Choose file → Files › On My iPhone › `run_5k.fit` → "1 parsed · 1 saved · 0 duplicates · 0 errors" | PASS | `p22_ios_10_fit_imported.png` |
| Backup → Export → saved to On My iPhone: 185 rows over 12 tables | PASS | `p22_ios_11_exported.png` |
| Backup → Import the exported file (merge): 185 rows in the file, 0 merged (nothing new) | PASS | `p22_ios_12_backup_imported_counts.png` |
| Android: `bash tools/verify.sh` | PASS | 1111 unit tests (+`ips12`, `ocr20`), lint clean, release APK 13.9 MB |
| Android: `bash tools/connected.sh emulator-5554` | PASS | 26/26 (More screens unchanged: `BackBar` shows only the content where the platform has a back key) |
| Android: debug build launched on the emulator → onboarding; no FATAL | PASS | logcat |

- NOTE-28: `BGAppRefreshTask` and HealthKit background delivery are wired (`IosBackground`, `ips12` covers the awaited sync + recompute) but iOS decides when they fire; the simulator run cannot show them. To be checked on a real iPhone in P23 (new Garmin run appears without opening the app).
- NOTE-29: the live camera (preview, barcode metadata output, capture, torch) needs a device; the simulator covers the photo path, which shares the Vision and parser code.

## Session 27 — 2026-10-22 (emulator, release build from main: BUG-21 recovery week every week)
Emulator `myhealth_api35`, clock set per step. Started from v0.9.3: onboarding with synthetic values, then the owner's backup imported with **Replace**; upgraded in place to the BUG-21 release build. Values and screenshots are the owner's data and stay in `docs/private/`.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1120 unit tests (+`bug21_*` ×9, `sug12`/`per05` updated), lint clean, release 13.9 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 26/26 (phone attached, untouched: still 0.9.3, no test package) |
| 0.9.3, Training before generating, the week after an accepted recovery week | FOUND | The new week is already labelled "Recovery week" — the badge came from the previous week's batch |
| 0.9.3, Training → Generate | FOUND (reproduces the report) | Another recovery week, reason "5 weeks of build-up without a lighter week" |
| BUG-21 build (in-place upgrade), same day → Generate | PASS | "Base" week; target = usual week × 1.20; the accepted recovery week counts as the lighter week |
| Three days later → Generate | PASS | "Base"; target capped at the usual week (the averaged level had dropped after a quiet week) |
| Inside the accepted recovery week → Generate; batch via `sqlite3` | PASS | `RECOVERY_WEEK`; rationale "Recovery week: you accepted a recovery week that is still running." |
| Training, a past week not covered by the newest batch | PASS | Badge = block phase, target 0 — no stale phase from another week |

- NOTE-32: jumping the emulator clock backwards leaves the newest-generated batch superseded, so the review screen shows "No suggestions yet" after generating; the batch is stored as `PROPOSED`. Clock artefact only — real time never goes backwards.
- NOTE-33: the Training badge for a past week shows the block phase, not the phase of the batch accepted for that week (only the newest batch is observed). Before BUG-21 it showed the newest batch's phase for every week.
- NOTE-34: with many preferred strength sessions per week, strength and mobility fill the suggested week beyond the load target; unchanged from 0.9.3.

## Session 28 — 2026-11-09 (emulator, release build from main: BUG-22 template edit, P24 servings)
Emulator `myhealth_api35`. Started from the published v0.9.4 APK: onboarding with synthetic values, two ingredients typed in (Oats 370 kcal / 13 P / 60 C / 7 F per 100 g, Milk 64 / 3.4 / 4.8 / 3.5), template "Porridge" = 80 g oats + 200 g milk; then upgraded in place (same signer) to the release build from main (DB 8 → 9). All values are test data.

| Step | Result | Evidence |
|---|---|---|
| `bash tools/verify.sh` | PASS | 1133 unit tests (+13: `bug22_*`, `p24_*`, `migration_8_to_9_*`), lint clean, release 13.9 MB |
| `bash tools/connected.sh emulator-5554` | PASS | 31/31 (+5: `MealTemplateRoomTest` ×3, `migration_8_to_9_*`, `editedTemplate_*`); phone attached, untouched: still 0.9.4, no test package |
| 0.9.4: template list | PASS | "424 kcal · 17 g P · 58 g C · 13 g F" (296 + 128) |
| 0.9.4: edit oats 80 → 100 g, Save template | FOUND (reproduces the report) | Stays on the editor with "Could not save the template. Please try again."; back on the list the template still shows 424 kcal — the edit is lost |
| Upgrade to the new build, Meal Templates | PASS | No crash; the template is unchanged (424 kcal); the editor shows Servings = 1 (migration default) |
| Edit: name "Porridge for two", Servings 2, oats 100 g | PASS | Totals "Per serving: 249 kcal · 10 g P · 35 g C · 7 g F", "Whole recipe: 498 kcal · …" |
| Save template | PASS (BUG-22 fixed) | Back on the list: "249 kcal · 10 g P · 35 g C · 7 g F per serving · makes 2 servings" |
| Star on the list | PASS | Shows "Unfavorite"; the row keeps its macros (items intact) |
| Log now dialog | PASS | Servings eaten = 1, "≈ 249 kcal · the template makes 2 servings"; 1.5 → "≈ 374 kcal …"; 0 → "Enter how many servings you had." and the Log button disabled |
| Log 1.5 servings (Lunch) → Nutrition | PASS | Snackbar "Logged Porridge for two."; Lunch: Oats 75 g (278 kcal), Milk 150 g (96 kcal), meal 374 kcal |
| Breakfast › Add › Templates | PASS | Row "2 ingredients · makes 2 servings"; tap opens "Log Porridge for two" with Servings eaten = 1, ≈ 249 kcal |
| Log (1 serving) | PASS | Back on Nutrition; Breakfast: Oats 50 g (185 kcal), Milk 100 g (64 kcal) |
| Backup › Export (test file name) | PASS | "26 rows over 9 tables", "Schema 9"; the JSON has `servings: 2.0`, `isFavorite: true`, `useCount: 2`, both items with `templateId: 1` |
| Backup › Import, Replace, the same file | PASS | "26 replaced"; the editor shows Servings 2, oats 100 g. Test file deleted afterwards |
| Editor: Servings emptied, Save | PASS | "Servings must be above zero.", stays on the editor; Back leaves the template unchanged |

- NOTE-35: Add food › Templates now needs two taps (template, then Log) instead of one; the dialog opens with one serving, so the common case is one extra tap. The empty-state texts no longer promise "one tap".

## Session 29 — 2026-11-10 (emulator, published v0.9.5 APK: every user workflow)
Emulator `myhealth_api35` (Android 15), `MyHealth-0.9.5.apk` from the GitHub release installed with its app data cleared, then onboarding with synthetic values. Health Connect data comes from `tools/hc-seeder` (synthetic fixture set); every profile, diary, goal, event, cycle and body value was typed in for the test. Files: `docs/testassets/*`, `app/src/test/resources/fixtures/csv/garmin_de.csv`, and one Garmin Export-Your-Data ZIP of the owner, imported and undone straight away (its counts stay in `docs/private/`). Driven through uiautomator and `adb input`; screenshots stayed in the session scratchpad. The workflow list with a result per row is `docs/WORKFLOWS.md` (117 workflows: 95 PASS, 15 PART, 4 FAIL, 3 N/T); the iOS rows come from the simulator CI run of the 0.9.5 commit (4/4 XCUITests).

| Area | Result | Evidence |
|---|---|---|
| First start (ON1–ON3) | PASS, POLISH-22 | Every out-of-range onboarding field blocked with its range text; lands on Today; relaunch skips onboarding |
| Health Connect (HC1–HC5) | PASS | Grant sheet → all types Granted; Sync now stamps all four streams; backfill "Backfilled back to …" one year; HC settings and HC's privacy link open the right screens |
| Today (TD1–TD5) | PASS / PART | Cards fill or show empty states; Sync now advances "Last synced"; suggested links accept/dismiss (POLISH-25, POLISH-26); Done on the plan card |
| Calendar, events, day detail (CA1–CA7, DD1–DD4) | PASS / PART | Recurring Mon+Thu until 31 Dec shows every occurrence and none after; "This occurrence" / "Whole series" deletes; link and unlink activity ↔ event; skip / mark done from the day; BUG-23 |
| Training plan (TR1–TR8) | PASS except TR3 | Proposal with phase, target, rationale and rest days; accept selected; hand session "Estimated load 120 AU"; lock kept on regenerate; week browsing with actuals; **BUG-24** on regenerate |
| Strength and mobility (ST1–ST11) | PASS / PART | Search and filters, animation pause/play, workouts created, duplicated, deleted, planned, logged with feedback; equipment filter; POLISH-28/29/30 |
| Goals (GO1–GO6) | PASS | All goal types with progress lines, race vs deadline ("Race week · target 438 AU" vs "by …"), status changes with snackbars |
| Activities (AC1–AC5) | PASS except AC5 | List, filters, detail charts and zones, title/notes/RPE kept, link to event; **BUG-25** on delete |
| Performance screens (PF1–PF5) | PASS / PART | VDOT, PBs, Riegel, manual PR; FTP 285 W from a 300 W 20-min best, override 300 W "Manual"; zones, Daniels paces, polarisation; ATL/CTL/TSB, recovery, muscle load; POLISH-33/34/35 |
| Nutrition (NU1–NU6, AF1–AF5) | PASS / PART | Day types follow the calendar, explanation, quantity edit and remove, Copy yesterday, water, search/recents/favorites/templates with live preview, new ingredient from Add food, Scan from the Search tab; **BUG-28**, POLISH-36/37 |
| Ingredients and scanning (IN1–IN10) | PASS / N/T | Per-piece ingredient with sodium from salt, energy-mismatch warning, archive instead of delete when used, Open Food Facts lookup (Nutella) and clean "not found"; OCR / barcode-from-photo N/T on this image (NOTE-6, verified on the Pixel in session 7); POLISH-38 |
| Meal templates (MT1–MT6) | PASS | BUG-22 fix holds: rename, servings 4, quantities saved; Log now 1.5 servings scales the items; delete keeps logged copies; validation texts |
| Body, cycle (BO1–BO3, CY1–CY4) | PASS / PART | Weight + body fat with goal distance; resting HR and sleep bars; cycle on → More entry and Today card, phase, six-cycle forecast, duplicate-start and end-before-start errors, delete; POLISH-39 |
| Import (IM1–IM5) | PASS except IM5 | FIT via the picker with the FIT badge, "Already imported" + Import anyway, Undo import then re-import, CSV and Export ZIP with live progress and undo; share of a `.csv` from Files runs the import; **BUG-26** for `.fit` |
| Backup (BK1–BK3) | PASS | "706 rows over 30 tables written · Schema 9 · app 0.9.5"; Merge restored one deleted row ("1 merged"); Replace removed a row added after the export ("706 replaced"); POLISH-40 |
| Settings (SE1–SE7) | PASS / PART / FAIL | Activity level Desk → Active moves today's target 2460 → 2860 kcal; LTHR and manual zone bounds with the ascending check; FTP override and indoor trainer; theme, wallpaper colours, horizon 10 days; maintenance actions with result messages; **BUG-27**, POLISH-41…44 |
| Across the app (X1–X6) | PASS | Tabs keep their state and Back steps out; rotation keeps input; offline lookup fails with "No connection to Open Food Facts. Check your network." while sync and logging work; dark theme readable; process death restores the screen and data; periodic sync runs with the app in the background (NOTE-39) |
| iPhone (IO1–IO3) | PASS (CI) | `testSyncAppleHealth`, `testUsesFilesForImportAndBackup`, `testScanFromPhoto`, `testOnboardingToTodayAndRelaunch` on the 0.9.5 commit |

Bugs:
- BUG-23: the event editor's weekday row is a plain `Row` of seven chips; on a 411 dp wide screen the seventh chip ("Su") is clipped to an unlabeled sliver at the right edge, and tapping the sliver selects Sunday without showing it. Fix: `FlowRow` or shrinking chips.
- BUG-24: regenerating replaces only the earlier suggested sessions (correct), but the engine does not count the unlocked hand-planned and the completed sessions already in the week: after accepting, Sunday had two long runs (80 + 75 min, 233 AU) and Monday a second mobility session; the review's "Running: 1 of 3" ignored the hand run. Fixed sessions must occupy the grid and count towards caps and load.
- BUG-25: deleting an activity (`ActivityDetailViewModel.confirmDelete`) never calls `syncScheduler.requestLoadRecompute`, so ATL/CTL stay stale until the next sync (ATL 123 → 81 only after a sync). `RoomActivityRepository.delete` keeps no tombstone: re-granting the Health Connect power permission triggers `rereadExerciseDetail`, which re-imported the deleted session.
- BUG-26: Android types `.fit` as `image/fits` (MediaStore), while the manifest's SEND/VIEW filters list only `application/vnd.ant.fit` and `application/octet-stream` for FIT files. The share sheet and "Open with" never offer MyHealth for a `.fit` (`cmd package query-activities` for `image/fits`: not offered); tapping a `.fit` in Files opens Google Photos. Fix: add `image/fits` to both filters. Sharing a `.csv` works.
- BUG-27: Settings text fields take `value` straight from the asynchronous DataStore/Room flow and write `settings.copy(…)` / `profile.copy(…)` built from the composable's snapshot (`SettingsSections.kt` OFF contact, `SettingsScreen.kt` Name, `SettingsViewModel.onSettingsChange` → `update { settings }`). Typing at about seven keys per second reorders characters ("wf29-test" was saved as "29-tetswf"; "Test User" + "ABCDEFGH" became "Test UserBCDEFGHA") and fast Backspace leaves stale characters. Fix: local text state per field, write on change with `update { current -> … }`.
- BUG-28: a cached nutrition target shows a bare red "!" with no text: `NutritionMappers.toWarnings` decodes the stored warnings as empty strings, so the PLAN R12 clamp explanation is lost once the target is read back from the database.

Polish:
- POLISH-22: onboarding has no Health Connect step; Today greets a new user with "Sync failed: Health Connect permission denied" and a Retry that fails again, with no pointer to More › Integrations.
- POLISH-23: the Today Body and Sleep cards are not tappable.
- POLISH-24: Day detail › ⋮ › Delete on a recurring event only offers deleting the whole series (the event editor offers "This occurrence").
- POLISH-25: suggested links are never auto-applied (PLAN P3.3: unique best ≥ 0.80); a 100 % match still waits for a tap.
- POLISH-26: suggested links ignore the sport: an indoor-cycling activity was offered for an all-day soccer event ("Trainer · 60 %").
- POLISH-27: in the proposal a match day and a locked session day render as "Rest — kept free…" and count as the week's rest day.
- POLISH-28: a workout without exercises saves ("0 exercises · about 8 min") and stays available to suggestions.
- POLISH-29: a session planned with "Plan for a day…" has no load estimate (no AU).
- POLISH-30: deleting a workout leaves its planned sessions without the workout name and exercise list.
- POLISH-31: the event editor's Save gives no feedback when the error is below the fold (race "Target distance is required for a race.", Until date); the form neither scrolls to the error nor shows a message.
- POLISH-32: deleting a goal has no confirmation.
- POLISH-33: Zones & paces › target by session type shows a running pace (/km) for bike sessions, mobility and cross training (`PaceZoneEngine.recommendedPaceFor` via `sessionZoneRows`).
- POLISH-34: measured zone paces are not monotonic, so the tempo-run target (5:18 /km) was slower than the easy-run target (5:14 /km).
- POLISH-35: the recovery component row reads "Resting_hr 25/25" (enum name from `LoadUiState.componentLabel`).
- POLISH-36: a planned match adds no training energy to the day's target (only plan sessions count in `RoomNutritionRepository.gatherInput`), so the match-day target equals rest-day TDEE plus the carb floor and match-day carbs (340 g) were below the pre-match day (355 g).
- POLISH-37: "Why this target?" prints raw enum names ("Day type: MATCH_DAY") and ASCII "->" / "x".
- POLISH-38: `ScanMessages.of` maps every `AppError.Parse`, including `UNREADABLE_IMAGE`, to "Open Food Facts sent a response this app could not read."
- POLISH-39: the weight and body-fat charts plot only weighed days (`dropGaps`), so the x range runs from the first to the last weigh-in while the axis labels show the selected range; at 365d the axis read "11 Nov · 12 May · 10 Nov" over the same three months as 90d.
- POLISH-40: Backup › Import with Replace wipes the device right after the file is picked, with no confirmation (only the caption under the toggle warns).
- POLISH-41: the Training week badge uses the batch phase for every week the batch overlaps (`TrainingViewModel.phaseOf`); a batch generated on a Tuesday with a 7-day horizon also labels the next week "Recovery week".
- POLISH-42: active-recovery fillers skip the per-sport weekly caps (`ActiveRecovery.apply` only checks `cap > 0`, C10 is not applied): two recovery spins with a ride cap of 1.
- POLISH-43: the sync interval field applies every keystroke; typing "12" re-enqueued the periodic sync with 1 h and then 12 h within milliseconds, the second UPDATE stopped the run the first had started, and no HealthSyncWorker job was left in JobScheduler until the process restarted. Fix: apply on a debounced or committed value.
- POLISH-44: the "Garmin direct client (experimental)" switch saves but nothing reads `garminDirectEnabled`, and nothing navigates to `GarminDirectRoute` (a placeholder screen); PLAN P9 was not built (DELIVERY.md), so the switch should be hidden until it is.
- POLISH-45 (small): "2 piece", "1 ingredients"; an ingredient search without hits says "No ingredients yet"; the "Show archived" label is not tappable; "1234" in the barcode field is not checked as an EAN and fills a placeholder product (the plausibility warnings catch it); no check that protein + carbs + fat exceed 100 g per 100 g; water 0 ml and a 500 kg weight are refused without a message; the sleep chart axis uses "28/10" while the other charts use "12 Oct"; a goal pace of −0.25 kg/week is shown as "0.3 kg/week"; the Settings zone preview starts Z1 at 60 bpm while Zones & paces uses the measured 56 bpm; the orphan-cleanup dialog names "version 1.0.2"; in landscape the event editor's form is about 250 px tall; a failed barcode lookup also shows "Name is required." on the empty name; Day detail event rows have no tap action (edit is behind ⋮); Import anyway replaces the earlier history row, so its Undo dialog says "Removes the 0 activities…" and then removes one.

Notes:
- NOTE-36: the Load & Recovery TSB tile comes from the EWMA (previous day's CTL − ATL) while the ATL/CTL tiles show 7- and 28-day rolling means, so the three tiles do not add up.
- NOTE-37: Running PRs and Load & Recovery have no top bar or back arrow; Bike & power and Zones & paces do.
- NOTE-38: two workflows could only be checked in part with this data: the seeder writes no treadmill runs (the PR toggle saves but changes nothing visible), and in a recovery week with the late-luteal spin preference a run cap of 1 and of 3 produce the same proposal.
- NOTE-39: WorkManager refuses a forced periodic run before its period ("Delaying execution … before schedule"), so X6 moved the emulator clock 6 h ahead (adb root), force-ran the job with the launcher in front ("Worker result SUCCESS", "Last synced" advanced), then restored automatic time and ran Sync now.

## Session 30 — 2026-11-10 (emulator, published v0.9.5 APK: workflow list completed and rerun)
Second, independent pass over `docs/WORKFLOWS.md`. The list was first checked against the screens, routes, dialogs and settings in the source: 39 workflows were missing (onboarding Back and Health Connect step, all-day and multi-day events, races, event validation, day-detail sleep and cycle, session steps, activity fulfilling a plan, set feedback and progression, equipment and mobility settings, diary edge cases, unit conversion, camera permission, archive handling, barcode on file, same-day weight, cycle across the app, broken and unsupported import files, import history, wrong and older backups, revoked and optional Health Connect permissions, new data arriving, HR overrides, German locale, large font, update over the previous release, reboot, day rollover). The list now has 156 rows. Every row was then run again on `myhealth_api35` with the release APK, a synthetic profile, seeder data and generated files (`run_5k.fit`, `ride_power.fit`, `garmin_en.csv` from the test fixtures, a truncated `.fit`, a `.txt`, a foreign `.json`). Result: 118 PASS, 28 PART, 6 FAIL, 4 N/T (iOS rows: simulator CI of session 29, not rerun).

| Area | Result | Evidence |
|---|---|---|
| First start (ON1–ON5) | PASS, POLISH-22 | Range texts per field; Back keeps the input; relaunch skips onboarding; still no Health Connect step |
| Health Connect (HC1–HC8) | PASS / PART | Grant, sync, backfill as in session 29. Sleep revoked → row "Not granted", the other streams still sync, "Grant permissions" lists only the missing type. Power granted later → rides re-read, power bests appear, nothing duplicated. Re-seeded data arrives on the next sync |
| Today (TD1–TD7) | PASS / PART / **FAIL** | Cards, links (POLISH-25, 26, 48), Done on the plan card; **BUG-30** day rollover |
| Calendar, day detail (CA1–CA11, DD1–DD5) | PASS / PART | All-day, multi-day, race with target distance, recurring with "This occurrence"; BUG-23, POLISH-24, 31, 47, 58 |
| Training plan (TR1–TR12) | PASS / PART / **FAIL** | Proposal, accept, lock, hand sessions, week browsing; a synced run marks the planned run "Completed · Linked" and the week's Actual follows; **BUG-24** reproduced; POLISH-49, 50, 62 |
| Strength and mobility (ST1–ST14) | PASS / PART | Set log with feedback → next time "10 reps", "Last: Too easy on 10 Nov"; equipment filter and mobility switch; POLISH-28, 29, 30, 51, 53 |
| Goals (GO1–GO6) | PASS | As in session 29; POLISH-32 |
| Activities (AC1–AC6) | PASS except AC5 | **BUG-25** reproduced in both halves (stale load after delete; the deleted ride returns on a re-read); POLISH-46 |
| Performance (PF1–PF5) | PASS / PART | POLISH-33, 34, 54 |
| Nutrition (NU1–NU8, AF1–AF6) | PASS / PART | Unit conversion g / serving / piece; BUG-28 reproduced; POLISH-36 widened (a day with calendar soccer training and a completed strength session is typed Rest) |
| Ingredients and scanning (IN1–IN14) | PASS / PART / N/T | Open Food Facts lookup, archive instead of delete; camera denied → clean message with Open settings; OCR and barcode-from-photo N/T (model cannot download on this image); POLISH-55, 56, 57 |
| Meal templates (MT1–MT7) | PASS | BUG-22 fix holds; a template with an archived ingredient still logs |
| Body, cycle (BO1–BO4, CY1–CY5) | PASS / PART | Second weight on a day becomes current; phase on Today, Calendar, Day detail and in the plan rationale ("Follicular phase: …"); POLISH-39 |
| Import (IM1–IM7) | PASS / PART / **FAIL** | FIT, CSV, ZIP, duplicate detection across files, `.txt` refused by name, truncated `.fit` "0 parsed · 1 errors"; **BUG-26** reproduced; POLISH-59 |
| Backup (BK1–BK5) | PASS / **FAIL** | Export 30 tables; Merge "0 merged" / "1 merged"; Replace restores; a "Schema 8 · app 0.9.4" backup merges into 0.9.5; **BUG-29** |
| Settings (SE1–SE8) | PART / **FAIL** | **BUG-27** reproduced on Name, the contact field and the HR overrides; zones, caps, FTP, maintenance work; POLISH-41, 43 (in part), 44 |
| Cross-cutting (X1–X10) | PASS / PART | Rotation with a half-filled form, offline lookup message, dark mode, process death, periodic sync running by itself after a clock jump, 0.9.4 → 0.9.5 over existing data (schema 8 → 9), jobs rescheduled after a reboot; POLISH-60, 61 |

New bugs:
- BUG-29: Backup › Import accepts any JSON object as a backup. Every field of the backup model has a default and `BackupSerializer` sets `ignoreUnknownKeys`, so `{"hello":"world"}` decodes to an empty backup ("Import finished · 0 rows over 0 tables · Schema 9 · app unknown build · unknown date"). With Replace selected the device is wiped without a confirmation (POLISH-40) and the user lands in onboarding. Non-JSON files are refused correctly. Fix: require a marker (app id / schema version present in the file, at least one known table) before any delete, and confirm Replace.
- BUG-30: Today does not follow the date. With the process kept in memory while the date moved on, Today still showed the earlier day's diary total, plan card and cycle day — after Home and reopening and after switching tabs — while the Nutrition tab showed the new day. Only a restart corrected it. Reproduced with a clock jump; leaving the app open overnight takes the same path. Fix: derive "today" on resume / from a date-change tick instead of once per ViewModel.

Session 29 bugs: BUG-23, BUG-24, BUG-25, BUG-26, BUG-27 and BUG-28 all reproduce. BUG-27 is wider than recorded: "190" typed quickly into Max HR override was saved as "19", the override fields have no range check, and the zones were then computed from it without a message.

New polish items (POLISH-22 to POLISH-45 of session 29 were re-checked; 22, 24–26, 28–34, 36, 37, 39–41, 44 reproduce, 43 in part, the others were not re-triggered):
- POLISH-46: Activity detail › RPE chips are one horizontally scrolling row; the higher values are cut off at the edge with no hint.
- POLISH-47: errors under date fields (birth date, Until) are drawn grey like a disabled field instead of red and are not exposed to accessibility.
- POLISH-48: Suggested links › Dismiss is not remembered; after an app restart the dismissed suggestion is back.
- POLISH-49: the session editor saves a session with no duration, distance or load ("Interval run · Planned").
- POLISH-50: the session row menu's Delete has no confirmation.
- POLISH-51: the set log prefills the progression engine's value, not the workout's prescription (workout "3 × 12" → form 8 reps); the "Moderate" chip wraps.
- POLISH-53: Settings says "Exercises and workouts only use what you select here", but built-in workouts are adapted only when first created (`StrengthWorkoutSeeder` is idempotent per template); restricting equipment later leaves barbell workouts unchanged, unmarked and suggested.
- POLISH-54: Settings › Heart-rate zones preview starts Z1 at 60 bpm while Zones & paces and the plan use the measured resting HR (56); the bounds differ by one or two beats throughout.
- POLISH-55: the ingredient editor's energy-mismatch banner is the first row of the form, off-screen while the macros are typed; macros summing to more than 100 g per 100 g are not flagged.
- POLISH-56: after one camera denial there is no in-app retry, and after granting in Android settings the scanner still says "Camera access is off" until it is reopened.
- POLISH-57: an archived ingredient cannot be restored and is not marked as archived in "Show archived" or its editor.
- POLISH-58: Day detail › Load prints the raw flag "SLEEP_DEBT".
- POLISH-59: import history and Undo follow the last import of a file's content: "Import anyway" overwrites the first row's counts, the Undo dialog then says "Removes the 0 activities" and removes one; with a CSV and a ZIP of the same CSV the CSV row promised 5 and removed 0, the ZIP row promised 0 and removed 4 (1 kept). The dialog also says "health sync" for activities kept because of another file.
- POLISH-60: under a German locale number formats are mixed on one line ("62,0 kg · 2,0 kg above your 60.0 kg goal"; "3.0 h/week" next to "2,2 l"); date formats differ between screens in every locale ("2026-05-10", "10 Nov 2026", "17 Oct").
- POLISH-61: at font scale 2.0 the bottom-bar labels break mid-word, the intensity chip in the Training week is squeezed to one letter per line, and "… kcal left" on Today wraps into three lines.
- POLISH-62: in a recovery week the engine can still place a "High" interval run ("51 min · Z5"); `IntervalBuilder.templateFor` returns no structure for that phase, so the card has a title and a pace but no steps. Either no interval session in a recovery week or a reduced structure.
- Small: Body › an empty Save says nothing and a weight is deleted without confirmation; Cycle › an older start without an end reads "Ongoing · 41 day cycle"; a failed backup import prints the raw parser text including binary bytes; "Remove orphaned import data" refers to "version 1.0.2"; "Allow destructive DB migration (debug builds only)" is shown in the release build; a planned session on a future day can be marked completed; a mobility session carries a heart-rate zone chip; three different 10 km predictions appear (Running PRs, goal card, plan rationale); after re-granting a permission the "Last error" line stays until the next sync.

Notes:
- NOTE-40: differences from session 29 — POLISH-42 (recovery fillers above the cap) and the job loss of POLISH-43 did not occur in this run; TR9 (session steps) could not be shown because the accepted recovery week stayed active; IN7, IN8, IN10, IN13 remain N/T on this emulator image.
- NOTE-41: Health Connect records dated in the future (left by seeding during the clock jump) made the Workouts and Daily activity streams fail with "unexpected: Record start time must not be in the future"; clock artefact, but one unreadable record stops the whole stream.
- NOTE-42: the German check used the per-app language setting, not the system language. X6 used a two-day clock jump (adb root) with the app in the background; the clock, locale, font scale, dark mode and rotation were restored and the seeder data re-created afterwards.

## Session 31 — 2026-11-11 (emulator, release build 0.9.6: fixes for the findings of sessions 29 and 30)

Scope: the bugs and polish items of sessions 29 and 30 were fixed in the source and re-checked one by one
on the emulator with the synthetic profile, the synthetic backup and the seeder's Health Connect data.
This was a targeted re-check, not a full workflow run. Build under test: `app-release.apk` 0.9.6
(versionCode 196, database still v9), installed over the published 0.9.5 with data in place.

Automated: `tools/verify.sh` (assembleDebug, unit tests, lint, minified release) and
`tools/connected.sh emulator-5554` (31 instrumented tests) — results in the table at the end.

Bugs:

| Id | Fix | Re-check |
|---|---|---|
| BUG-23 | Weekday chips wrap (`FlowRow`) | PASS — all seven chips visible, "Su" on a second row |
| BUG-24 | Hand-planned, locked and completed sessions occupy the grid and count towards caps and load | PASS — with a hand-planned long run in the week the proposal adds no second one; the day reads "Already planned: Long run. Nothing was added." (POLISH-27) |
| BUG-25 | Deleting an activity recomputes load and targets; its source record stays as a tombstone so a sync does not bring it back | PASS — ATL changed at once without a sync; a deleted Health Connect ride was still gone after a full sync (one source record without activity). The re-grant path (`rereadExerciseDetail`) is covered by a unit test only |
| BUG-26 | `image/fits` in the VIEW and SEND filters | PASS — the package manager now resolves MyHealth for both; opening a file from Files was not repeated |
| BUG-27 | Settings fields keep a local buffer while focused, writes are ordered; resting HR 30–110 and max HR 120–230 with a message | PASS — typed name saved in order, "20" in resting HR shows "Enter 30–110 bpm, or leave it empty." and is not saved |
| BUG-28 | Stored target warnings get their text back per warning code | Unit level only — no clamped target in the synthetic data |
| BUG-29 | A JSON file without MyHealth's tables or export stamp is refused; Replace asks first and refuses an empty backup | PASS — confirmation dialog, then "That file is not a MyHealth backup … Nothing was changed.", data intact; four new unit tests |
| BUG-30 | Screens re-read the date on resume and once a minute | PASS — clock moved one day with the app in the background: Today showed the new day's plan and diary without a restart |

Polish, fixed and re-checked on the emulator: 22 (the "no Health Connect access" banner names Integrations
and leads there, Retry kept), 23 (Today's Body card opens Body), 24 (Day detail offers "This occurrence"),
27, 28 ("Add at least one exercise."), 31 (the first form error is repeated above Save), 32 and 50 and the
weight list (delete confirmations), 39 (weight and body-fat charts span the selected range), 40, 43 (sync
interval 1–24, horizon 1–28), 44, 45 in part (plurals, search empty state, "Show archived" row, weight
range hint), 46 (RPE chips wrap), 48 (dismissed link suggestions stay dismissed), 53 (wording), 54 (the
Settings zone preview uses the measured resting heart rate), 55 (warnings under the macros; macro sum
above 100 g), 57 (archived notice with Restore), goal summaries with units ("80 kg", "10 matches").

Polish, fixed in code and covered by unit tests or compile only (not re-triggered on the emulator): 25, 26
(narrowed: an all-day event with a named sport no longer proposes an activity of another sport; a timed
overlap still does, as test `link03` requires), 29, 30, 33, 34, 35, 36, 37, 38, 41, 42 (narrowed: fillers
per sport are limited to that sport's cap; fillers on top of regular sessions remain, as the golden weeks
require), 47, 51 ("Moderate" label only), 56, 58, 59 (wording only), 61 (bottom bar and intensity chip
only), 62.

Left as designed:
- POLISH-49: a session without a duration stays allowed (`PlannedSessionDraftTest` documents "an easy run, no numbers attached").
- POLISH-51 (prefill): the set log is filled from the progression engine by design (P16).
- The Z1 chip on a mobility session is documented as advisory in `SessionZoneTargets`.

Still open: POLISH-59 (import history counts follow the last import of the same content), POLISH-60 (mixed
number and date formats; only the Body goal line was aligned), POLISH-61 ("… kcal left" at font scale 2.0),
the remaining small items of POLISH-45 and of session 30 (barcode plausibility, goal pace rounding to
"0.3 kg/week", landscape event editor, cycle "Ongoing" wording, completing a future session, three 10 km
predictions, stale "Last error", a reactivated goal does not become primary again), NOTE-41. OCR and
barcode-from-photo remain N/T on this emulator image.

Notes:
- NOTE-43: after the restored backup's first sync nearly all Health Connect rows disappeared from the app (activities, sleep, weights). The published 0.9.5 does exactly the same with the same backup: the emulator's Health Connect records had been deleted and re-created in session 30, and the sync follows those deletions. Emulator state, not a regression; the seeder was run again (from its own screen — the broadcast hit Health Connect's background quota) and a sync restored the data.
- NOTE-44: the instrumented `IngredientTest` was updated: with a search term still set, the empty list now reads "No matching ingredients".

## Session 32 — 2026-11-11 (emulator, debug build after 0.9.6: calendar import, schema 10)

New: More → Calendar import. The app reads calendars of the phone (read-only, `READ_CALENDAR`),
groups a chosen calendar's entries by title (fixtures of one team, repeated titles, the rest) and
imports the groups that are switched on as calendar events, with per-group defaults (event type,
duration, key event). Imported events carry `externalSource` / `externalId` (schema 10).

Test data: a synthetic device-only calendar written with `content insert` on the emulator: a weekly
practice (each written three times, two copies marked deleted, as a team app was seen to do),
four fixtures of one team against changing opponents, one single entry.

| Check | Result |
|---|---|
| Upgrade 0.9.6 → this build over existing data (migration 9 → 10) | PASS, app opens with its data |
| CI1–CI8 of `docs/WORKFLOWS.md` §18a | PASS |
| Soft-deleted copies are not counted or imported (10 upcoming entries, 9 imported, the single entry stays off) | PASS |
| Group settings survive unticking and re-ticking the calendar | PASS |

Not tested: denying the permission twice (system settings path), a calendar that disappears while
chosen (unit-tested in `CalendarImportPlannerTest` only), the background worker path (it calls the
same `sync()` as the app start, which was tested), iOS (no reader yet; the screen says so).

NOTE-45: an imported event follows its calendar entry; an edit made to it in MyHealth (time,
duration, type) is overwritten at the next check. Notes and a linked activity are kept.
NOTE-46: hand-made events or planned sessions for the same appointments are not recognised as
duplicates; they have to be removed by hand once.

## Session 33 — 2026-11-11 (emulator, 0.10.1: expected load of calendar events on the Training screen)

BUG-31: a match, soccer training or race from the calendar showed no AU on the Training screen and
was left out of the week's "Planned" total, although the suggester already counted it with the
catalog estimate. Fixed: the event row shows that estimate (`SessionCatalog.estTrimpForEvent`), and
"Planned" adds the events from today on that have no linked activity (`WeeklyLoadBarTest`).

Emulator (synthetic calendar from session 32): a 90 min practice reads "176 AU", an 80 min match
"204 AU", "Planned" 380 AU for the week holding both. PASS.

## Session 34 — 2026-11-11 (emulator, 0.10.2: intensity of calendar events, schema 11)

A calendar event (match, soccer training, race) can carry its own intensity (`calendar_event.intensity`,
`NULL` = the usual one of its type; `MIGRATION_10_11`). It is set per group in More → Calendar import
and per event in the event editor. The load estimate follows it: at the type's usual intensity the
catalog effort, otherwise the level's typical effort (`SessionCatalog.RPE_BY_INTENSITY`); the same
rule now applies to planned sessions saved from the session editor. The suggester seeds the event
with that intensity and estimate.

BUG-32 (since 0.10.0): saving an imported event from the event editor dropped its external source,
so the import listed it as "removed by you" and stopped following the calendar entry. Fixed: the
editor carries the source through (`EventDraftImportedTest`).

Emulator, release build installed over the published 0.10.1 with imported events (synthetic calendar):
- migration 10→11 keeps the events; group cards show "Intensity" at the type's usual level. PASS
- match group High→Max: 80 min match 204→216 AU; practice group Moderate→Low: 90 min 176→108 AU, on
  the group card and on the Training screen; kept after a restart. PASS
- event editor: one practice set to High shows 216 AU; the next import check sets it back to the
  group's setting, it stays imported (no "removed by you"). PASS

Edit and delete from the Training screen: a match / soccer training / race row opens the event
editor (tap, or the "Edit event" button), which also deletes. The import now remembers what it last
wrote per entry (`CalendarImportConfig.written`) and leaves an event alone once the owner changed
it; group settings still reach the untouched ones. Release build over 0.10.1 on the emulator:
- tap a practice on Training → editor; save unchanged: not counted as changed. PASS
- set it to High: 216 AU, kept after an import check and a restart; status "Changed by you…: 1". PASS
- delete it from the same editor: row gone, status "Removed by you…: 1". PASS

NOTE-45 is replaced: an edit to a single imported event is kept; it no longer follows later changes
of the group settings (a moved or cancelled calendar entry still replaces or removes it).

## Session 35 — 2026-11-14 (emulator, 0.10.3: period session kinds, Sleep screen)

Cycle screen → "During my period, suggest": Strength training, Endurance training (runs, rides,
other cardio), Recovery run or spin, Mobility. On every menstrual day (logged or predicted) the
suggester only proposes the ticked kinds: hard constraint `CYCLE_PERIOD_KIND` for the greedy loop and
the pre-placed sessions, and the same check in the active-recovery filler and the rest-day mobility
pass. Matches, races and hand-planned sessions are untouched. All kinds on by default (stored as the
excluded kinds in DataStore, `period_excluded_kinds`); with all on, sessions and inputs hash are
byte-identical to 0.10.2 (`SuggestionEnginePeriodKindsTest`). With one logged period the cycle line
no longer says "log your period to improve this" but "Cycle length assumed to be 28 days until your
next period is logged" (card and suggestion rationale).

Emulator, debug build, period logged to start three days ago (today = cycle day 4):
- all kinds on: a period day gets "Strength upper" (the old behaviour). PASS
- Strength off: that day becomes an easy run. PASS
- Strength and Endurance off: both remaining period days get only a recovery run and mobility;
  strength and intervals move to the days after the period. PASS

Sleep: the Today sleep tile opened Body & Health, whose sleep chart is at the bottom. It now opens a
Sleep screen (newest night with bedtime–wake time, stages and score; 14-night average against the
sleep target; the 14-night bars; one row per night); Sleep is also listed in More. A newest night
older than yesterday is labelled with its date instead of "Last night", on the tile and the screen.
- emulator with synthetic sleep up to four days ago: tile "Tue 10 Nov 6.9 h" → Sleep screen with that
  night, 7.3 h average over 10 nights, chart and list; Back returns to Today; More → Sleep. PASS

Release build (R8) after `tools/connected.sh` (33/33; two Settings tests now scroll More to the
Settings entry, which the new Sleep entry pushes below the fold): fresh onboarding, More → Sleep
(empty state), Cycle card and wording shown, no crash. `tools/verify.sh`: 1176 unit tests, 0 failures.

## Session 36 — 2026-11-21 (emulator, 0.11.0 in progress: P26 video workouts)

### P26.1 — exercise library, schema 12
No visible change. `tools/verify.sh` 1183 unit tests, 0 failures; `tools/connected.sh` 34/34 (new
`migration_11_to_12_keeps_workouts_and_adds_own_exercises`); upgrade from the 0.10.3 release APK with
data onto the new build: Workouts and Exercises open, no crash. PASS

### P26.2 — own exercises
Exercises screen: "Mine" chip and a "New exercise" button that takes the search text as the name.
Editor: name, strength/mobility, muscles by tapping the figure (primary → secondary → off) or by chip
rows (kept disjoint), equipment, pattern ("Not specified" = `OTHER`), timed, one side, notes;
duplicate hint ("Push-ups" = catalog "Push-up") with "Use … instead". Detail: Edit, "Own exercise" /
"Archived" chips. In use → Archive / Restore only; unused → Delete with confirmation. Workout editor
picker: "Create “<search>”" row, and the saved exercise comes back as a new row (nav result through
the previous entry's `savedStateHandle`).

Emulator, debug build:
- Exercises → search "Booty band walk" (no match) → New exercise: name prefilled. Save without
  muscles: error. Figure tap on the lower back: primary; second tap: secondary; chip Glutes:
  primary; equipment Band; Save → detail with glutes primary, lower back secondary, standing figure,
  "Equipment: Band", "Movement pattern: Not specified", "Own exercise". Back → list. PASS
- Mine shows only own exercises. PASS
- Strength workouts → New workout → Add exercise → "Fire hydrant" → Create row → editor (name
  prefilled) → Glutes → Save → back in the workout editor with a "Fire hydrant 3 × 8" row; workout
  saved. PASS
- Fire hydrant → Edit: in use, Archive offered (no Delete). Archive → Restore shown; Mine lists
  "Fire hydrant · Archived"; All hides it. PASS
- Booty band walk (unused) → Edit → Delete exercise → confirm → back to Exercises, gone. PASS
- Found and fixed during the run: `\"` in two strings showed literally (now “ ”); "Used in 1 workout
  rows" reworded.

### P26.3 — list parser, matcher, synonyms (pure, no UI yet)
`ExerciseListParser` (lines, one-line lists split on , • | ; but not "1,5"; bullets, numbering,
chapter timestamps, emoji; seconds / minutes / reps / sets in English and German; per side; SKIP for
warm-up, rest, intro, links, hashtags, sentences; HEADER for rounds / blocks / circuits / "Repeat 3
times" with round counts; a move repeated across rounds merges into one entry). `ExerciseMatcher`
(learned name → exact name or synonym compared without spaces → fuzzy token / spelling /
containment score with equipment bonus; MATCHED ≥ 0.85, CHECK ≥ 0.60, no MATCHED on a tie).
`ExerciseSynonyms`: about 70 catalog ids with English and German names. 46 new tests with invented
lists (`ExerciseListParserTest`, `ExerciseMatcherTest`, `ExerciseSynonymsTest`,
`VideoListEndToEndTest`); every catalog name matches itself as MATCHED. `tools/verify.sh` 1237 unit
tests, 0 failures; iOS metadata compile OK. Known gaps until P26.9: bodyweight squat
("Kniebeugen"), mountain climbers, burpees, jumping jacks are not in the catalog.

### P26.4 — video workouts: link, title, import screen, editor section, list row
`VideoLink` (first URL in shared text; YouTube forms youtu.be / watch / shorts / embed / live / m.
→ one `watch?v=` link keeping `t=`; other sites unchanged), `OEmbedTitleSource` (YouTube oEmbed
title only, nothing else sent; errors → no title), `VideoWorkoutBuilder` (rows: exactly one of
reps / seconds, defaults 30 s or 10 reps, "each side" note, source line kept; kind derived from
set-weighted muscle shares; rebuild keeps id, created time and "Use in suggestions"), the import
screen (step 1 Video, step 2 Check exercises) with `VideoImport` pure helpers, Workouts add menu,
Video chip in the list, Video section in the workout editor. Fixed on the way: the workout editor
reset "Use in suggestions" to on when saving. 24 new tests (`VideoLinkTest`,
`VideoWorkoutBuilderTest`, `OEmbedTitleSourceTest`, `VideoImportTest`). `tools/verify.sh` 1261 unit
tests, 0 failures; iOS metadata compile OK.

Emulator (emulator-5554, fresh install, invented link `youtu.be/AbCdEfGhIj0`, invented list):
- Workouts → + → menu "New workout" / "New video workout". PASS
- Check exercises with empty fields → link, name and list errors. PASS
- List "Warm-up 2 min / Squats 40s / Push-ups 40s / Glute bridge pulses 40s / Mountain climbers 30s /
  Side plank 30s each side / Rest 20s / Repeat 3x", 20 min → Check: "2 matched · 2 to check · 1 not
  found", every row 3 × 40 s (rounds → sets), figure shows the muscles, Kind "Automatic (Full)".
  Title stays empty (example video does not exist), as designed. PASS (p264-c)
- Squats → sheet (suggestions, Search, Create, Not an exercise, sets/seconds) → Search "goblet" →
  Goblet squat → row Matched. PASS
- Mountain climbers → "Create “Mountain climbers” as new exercise" → editor with name prefilled →
  Abs + Shoulders front → Save → back on the check step, "4 matched · 1 to check · 0 not found". PASS (p264-f)
- Save → list row "Full · ▶ Video", "5 exercises · about 20 min". PASS (p264-g)
- Open it → Video section: normalised link, duration 20, Watch video, Check exercises again. PASS (p264-h)
- Check exercises again → earlier hand choices kept by source line. Found: Kind showed a fixed
  "Full"; fixed so a saved kind equal to the derived one reads "Automatic (…)" again. PASS after fix.
- New video workout (Vimeo link) with "Mountain climbers 30s / Squats 40s" → both Matched from the
  names learned on the first save. PASS
- Added "Frog hops 20s" → Save → "Some lines are not matched" dialog (text reworded from "1 lines…")
  → Save anyway → workout with 2 exercises, the line left out. PASS
- Not covered here: the oEmbed title with a real video (no real links in the repo; checked by unit
  test of the parser, live check on the Pixel at release).

### P26.5 — video workouts: Watch, done without the watch, replacement, "Which workout was this?"
`VideoDone` (pure): estimate activity (MANUAL, effort Easy 3 / Moderate 5 / Hard 7 / Very hard 9
as `rpe`, ends now today or starts at noon on an earlier day, mobility kinds → MOBILITY sport);
its load comes from the existing RPE rung of `TrimpCalculator` (RPE_ESTIMATE), no new estimator.
`replacements`: a completed session linked to a MANUAL-only activity is moved to an unlinked
recording of the same day and kind (mobility needs a mobility recording; longest first; one
recording per estimate). `LoadRecomputeService` runs it before computing load, links the
recording and deletes the estimate, so a day never counts twice. `VideoSessions` (domain) /
`VideoSessionService` (data): mark done, done today, link a workout to an activity, release the
estimate on reopen / skip / delete (Training, Day detail, session editor). UI: Watch video on
the Training card, Today plan row and workout editor; `VideoDoneSheet` (minutes + effort) on
Training and Today; "Done today" in the editor's Video section; Workout card + picker on activity
detail. The optional "too easy … too hard" from the plan is left out: the effort covers it.
Seeder: `seed.sh strength [min] [ago]` writes one strength session today. 17 new tests
(`VideoDoneTest`, `VideoSessionServiceTest` incl. recompute replacement, `WorkoutLinkUiTest`);
`tools/verify.sh` 1278 unit tests, 0 failures; iOS metadata compile OK.

Emulator (emulator-5554, invented video workouts from P26.4):
- Plan "Home full body 20" for today → Training card shows "Workout: …", exercises, Watch video. PASS (p265-b)
- Watch video → YouTube app opens with the link (logcat VIEW → com.google.android.youtube). PASS
- Mark done → sheet "Done: Home full body 20", 20 min, effort chips, estimate hint → Hard → Mark
  done → "Completed · Linked", activity "Home full body 20 · 20 min · 42 AU". PASS (p265-c)
- Today plan row shows the workout and Watch video; Load → Muscle load lights chest, shoulders,
  core from the video's exercises. PASS (p265-d, p265-e)
- `seed.sh strength 25 30` + Sync now → day shows only the Health Connect recording (25 min,
  125 bpm, TRIMP 23); the estimate is gone, the session stays completed and linked. PASS (p265-f)
- Second recording (30 min, unplanned) → activity detail "Workout" card "Which workout was this?"
  → Pick workout → Second test → "Workout: Second test"; Training shows a completed linked session
  with Watch video. PASS (p265-g, p265-h)
- Editor → Done today → Moderate → "Saved as done today."; Training shows a third session and the
  estimate "Home full body 20 · 20 min · 30 AU". Reopen → session Planned, estimate deleted, the
  two recordings and their sessions unchanged. PASS (p265-i, p265-j, p265-k)
- Note: emulator had no Health Connect permission after the P26.4 reinstall; granted through
  More → Integrations → Grant permissions (Allow all + past/background access).

### P26.6 — video workouts in suggestions
Video workouts were already in the pool through "Use in suggestions" and their derived kind
(P19 `strengthPool`, `choiceFor`). New: a placed session whose chosen workout is a video takes the
video's minutes (`estimatedMinutes` = stored length, else the computed estimate) and their
catalog estimate instead of the slot's; the rationale line reads "Video workout: … — n exercises,
m min."; the inputs hash adds `:v<min>` per video workout only (no video → byte-identical, all
`sug*` fixtures unchanged). Suggestion review card and Today's suggested row show "Video" and
Watch video. The workout editor no longer prescribes loads for video workouts (no weights, no
progression); built-in substitution never touches them (only `StrengthWorkoutSeeder` materialises).
5 new tests (`VideoSuggestionTest`); `tools/verify.sh` 1283 unit tests, 0 failures; iOS OK.

Emulator (emulator-5554):
- Unchecked "Full body A"; first generate gave no strength at all — this week already held three
  strength sessions from the P26.5 run (cap 2). Settings → Strength cap 5 → Regenerate. PASS
- Mon 23 Nov: Strength full, "Video · 50 min · 90 AU", rationale "Video workout: Second test — 2
  exercises, 13 min." Found: the slot's 50 min kept because that workout has no stored length;
  fixed to use the workout's estimate → "Video · 13 min · 23 AU", Watch video. PASS after fix (p266-b)
- Accept selected → next week, Mon 23 Nov card: "Workout: Second test", Watch video. PASS (p266-c)

### P26.7 — Android share target
`ACTION_SEND text/plain` intent filter on `MainActivity`; `handleImportIntent` turns EXTRA_TEXT +
EXTRA_SUBJECT into `VideoLink.fromShare` and parks it in `graph.pendingVideoLink` (a text share
without a link falls through to the file path as before); `MyHealthNavHost` opens
`VideoImportRoute(url, title)` once a profile exists and clears the slot. `fromShare` now collapses
the spaces left where the link was cut out. 1 new test; `tools/verify.sh` 1284 unit tests, 0 failures.

Emulator (emulator-5554; `am start -a SEND -t text/plain` with the extras the YouTube app sends):
- `cmd package query-activities --brief -a SEND -t text/plain` lists `com.myhealth/.MainActivity`. PASS
- Cold start, text `https://youtube.com/watch?v=AbCdEfGhIj1&si=xyz`, subject "Example core video"
  → New video workout, link `https://www.youtube.com/watch?v=AbCdEfGhIj1`, title and name filled. PASS (p267-a)
- App running, text "Watch this https://vimeo.com/987654 great" → same screen, Vimeo link kept,
  title "Watch this great" (was "Watch this  great" before the fix). PASS (p267-b)
- Not covered: sharing from the real YouTube app (not signed in on the emulator); checked on the
  Pixel at release.

### P26.8 — iOS share extension + signing (code done, CI run pending)
New target `MyHealthShare` (`iosApp/MyHealthShare/ShareViewController.swift`, app-extension,
`com.apple.share-services`, one web URL or text): reads the shared link/text and the item title,
writes them to the App Group `group.io.github.robertscholz22.myhealth` (`sharedText`,
`sharedSubject`), shows "Saved to MyHealth. Open MyHealth to finish the video workout." and closes.
App: `onAppBecameActive` → `consumeSharedVideo` reads and clears the slot → `onSharedText` →
`VideoLink.fromShare` → `pendingVideoLink` → New video workout (same path as Android). Both targets
carry the App Group entitlement. The extension blocks in `project.yml` are marked so the workflow
input `share_extension=false` strips them. Fastfile: creates the App ID `….myhealth.share` and
switches App Groups on for both IDs through the API, signs both targets, and stops before the
build with the exact portal clicks when a profile lacks the App Group (the API cannot create an
App Group or assign one). Debug launch hook `-sharedVideoText` + XCUITest
`testVideoWorkoutFromShare` (share → New video workout filled → list → Check exercises).
Linux: `:shared:compileIosMainKotlinMetadata` OK; YAML of workflow and project (also with the
extension stripped) valid. Not yet run: Swift compile, simulator test, signed TestFlight build.

### P26.9 — home-workout moves in the catalog
23 bodyweight moves appended after the mobility half (`ExerciseCatalogHome.kt`): bodyweight /
sumo squat, squat jump, side and curtsy lunge, single-leg glute bridge, donkey kick, fire hydrant,
clamshell, knee / diamond / pike push-up, mountain climbers, plank shoulder taps, crunch, bicycle
crunch, lying leg raise, flutter kicks, superman, burpee, jumping jacks, high knees, skater jumps.
English and German synonyms (e.g. Kniebeugen, Hampelmann, Bergsteiger). Each plays the nearest
existing clip; bespoke clips stay a later animation task. They are excluded from equipment
substitution (`ExerciseCatalog.HOME_IDS`), so "my equipment" materialises built-ins exactly as
before; every earlier list position is unchanged. Tests: `HomeExercisesTest` (4); matcher /
end-to-end / import tests that used these moves as "not found" examples now use "Bear crawl" /
"Inchworms". verify: 1288 unit tests, OK; iOS metadata compile OK.

Emulator (emulator-5554), invented list via share → New video workout:
- "Jumping jacks 40s, Burpees 30s, Mountain climbers 40s, Kniebeugen 45 Sek, Fire hydrants 30s
  each side, Bicycle crunches 40s, Bear crawl 30s" → 6 matched · 0 to check · 1 not found (Bear
  crawl), body figure shows chest/abs/quads/glutes. PASS (p269-a, p269-b)
- Exercises → search "burpee" → detail plays the jump clip, chest + quads primary. PASS (p269-c)

### TestFlight 0.11.0 (210) and the keyboard fix on "New video workout"
- Simulator run 44940412665 (d395c46, with the share extension): 5/5 UI tests incl.
  `testVideoWorkoutFromShare`. PASS
- Version 0.11.0 (210). TestFlight run 44944626378 failed: the Fastfile read `project.yml` from
  `fastlane/` (lane code runs there) → now looks in `../` too. Run 44947813963
  (`share_extension=false`) uploaded build 210. PASS
- That run's simulator job showed a real problem: while typing the list, the whole view shifts
  up, the tab bar covers "Check exercises" and Return only adds a line, so there was no clear way
  on. Fix: "Done" in the list's hint row while it has focus, tap on empty space clears focus,
  "Check exercises" also in the top bar. Emulator: Done shown above the keyboard (p269-d), tap →
  keyboard hidden, top-bar action visible (p269-e); tap on empty space hides the keyboard; top-bar
  "Check exercises" → 2 matched. PASS. The UI test now uses Done + the top-bar action.
- iOS simulator run 44952779515 (36dbdce): 5/5 UI tests. In `testVideoWorkoutFromShare` the list's
  Done closes the keyboard (71: both "Check exercises" visible), the top-bar action opens the check
  step with "3 matched · 0 to check · 0 not found" (72 tree; the image lags one frame). PASS
- Build 211 (0.11.0, keyboard fix), run 44958800109: attempt 1 failed on runner limits (Kotlin
  release link `Java heap space`/exit 137; photo-picker miss in `testScanFromPhoto`); attempt 2:
  simulator 5/5 and build 211 uploaded to TestFlight. PASS

### Release 0.11.0 (versionCode 211)
- main fast-forwarded to the P26 branch; verify OK (1288 unit tests); `tools/connected.sh
  emulator-5554`: 34/34 instrumented tests. Tag v0.11.0, GitHub release with MyHealth-0.11.0.apk.
- Owner's phone: JSON backup before the install, release asset signer equal to the installed app's,
  `install -r` → 0.11.0 (211), app opens, no crash. Backup after the install: schema 12, the two new
  tables present and empty, the same row counts; only `dailyLoad.computedAtMillis` differs. PASS

## Session 37 — 2026-11-27 (emulator + Firebase emulator, 0.12.0 in progress: P27 family sharing)

### P27.1–P27.3 — tables, rules, client
`tools/verify.sh` green after each task. `tools/firestore-emu.sh test` (Firebase Auth + Firestore
emulators, project `demo-family`): `FirestoreRulesEmulatorTest` 4/4 — no reading without the join
code, a member cannot overwrite or delete another member's item, owner change refused.

### P27.4–P27.6 — service, screens, lists
- `ShareServiceEmulatorTest` 5/5 with two simulated phones ("Me", "Anna") on the emulators: import
  of a recipe and a workout with dependencies, Anna's own ingredient with the same barcode kept and
  used, an update keeps her favourite, a copy is left alone by the author's update, Anna's copy shares
  as hers, stop sharing → gone, leave keeps content, wrong join code → 403 and nothing stored,
  rejoining keeps the author. PASS
- Android emulator (debug build) against `tools/firestore-emu.sh serve`, Anna seeded by
  `ShareWalkthroughSeed`: FS1–FS11 of WORKFLOWS §18b. PASS. Found and fixed: the create guide's fields
  had no Next key, so the keyboard hid the following field.
- `ShareUiStateTest`: rows, filters, "Update all" count, creator order. PASS
- Found and fixed: the creator filter "Me" outlived Leave → Join. The new uid matched nothing, and
  with only Anna left there were no chips to clear it, so the library looked empty ("Nothing in the
  library yet"). A creator filter now applies only while that creator is listed (`activeAuthor`),
  and Leave resets the filters; regression test in `ShareUiStateTest`. Emulator: join the library
  seeded by `tools/share-seed.py` → Anna's 5 items listed; recipe → Import → "Imported 3". PASS

### Instrumented tests
`tools/connected.sh emulator-5554`: first run 1 failure in `migration_12_to_13_adds_the_share_tables_and_keeps_content`
— a second link with the same share id was accepted silently (Room `@Upsert` turned the unique-index
clash into an update of nothing). `ShareDao.upsertLink` now checks and refuses; rerun 35/35. PASS

### iOS
`:shared:compileKotlinIosSimulatorArm64` OK (text share sheet needed the popover import and opt-in).
- ios.yml now starts the Firebase emulator on the macOS runner and seeds "Anna" with
  `tools/share-seed.py`. Run 45986942129: `testFamilySharingJoinAndImport` passed (join as Alex →
  "Members: Anna, Alex" → Recipe → Import → preview "2 ingredients" → "Imported 3", status
  Imported; screenshots 80–88), but as the alphabetically first test it finished onboarding before
  `testOnboardingToTodayAndRelaunch`, which then failed. Renamed to
  `testSharedFamilyLibraryJoinAndImport`; run 45994575430 (50aebdc): 6/6 UI tests. PASS

### Real Firebase project (the owner's, Spark plan)
The owner created the project with the in-app guide (console steps on a computer; the rules from
the emulator's guide published unchanged). Android emulator (debug build) as "Me", "Anna" scripted
with `tools/share-seed.py --code` over the production endpoints. Project id, key and code are in
`docs/private/` only.
- Create → project ID + web API key → Connect: "Connected as Me", library listed. PASS
- Anna joins with the connection code and shares 5 items; Refresh → "Members: Me, Anna", all
  "Import". Recipe → Import (Skyr reuses the emulator's row with the same barcode, Blueberries
  imported); workout → "Imported 2" (with Side plank reach). PASS
- My copy "Based on Berry skyr bowl by Anna" → Share with family → "Shared with your library". PASS
- The published rules: Anna changing or deleting my item → 403, a stranger with project id and key
  but without the join code cannot read items or members or join → 403 (its account deleted
  afterwards). PASS
- Anna updates her recipe → Refresh → "Update available", "Update all (1)" → updated. PASS
- Anna stops sharing her workout → it leaves the library; on the emulator "By Anna · no longer
  shared", Make my copy offered. PASS
- Found and fixed: "Update all" reported "Imported 1, updated 1" for one recipe — the ingredient
  that reuses my row with the same barcode was counted as imported. Now it counts as neither
  (`ShareServiceEmulatorTest` adjusted; Firebase emulator suites 4/4 and 5/5).

### Release 0.12.0 (versionCode 212)
- Test content removed from the owner's library before the release: Anna's items, my shared recipe,
  both members and all test accounts; a temporary member found 0 items and no other members, then
  removed itself.
- `tools/verify.sh` OK; `tools/connected.sh emulator-5554` 35/35. main fast-forwarded to the P27
  branch; tag v0.12.0, GitHub release with MyHealth-0.12.0.apk (signer 1e4276d0…, the installed app's).
- Run 46011311926 (main, `testflight=true`, `share_extension=false`): simulator 6/6 UI tests incl.
  `testSharedFamilyLibraryJoinAndImport`; build 212 uploaded to TestFlight. PASS
- Owner's phone: JSON backup before the install (schema 12, 3825 rows), release asset equal to the
  build (sha256 6d460343…) and signed like the installed app, `install -r` → 0.12.0 (212), app opens
  on Today, More lists Family sharing, no crash. Backup after the install: schema 13, the same row
  counts, the share tables present and empty; only `dailyLoad.computedAtMillis` differs. PASS

## Session 38 — 2026-11-28 (emulator + local relay, 0.13.0 in progress: P28 AI planning)

### P28.1–P28.3 — rules, tables, relay
`tools/verify.sh` green after each task (1411 unit tests at the end). `AiOpPlannerTest` 27,
`AiSnapshotBuilderTest` 7, `AiConnectionCodeTest` 7 (one decodes a code printed by the relay's
script), migration 13 → 14 in `MigrationSqlTest` and on the emulator (`tools/connected.sh`).
Relay: `npx vitest run` 16/16 in workerd — registration key, snapshot limits, OAuth pairing with a
wrong and a reused code, tool hints, a week planned and queued, scope refusals with reasons,
applied ops in the view until the next snapshot, space isolation, disconnect, daily limit.
`wrangler deploy --dry-run`: 305 KB gzipped. The test snapshot is written by the Kotlin builder
(`AiRelayFixture`), so both sides share one wire format.

### P28.4–P28.6 — sync, screen, end to end
- `AiSyncServiceTest` 10/10 against a MockEngine relay: apply + links + log, rejections, a lost ack
  not applied twice, Undo of a whole batch, a session done meanwhile left alone, groups off, a wiped
  space, disconnect, pairing, a relay error kept as the last error. PASS
- Android emulator (debug build) against `tools/relay-dev.sh`, the AI played by
  `relay/scripts/mcp-client.mjs`: AI1, AI3–AI8 of WORKFLOWS §18c. PASS. Found and fixed: the OAuth
  library refused the emulator's http origin `10.0.2.2` (500 on register) — dev http hosts now use
  the loopback metadata; the intro showed `AI\'s` (Compose resources need no escape); the AI was told
  "turned off" for a group that was on but had no data.
- iOS: `compileKotlinIosSimulatorArm64` on Linux green; linking and the simulator run go with the
  release build (ios.yml).

### P28.6a — video workouts by the AI
- `AiOpPlannerTest` op30–op32 (link normalised, title / minutes / source text / source lines kept,
  http / non-links / stray video fields refused, update adds, keeps and removes the video),
  `AiSyncServiceTest` as11 (a relay-shaped op becomes a video workout, the snapshot carries its link and
  minutes, Undo removes it), relay vitest 17/17 (new: video workout created, read back, queued, removed,
  bad fields refused). `tools/verify.sh`: 1415 unit tests, VERIFY OK.
- Emulator against `tools/relay-dev.sh`: the stand-in AI searched the library, created "Donkey kick
  pulse", a video workout with Glute bridge + it (youtu.be link, 20 min) and a session on Monday →
  opening AI planning applied 3 changes ("New video workout: …"); the week board shows the workout's
  moves, "Planned with AI", 20 min and "Watch video", which opens the YouTube app at the normalised
  link; `list_workouts` then shows `https://www.youtube.com/watch?v=…`. PASS (WORKFLOWS AI10)

### P28.7 (first part) — the owner's relay and Claude
- The owner deployed the relay to their Cloudflare account (free plan). `setup.mjs` stopped at its
  reachability check because the new workers.dev address refused TLS for ~90 s; fixed so the check
  only warns. Emulator connected with the real code, Claude paired ("Paired: Claude").
- Claude planned two weeks: 6 exercises, 2 workouts, 4 sessions → 12 applied, 0 rejected; then a
  workout from a YouTube video (10 more exercises, the video workout, a session tomorrow) → 13 applied,
  0 rejected. Board shows "Planned with AI", the moves and "Watch video". PASS
- Muscle check of the 17 exercises Claude made (from the emulator's database): 15 right, 2 near
  misses for lack of a hip-flexor group (Deep lunge stretch with glutes as primary). No duplicates of
  catalog exercises. → P28.6b.

### P28.6b — exercise corrections
`AiOpPlannerTest` op33–op34, `AiSyncServiceTest` as12 (snapshot source / byAi / editable / notes, a
family member's exercise refused, change logged as "Changed exercise: … (muscles)", Undo restores the
exercise), relay vitest 18/18. `tools/verify.sh`: 1418 unit tests, VERIFY OK; iOS compile green.
- With Claude on the owner's redeployed relay ("check the muscle groups of the exercises you created"):
  3 corrections applied at app start, 0 rejected — Deep lunge stretch quads / glutes, adductors;
  Barbell floor press chest, triceps / front shoulders; Cossack squat glutes, quads, adductors /
  hamstrings. Only AI-made exercises touched; the log keeps the old values for Undo. PASS (AI11)

### Release 0.13.0 (213)
- `tools/verify.sh` on the release commit: 1418 unit tests, VERIFY OK. main fast-forwarded to the P28
  branch; tag v0.13.0, GitHub release with MyHealth-0.13.0.apk (signer 1e4276d0…, the installed app's).
- Owner's phone: JSON backup before the install (schema 13, 3853 rows), release asset equal to the
  build (sha256 b89e2671…) and signed like the installed app, `install -r` → 0.13.0 (213), app opens,
  More lists AI planning (not connected), no crash. Backup after the install: schema 14, the same row
  counts, the AI tables present and empty; only `dailyLoad.computedAtMillis` differs. PASS
- iOS run 46154408543 (p28 branch, `testflight=true`, `share_extension=false`): simulator UI tests green;
  build 213 signed and uploaded to TestFlight. PASS


## Session 39 — 2026-11-30 (emulator + local relay, 0.14.0 in progress: P29 my weights)

### P29.1–P29.5 — model, ladder, progression, DB v15, screens, AI
- Unit tests: `EquipmentWeightsTest` 5, `LoadLadderTest` 10 (a 20 kg bar with 2 × 1.25 / 2.5, 4 × 5,
  2 × 10 / 15; pair vs single with shared plates; kettlebell pair; fractional plates; caps; every
  breakdown sums back to its load), `ProgressionLadderTest` 7 (16 → 20 kg bell, reps past the range at
  the top, capped level unchanged, `null` ladder = the old results — `ProgressionEngineTest` untouched),
  `MigrationSqlTest` 14 (14 → 15), `AiWeightsOpTest` 8 (set_weights replace / remove / refusals, place,
  rounding, update on rows or place only, relay JSON round trip), `AiSyncServiceTest` as13 (apply, log,
  rounding note, Undo), `LoadHintTest` 8. 1458 unit tests, 0 failures.
- Relay: `npx vitest run` 25/25 — set_weights answers with the possible loads, refusals, workout loads
  rounded with their messages, place on workouts, an older phone's note, and parity: the relay's
  ladder equals the lists the Kotlin snapshot builder writes into the fixture (`AiRelayFixture`).

### P29.6 — emulator end to end (debug build, `tools/relay-dev.sh`, `mcp-client.mjs` as the AI)
The emulator was connected to the owner's real relay (Claude paired). A normal Disconnect would
delete that space, so the state was saved as emulator snapshot `p29_before_e2e`, the app was
disconnected offline (airplane mode), connected to the local relay, and the snapshot loaded again
afterwards ("Paired: Claude", sync against the real relay OK).
- get_equipment shows the phone's weights (home bar 2 × 5, 2 × 10; gym none). set_weights for home
  (bar + 12 plates, 2 kg handles + 12 plates, kettlebells 8 / 12 / 16 / 24) answers with the possible
  loads; an invalid count is refused before it is queued. PASS (AI12)
- create_workout "AI home strength" with 61 / 13 / 21 / 17 kg: the relay answers
  `loadsRounded` 60 / 12 / 19.5 / 16; Sync now → "Synced: 2 applied, 0 rejected"; the log says "loads
  rounded to my weights: Barbell back squat 61 → 60 kg, …"; get_sync_status gives the same reason; the
  workout list shows it at Home with 60 / 12 / 2 × 19.5 kg. Settings: "Home: Barbell, Dumbbells,
  Kettlebells · Gym: fixed steps"; My weights shows the AI's values, kettlebells "Possible: 8, 12, 16,
  24 kg". PASS (AI13, ST15)
- Set log (Training → ⋮ → Mark done): "20 kg bar + each side: 5 + 2.5 + 1.25", "2 kg handle + each
  side: 2.5" and "… 5 + 1.25", "Next: 16 kg", "Heaviest here" at 24 kg. Found and fixed: the plate
  1.25 read "1.2" (`formatLoadKg` rounded to one decimal; now whole grams), and My weights showed 2.5 as
  "2.50" (`decimalsFor`). The prefilled loads come from the progression level (P16.2), not the
  workout row (37.5 kg squat vs 60 in the workout) — as designed. PASS (ST17)
- Top of the weights: the AI cut the home kettlebells to 8 / 12; Too easy on the swing twice →
  "Next time: … Kettlebell swing 3 × 12 @ 12 kg", then "3 × 14 @ 12 kg" (range 8–12). PASS (ST18)
- Undo: on the 8 / 12 change → home bells back to 8 / 12 / 16 / 24; on the first batch → "2 changes
  undone", My weights back to the owner's own (bar 2 × 5, 2 × 10, the rest off), the AI workout gone,
  its two sessions kept without it. Found: "1 changes undone" → own singular string. PASS (AI14)
- Workout place: the list's "Where: Home / Gym" chips; a new workout starts at Home once home weights
  exist, with the explanation; Gym can be chosen. PASS (ST16)
- Instrumented (`tools/connected.sh emulator-5554`): 37/37 after one test fix —
  `WorkoutScreenTest` waited for the first exercise row, which the taller editor header (place row) now
  keeps below the fold; the test renames first and scrolls to the row.

### P29.7 — what I log sets the level; the workout follows
Owner's question: the AI's workout said 60 kg, the set log showed the 37.5 kg level, and only the
feedback moved the level. Decisions: "workout follows you", "reps, then weight".
- Unit tests: `SessionProgressTest` 13 (the logged load counts, not the stored level; Hard keeps the
  best set at the heaviest load; Too hard 60 → 57.5; Too easy +2 reps, then 62.5 kg × 5 at the top of
  5–8; gaps from the stored level; bodyweight and holds; a load typed above the weights; an odd load
  floored; a 100 kg gym level holds through a 62.5 kg home session while the session gives 62.5 × 10;
  the workout follows with sets kept, loads rounded to the place, nothing written when nothing
  changed, an exercise twice and a bodyweight row untouched), `SetLogUiStateTest` slui04 (the set log
  starts from the row). 1472 unit tests, 0 failures; relay vitest 25/25; `compileKotlinIosSimulatorArm64` OK.
- Emulator (local relay, same offline-disconnect procedure as above): the AI set the home weights,
  created "AI home strength" (squat 3 × 5 @ 60, swing 3 × 10 @ 16, goblet squat 3 × 10 @ 12, push-up
  3 × 10, plank 2 × 40 s) and scheduled it today; no levels existed. Mark done: the set log showed
  60 kg × 5 with "20 kg bar + each side: 15 + 5". Too hard / Too easy / 12 reps + Hard / Easy / Easy →
  "Next time: Barbell back squat 3 × 5 @ 57.5 kg; Kettlebell swing 3 × 12 @ 16 kg; Goblet squat
  3 × 12 @ 12 kg; Push-up 3 × 11; Plank 2 × 45 s"; the card read the same. PASS (ST19)
- The AI after Sync now: get_workout 57.5 × 5, 16 × 12, 12 × 12, 11, 45 s; get_training_status
  progress the five levels with TOO_HARD / TOO_EASY / HARD / EASY / EASY. update_workout to 4 × 5 @
  55 kg → "Synced: 1 applied, 0 rejected"; Reopen → Mark done starts at 55 kg × 5, 4 sets. PASS (AI16)
- A video workout's Mark done is the P26 effort dialog (no set log), so it never follows; the
  repository's video and family skips are covered by the instrumented `StrengthFollowRoomTest`.
- Instrumented (`tools/connected.sh emulator-5554`): 40/40, with `StrengthFollowRoomTest` rf01–rf03
  on Room (the workout follows; a video workout and a family member's keep their rows; a 100 kg gym
  level holds through a home session at 67.5 kg × 8 Too easy while the home workout goes to 67.5 × 10).

### P29.8 — bodyweight reps go on past the range
- Unit tests: `ProgressionEngineTest` pg08 (push-ups 12 → 14 Too easy, 13 Easy, 23 → 24, 24 stays,
  30 logged stays 30, Hard keeps 18, Too hard 18 → 16) and pg09 (a 75 s hold logged stays 75 on Easy);
  `SessionProgressTest` sp10 (push-ups 12 → 14 through a session; 30 swings at the heaviest bell stay
  30). 1473 unit tests, 0 failures; `compileKotlinIosSimulatorArm64` OK.
- Emulator (offline, then snapshot `p29_before_e2e` loaded again and the build reinstalled — "Paired:
  Claude", synced): a new session with Full body A, push-ups logged 3 × 12 with Too easy → "Next
  time: … Push-up 3 × 14 …", the card "Push-up 3 × 14". PASS (ST20). Instrumented tests not rerun
  (engine-only change; P29.7's 40/40 run stands).

### P29.9 — no pair is assumed (2026-12-01)
- Owner, after entering one kettlebell of each size: the app assumed pairs. Cause: every kettlebell
  exercise but the swing (and every own/AI one) counted as a pair, and the AI's `kettlebellPair` list
  fell back to the single bells under the pair name.
- Unit tests: `LoadLadderTest` ll11 (an AI kettlebell exercise uses 1, an own dumbbell one 2; one bell
  of each size and one handle → only `dumbbellSingle` / `kettlebellSingle`; strict pair ladders null,
  the engine's fallback kept; a 16 kg pair → `kettlebellPair` [16]). 1474 unit tests, 0 failures;
  `compileKotlinIosSimulatorArm64` OK. Relay vitest 26/26 (new: no pair list without a pair; an AI
  "Suitcase carry" with a kettlebell lists implements 1); the shared fixture is unchanged.
- Emulator (offline, then snapshot `p29_before_e2e` loaded again and the build reinstalled): My
  weights › Home › Dumbbells, a 10 kg pair → "In pairs: 10 kg"; Pieces 1 → "In pairs: nothing yet",
  "One at a time: 10 kg". PASS (ST21).

### Release 0.14.0 (214)
- iOS run 46480425548 (p29 branch, simulator only): attempt 1 failed in the family-join test because
  the CI Firestore emulator did not answer the items list within 10 s (NSURLError -1001, P29 does not
  touch joining or listing); the rerun of the failed job was green, all 6 UI tests. PASS
- `tools/verify.sh` on the release commit: 1473 unit tests, lint, release build, VERIFY OK. main
  fast-forwarded to the P29 branch; tag v0.14.0, GitHub release with MyHealth-0.14.0.apk (sha256
  63129215…, signer 1e4276d0…, the installed app's).
- Owner's phone (2026-12-01): JSON backup before the install (schema 14, 3864 rows), the downloaded
  release asset equal to the build, `install -r` → 0.14.0 (214), app opens, no crash. Backup after:
  schema 15, the same row counts; differences only `strengthWorkout.place` (all GYM, as planned),
  `dailyLoad.computedAtMillis` and `aiConfig.lastSyncAtMillis`. Settings › Strength › My weights opens
  with Home / Gym, every kind "Off: fixed steps". The relay's `phoneSyncedAt` equals the phone's last
  AI sync (old relay, before the redeploy). PASS
- Open: the owner redeploys the relay, then AI15 (Claude sets the real weights). TestFlight not asked.

### Release 0.14.1 (215)
- `tools/verify.sh` on the release commit: 1474 unit tests, lint, release build, VERIFY OK. main
  fast-forwarded; tag v0.14.1, GitHub release with MyHealth-0.14.1.apk (sha256 da30426d…, signer
  1e4276d0…).
- Owner's phone (2026-12-01): JSON backup before the install (schema 15, 3866 rows), the downloaded
  asset equal to the build, `install -r` → 0.14.1 (215), app opens, no crash. Backup after: the same
  rows; only `aiConfig.lastSyncAtMillis` and `dailyLoad.computedAtMillis` differ. My weights: kettlebells
  "Possible: 4, 6, 8, 12, 20, 32 kg" (one of each), dumbbell pairs from the two handles. PASS
- Real relay after the owner's redeploy (read-only checks): `get_equipment` lists `kettlebellSingle`
  and no `kettlebellPair`, with the new note; `list_exercises` shows the AI's kettlebell "Suitcase
  carry" with implements 1. PASS
- iOS run 46611670260 (tag v0.14.1, `testflight=true`, `share_extension=false`): simulator UI tests
  green; build 215 (0.14.1) signed and uploaded to TestFlight. The main push run 46609094678
  (simulator only) green too. PASS

### P30 — session screen (2026-12-01)
Owner, using an AI-planned strength session for the first time: tapping it in the calendar did
nothing; no exercise order, sets, reps, weights or ticks. Decisions: feedback after each exercise,
rest timer + screen stays on, supersets as notes for now; during the test: the rest timer and its
vibration can be switched off.
- Unit tests: `SessionSetsTest` ss01–ss11 (slots for an exercise twice; old shared-index logs fill
  the free slots, the rest become extra rows; planned numbers from the row, the level fills a missing
  load (the old slui04); carry-over only to the card's later unticked sets; rest 90 s by default, none
  after a warm-up without rest; Finish with nothing ticked logs every set rated Hard, after ticking
  only the ticks with the ratings given, nothing to log only marks done; load steps on the place's
  weights; "Next time" names the row's number of sets and leaves out an exercise that is in the
  workout twice), `SetLogUiStateTest` (the 3 `nextTimeDetails` tests left). `tools/verify.sh`: 1483
  unit tests, 0 failures, lint, release build, VERIFY OK.
- Instrumented (`tools/connected.sh emulator-5554`): 41/41, new `StrengthFollowRoomTest` rf04 (ticks
  upserted and deleted one by one and observed per session, the rating on the rows, Finish sets the
  levels once and the workout follows, finishing again gives the same levels).
- Emulator (debug build, airplane mode on; snapshot `p29_before_e2e` loaded afterwards and the build
  reinstalled), on the owner's AI upper-body workout synced earlier (warm-ups without rest, push-ups
  twice, supersets as notes, 31 sets):
  - Calendar › Week › tap the session → the screen with title and date, lock, menu, intensity, target
    line, "Planned with AI", Why, the workout's name, place and minutes, notes with Show more, the
    cards in order with their notes and level-filled loads, "0 of 31 sets". PASS (ST22, CA12)
  - Tick a set → "Rest 1:14" bar with +15 s / Skip, "1 of 31 sets", `dumpsys window` KEEP_SCREEN_ON;
    at zero `dumpsys vibrator_manager` logs a 600 ms vibration from the app. PASS (ST23)
  - Edit set 2 (one rep fewer, one load step up) → ticked with those numbers, sets 3–4 take them.
    PASS (ST24)
  - The warm-up push-up ticked: no rating there; C1's tick-all → "How did it feel?" under C1 only;
    Too easy stored on all four push-up rows. Found and fixed: the chosen button could not be seen on
    a finished card (its tonal fill on the cyan secondary container) → a finished card uses the green
    primary container and the chosen button is solid green; the edit dialog's ± buttons green too.
    PASS (ST25)
  - `am force-stop`, open again → ticks and the rating still there. PASS (ST26)
  - Finish → only the overhead press asked (Hard preselected), "Log the 25 sets not ticked" off →
    Save → its level and the workout row followed (sets kept), the push-up rows untouched (in the
    workout twice), session done. Found and fixed: "Next time" counted the ticked sets ("2 × …" for a
    4-set row) and named the push-ups at a level their rows do not take → `nextTimeRows`, now
    "Next time: Overhead press 4 × …". Read-only view ("Not done", "Felt: Too easy", Reopen); Reopen →
    Finish → Save → the same levels. PASS (ST27)
  - Training ⋮ › Mark done on another workout session → the screen with the Finish sheet, "Log the
    29 sets not ticked" on → Save → 29 logs, ratings Hard and the one Easy, that row followed. Day
    detail (month › day): tap → the screen; ⋮ › Mark done → sheet with all 31. Today: after Reopen,
    Done → the sheet. PASS (ST8, DD3, TR6, TD5)
  - Video session (Training card tap): rows without ticks, Watch video, no rest switches in its menu,
    Mark done → effort sheet → "Completed · Linked", Open the recording → the activity. A test interval
    run written into the emulator DB (warm-up, 5 × 1 km with recovery, cool-down): every step, zone
    chip, Mark done; ⋮ › Delete → confirm → back to Today, gone. PASS (ST28)
  - The owner's note during the test (rest timer and vibration must be switchable) → Settings ›
    Workout sessions and the session's ⋮. Vibration off: a 60 s rest ran out with no vibration
    logged; timer off: a tick ("2 of 31") started no rest and the vibration switch was greyed; on
    again: "Rest 1:13". PASS (ST29, SE9)
- Note: Calendar and Training keep their own back stacks — a tab shows the session screen again
  when it was left open there (standard bottom navigation).

### P30.6 — warm-ups are not rated (2026-12-01)
Owner, after the session-screen test: warm-ups should not be rated at all; a real per-row switch
rather than reading the note.
- DB v16: `isWarmup` on workout rows and logged sets; the migration marks rows whose note starts
  with a warm-up word. Unit: `MigrationSqlTest` (exported v16 SQL, the statements, the chain 1–16),
  `SessionSetsTest` ss12 (warm-up cards never rate, Finish asks only about working exercises, its
  extra sets keep the flag, a rating on a warm-up set does not count) and ss13 ("Next time" leaves
  warm-ups out and names the working push-ups), `SessionProgressTest` wf05 (a warm-up row keeps its
  numbers and is not a second row), `WorkoutEditUiStateTest` swui07, `SharePayloadsTest` sh09 (a
  workout without warm-ups keeps its payload), `AiOpPlannerTest` op30, `AiSnapshotBuilderTest` sn05;
  relay vitest "passes a warm-up row on to the phone" (27/27). `tools/verify.sh`: 1489 unit tests,
  0 failures, VERIFY OK.
- Instrumented (`tools/connected.sh emulator-5554`): 43/43 — `migration_15_to_16_marks_noted_warm_ups`
  (real SQLite: four warm-up spellings marked, a superset note and no note not, an old log stays a
  working set) and `StrengthFollowRoomTest` rf05 (a warm-up set keeps no rating, the level and the
  followed row come from the working sets, the history leaves the warm-up out).
- Emulator (snapshot `p29_before_e2e`, airplane mode on, build installed over v15): the migration
  marked exactly the five warm-up rows of each of the owner's two AI workouts and none of their
  working rows. Session: warm-up cards read "Warm-up · …"; ticking them turned them green with no
  rating (rest 0 → no rest bar; the warm-up push-up's own rest ran); the working push-ups asked
  "How did it feel?" → Easy; Finish asked about nothing else → Save. Database: five warm-up logs
  flagged without feedback, the push-up level from the working sets only, no level for the
  warm-up-only exercises, the working push-up row followed and the warm-up push-up row kept its
  numbers. Editor: the Warm-up switch shows the row's flag; switched off and saved → only that row
  changed. Snapshot loaded again and the build reinstalled. PASS (ST30)

### Release 0.15.0 (216) — 2026-12-01
- `tools/verify.sh` on the bumped version: 1489 unit tests, 0 failures, lint, release build; the
  release APK reports versionCode 216 / 0.15.0. Tag `v0.15.0`, GitHub release with
  `MyHealth-0.15.0.apk` (downloaded asset = local build, sha256 acedf605…; signer 1e4276d0…, the
  same as the installed app).
- Owner's Pixel (on request, the only session working while it was attached): JSON backup on the
  phone (4104 rows, schema 15) → `adb install -r` of the downloaded asset → app opened (database
  v15 → v16) → second backup: 4104 rows, schema 16; differences only the new `isWarmup` on workout
  rows (20 true: the five warm-up rows of each of the owner's four AI workouts, none of their
  working rows, 0 mismatches against the notes), the daily-load timestamps and the AI sync time.
- AI connector (read only): after the phone's next sync get_workout shows `warmup: true` on the
  warm-up rows and nothing on the working rows.
- TestFlight build 216 from the tag: `gh workflow run ios.yml --ref v0.15.0 -f testflight=true
  -f share_extension=false` (run 46670651934).
  Uploaded on attempt 2: attempt 1 failed twice over (no hosted macOS runner acquired for one job;
  the simulator's HealthKit sheet timed out in `testSyncAppleHealth`), both passed on the rerun.

### P31 — strength load from the sets (2026-12-01)
Owner: a planned strength session got about a third of its planned AU from the watch's heart rate;
the load should follow the exercises, weights and reps, and the effort his ratings.
- Unit: `StrengthLoadTest` sl01–sl12 (a set's AU, pattern factors, ratings relative to the plan's
  effort, the plan's effort from type and intensity, planned vs logged — done as planned and rated
  Hard = the planned AU, unrated sets against their row (Epley, capped), a typed RPE, slots across
  rows, a set the workout lost, only strength workouts with rows), `TrimpCalculatorTest` st01–st04
  (sets beat heart rate, no MISSING_HR with a watch, typed RPE > plan effort > sport default, sets
  ignored outside strength), `StrengthLoadRecomputeTest` (the real recompute with fakes: a watch
  recording of a planned session counts its sets, without sets the plan's effort × minutes, without a
  plan the strength default, an older strength session scored by heart rate is rescored once while
  runs stay, Finish without a watch counts the sets, a recording synced after Finish replaces the
  stand-in and keeps the AU, a planned session carries its workout's AU, a workout edit re-estimates
  only still-planned sessions), `SessionSetsTest` p31 (the stand-in's minutes). Relay vitest 27/27,
  `tsc` clean. `tools/verify.sh`: 1514 unit tests, 0 failures, lint, release build, VERIFY OK.
- Instrumented (`tools/connected.sh emulator-5554`): 45/45, new `StrengthLoadRoomTest` sl01 (stored
  set AU, a workout edit re-estimates the open session without changing its stamp, a done one stays)
  and sl02 (the linked-session lookup; the rescore query finds strength scored by heart rate and one
  scored by effort although its session has logged sets — not one without sets, not a run, not one
  scored from sets).
- Emulator (snapshot `p29_before_e2e`, airplane mode on, debug build installed over 0.13.0; snapshot
  loaded again and the build reinstalled afterwards):
  - App start: the planned strength sessions running a workout took their sets' AU (the owner's AI
    upper- and lower-body sessions both dropped from the duration estimate), their change stamps
    unchanged; the two video-workout sessions kept theirs. The seeder's three strength recordings
    without a planned session moved from heart rate to `RPE_ESTIMATE` (strength default × minutes).
  - Today's AI session → Finish → all sets as planned, Hard → Save: "Completed · Linked", Open the
    recording → a Manual stand-in of the planned minutes with "TRIMP … (from your sets)" equal to the
    planned AU; RPE 8 on it → the working sets at 8, the warm-ups unchanged, still "from your sets"
    (the screen shows the new value once the background recompute is done). PASS (ST31)
  - The next day's session finished the same way, then the seeder wrote a 60-minute strength
    recording with heart rate 105–145 → Sync now → the session is linked to the recording, the
    stand-in deleted, and the recording scored `STRENGTH_SETS` with the stand-in's AU. PASS (ST32)
  - New session: Strength, Full body A → "Estimated load 67 AU" (by hand from its six rows: 67.07);
    intensity High → 89 AU (effort 8 instead of 6); Save → 89.42 stored, the week's Planned bar
    +89. Full body A's goblet squat 3 → 5 sets → Save → the session 101.52 (+2 × 6.05), its change
    stamp unchanged. PASS (ST33)
- iOS CI on the branch (run 46899207785): simulator job green.

### Release 0.16.0 (217) — 2026-12-02
- `tools/verify.sh` on the bumped version: 1514 unit tests, 0 failures, lint, release build; the
  release APK reports versionCode 217 / 0.16.0. Tag `v0.16.0`, GitHub release with
  `MyHealth-0.16.0.apk` (downloaded asset = local build, sha256 f713bc27…; signer 1e4276d0…).
- TestFlight build 217 from the tag: `gh workflow run ios.yml --ref v0.16.0 -f testflight=true
  -f share_extension=false` (run 46910830839).
  Uploaded on attempt 1; the simulator job failed there (`testSyncAppleHealth`: HealthKit sheet
  timeout; `testScanFromPhoto`: barcode result not shown in time) and passed on the rerun of the
  failed job (attempt 2), with no code change.
- Owner's Pixel (on request, the only session working while it was attached): signer of the
  downloaded asset = the installed app's (1e4276d0…) → JSON backup on the phone (4157 rows, schema
  16) → `adb install -r` of the downloaded asset → app opened → second backup: 4157 rows, schema 16,
  no row added or lost. Differences: every strength recording (53, the oldest from 2023) moved from
  heart rate to `RPE_ESTIMATE`, no other sport touched; the 51 still-planned strength sessions with a
  workout took their sets' estimate, change stamps unchanged; the daily-load series and the AI sync
  time. Today's planned lower-body session shows the sets' AU.
- Gap found on the phone: a session marked done by hand before its recording synced (here the
  owner's first AI upper-body session, done in 0.14/0.15 with logged sets) stays unlinked, because
  auto-linking only looks at sessions still PLANNED — so its recording counts effort × minutes, not
  the sets. Fix offered as 0.16.1; the owner declined (2026-12-02), left as is.

### Release 0.18.1 (220) — 2026-12-10: Apple Health sync after an update adds a type
- Reported from an iPhone: 0.17.0 and later no longer synced Apple Health. Cause: 0.17.0 added HRV
  (SDNN) to the read set. On an install connected before that, the sheet was never answered for HRV,
  and three places broke: (1) "connected" required an answer for every type, so sync, observers and
  the integration were skipped silently; (2) the daily statistics query for HRV fails; (3) the
  changes token's anchored query for HRV ends with `com.apple.healthkit` code 5 "Authorization not
  determined", failing the whole Daily activity channel.
- Fix: connected = the sheet was answered for workouts; daily statistics and anchored token/change
  queries skip a type with no answer (a missing anchor reads it from the start once allowed);
  Integrations says that more can be allowed and offers Connect again.
- `testSyncAppleHealth` now runs the upgrade case (`-healthKitReadWithout` HRV): all four channels
  sync, no error, the "can read more" hint shows. UI tests also made steadier (Settings entries
  retried; frame check instead of `isHittable`). iOS CI on ios/apple-health-new-types (run
  48413114464, after a runner cancellation): green, family-library test skipped (no seeded code).
- `tools/verify.sh` on the bumped version: 1583 unit tests, 0 failures, lint, release build; the
  release APK reports versionCode 220 / 0.18.1, signer 1e4276d0…. Tag `v0.18.1`, GitHub release with
  `MyHealth-0.18.1.apk`; TestFlight build 220 from the tag.

### P32 indoor rowing — 2026-12-24 (released in 0.19.0)
- `tools/verify.sh`: 1597 unit tests, 0 failures, lint, release build. Relay tests 29/29 (one run on the busy machine hit
  the 5 s limit of the first test). Instrumented tests 46/46 on `myhealth_api35`, `migration_19_to_20` included.
- Four older instrumented selectors were outdated and fixed in the tests only: "Nutrition" also matches Today's card since
  the redesign, and the meal template's ingredient picker stays open until Close.
- Emulator, snapshot with 0.13.0 updated to the branch build, synthetic data, airplane mode; `seed.sh row` writes one row
  (5 km in 25 min):
  - Update runs every migration to v20; the rowing cap reads 0. PASS
  - A rowing-machine session and an "other workout" titled "Indoor Rowing" both arrive as ROWING/ROW, load from heart
    rate; list, filter chip, detail and chart show the split (2:30 /500 m). PASS (AC7)
  - Editor: Rowing offers Easy / Steady / Recovery row, no pace field; 30 min easy = 36 AU. Cap 2 → the proposal has an
    easy row the day after the heavy leg session ("Yesterday was hard on the legs: …"), "2 of 2 sessions"; accepted. The
    next synced row completed the planned one. PASS (TR13)
- Open: a first real recording from the watch (type, title, distance and speed as Garmin writes them).

### Release 0.19.0 (221) — 2026-12-24
- iOS CI on p32-indoor-rowing (run 51597564430): all 6 UI tests green (they do not open the rowing screens).
- `tools/verify.sh` on the bumped version: 1597 unit tests, 0 failures, lint, release build; the release APK reports
  versionCode 221 / 0.19.0, signer 1e4276d0…. Tag `v0.19.0`, GitHub release with `MyHealth-0.19.0.apk`; TestFlight build
  221 from the tag. Not installed on the owner's phone yet (owner's choice).

### P33 goals steer nutrition — 2026-12-24 (released in 0.20.0)
- `tools/verify.sh` green: unit tests, lint, release build. Instrumented tests 47/47, `migration_20_to_21` included.
- Emulator, 0.19.0 with synthetic data (80 kg, goal 75 kg at -0.4 kg/week) updated to the branch build, airplane mode:
  - One weight goal is created, protein stays 135 g, yesterday's target is never rewritten. PASS
  - Today 2250 → 2430 kcal: the new low-energy floor (17.6 % body fat). The card reads "Lose weight: -260 kcal (safety
    floor)"; on rest days 1.2 x BMR leaves -90 kcal. PASS
  - Settings › Open weight goal → By date, 31 Dec → "too soon … 2027-02-20" → Use → 0.55 kg a week; saved, all days
    recomputed after the debounce. PASS (GO7, GO9)
  - Muscle with a deficit (protein 2.0), muscle without sessions (+0), with 2 planned (+200), lift (protein 1.8), race in
    10 days (no deficit), race tomorrow without an event (pre-race day), all goals ended (no goal line). PASS (GO8)
  - Build muscle created and ended through the screens: today and the days after follow. PASS

### Release 0.20.0 (222) — 2026-12-25
- Owner's decision before the release: with a known body fat the low-energy floor replaces 1.2 x BMR, so the example rest
  day goes from 2150 to 1980 kcal (-260 instead of -90). The numbers under P33 above are from before this change.
- `tools/verify.sh`: VERIFY OK, 1629 unit tests, 0 failures, lint, release build. Release APK on the emulator: clean 0.19.0
  with example data updated to 0.20.0, goal moved, card and explanation right, no crash.
- iOS CI on p33-goals-nutrition (run 51682544336) green before the floor change; the push to main runs it again.
- TestFlight 222 from the tag (run 51768381090): simulator tests and upload green.

### Release 0.20.1 (223) — 2026-12-25
- Fix: without a weight from the last 30 days the target used the goal weight, so a weight goal read as reached and changed
  no calories. Now the last measured weight counts, whatever its age, with the same hint; the goal form does the same.
- `tools/verify.sh`: VERIFY OK, 1632 unit tests, 0 failures, lint, release build.
- Emulator, example data with weights 90 days old (80 kg, goal 75 kg): 0.20.0 says 75.0 kg, Maintain, 2160 kcal; updated to
  the 0.20.1 release APK 80.0 kg, Lose weight, 2140 kcal (safety floor), hint shown. Yesterday's target unchanged. A new
  weight takes over and clears the hint. No crash. PASS
- Instrumented tests 47/47.
