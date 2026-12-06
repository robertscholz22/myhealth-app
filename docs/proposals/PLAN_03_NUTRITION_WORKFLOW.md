# Plan 03 — Frictionless Daily Nutrition & Analytics (P1)

Priority: **P1 (Highest daily frequency)** · Estimated DB impact: **Schema v17 (additive columns for ad-hoc items, ingredient last-used defaults & optional meal-plan flag)** · Target workflows: `UF-2`, `UF-5`

---

## Why This Plan Is Necessary

Food logging is the single highest-frequency manual workflow in MyHealth (3–6× every day). Any friction here compounds rapidly and is the #1 reason users abandon nutrition tracking:
1. **Imperfect meals break the current model**: Restaurant dinners, office lunches, and social snacks cannot be logged without creating permanent, fake `Ingredient` records with all 4 macros fabricated. Users either skip logging those meals (corrupting calorie balance) or pollute their ingredient library.
2. **Repetitive meals require too many taps**: Logging a 4-item breakfast forces 4 separate `NutritionScreen → AddFoodScreen → QuantityEditor → popBackStack` round trips, creates 4 separate `MealLog` containers (causing duplicate ingredient names in the diary), and forgets what portion you usually eat.
3. **No text search for new foods**: Open Food Facts only works via barcode (`OffClient.fetch(barcode)`). If you eat a fresh food or unbarcoded item, you must look up macros in a browser and type every field manually.
4. **No multi-day nutrition feedback loop**: The app computes sophisticated daily calorie targets via Mifflin/Katch-McArdle + NEAT + training energy, yet offers **zero multi-day trends, adherence stats, or adaptive TDEE calibration** to check whether the theoretical target actually matches your real weight trajectory.

---

## Scope & Detailed Tasks

### Task 3.1 — Quick-Add / Ad-Hoc Meal Logging (No Ingredient Pollution)
- **Reasoning**: Lets users log eating-out or estimated meals in 5 seconds while keeping the `ingredient` table clean for real reusable foods.
- **Data Model (DB v17, additive)**:
  - `meal_log_item`: `ingredientId` is already nullable (`Long?` with `SET_NULL` on delete). Add `isQuickAdd: Boolean = false` (or use `ingredientId == null` with a user-entered `nameSnapshot`, `quantity = 1.0`, `unit = SERVING`). Prefer keeping `ingredientId = null` with zero extra table, adding an optional `quickAddNote: String?` or reusing `MealLog.note`.
  - Allow `MealLogWriter.logQuickAdd(day, slot, name, kcal, proteinG?, carbsG?, fatG?, note?)` — only `name` and `kcal` required; missing macros default to `0.0` (with an optional `"Macros estimated / incomplete"` indicator).
- **UI**:
  - Add a **Quick add** tab/action inside `AddFoodScreen` (and slot overflow menu): Name (`"Restaurant curry"`), Calories (required), optional Protein / Carbs / Fat, optional Note → Save.
- **Tests**:
  - `MealLogWriterTest`: quick-add creates a `MealLog` + `MealLogItem(ingredientId = null)` that sums into daily totals, survives backup/restore, and never creates an `ingredient` row.

### Task 3.2 — Multi-Item Basket Logging, Clean Slot Grouping & Last-Used Quantity Memory
- **Reasoning**: Cuts logging a 4-ingredient meal from 4 full screen transitions down to 1, fixes the awkward double-title rendering on single-item meals, and eliminates retyping `"80 g"` every morning for oats.
- **Data Model (DB v17, additive)**:
  - Add `lastQuantity: Double?` and `lastUnit: QuantityUnit?` to `ingredient` table (`MIGRATION_16_17`, nullable, no data loss; updated in `BackupFile` v17). Updated automatically whenever an ingredient is logged.
- **UI & Repository**:
  - **Multi-item basket on `AddFoodScreen`**:
    - Adding an item in `QuantityEditor` appends it to an in-memory `pendingItems` basket bar at the bottom of `AddFoodScreen` (`"3 items · 540 kcal · 34 g P [Log all]"`), keeping the user on `AddFoodScreen` to pick the next item. (Provide a fast-path `"Add & close"` option for 1-item snacks.)
    - Tapping `"Log all"` writes all basket items into a single `MealLog` (or appends to an existing anonymous slot log if no template name is set).
  - **Fix duplicate name rendering in `MealSlotSection.kt`**:
    - When a `MealLog` contains 1 item whose `nameSnapshot == mealLog.name`, suppress the redundant `MealLog` header title (showing the item row directly with a single clean overflow menu).
  - **Prefill last-used quantity**:
    - `QuantityEditor` defaults to `ingredient.lastQuantity` / `ingredient.lastUnit` when available, else `1 serving` / `1 piece` / `100 g`.
    - Add common fraction quick-chips (`0.5×`, `1×`, `1.5×`, `2×`) when logging in `PIECE` or `SERVING` units.
- **Tests**:
  - `AddFoodViewModelTest`: multi-item basket logs atomically as 1 `MealLog`, updates `lastQuantity`/`lastUnit`, and prefills on next open.

### Task 3.3 — Flexible Meal Editing, Single-Slot Copy & "Save as Template"
- **Reasoning**: Real life involves moving a snack to lunch, repeating just yesterday's breakfast, or turning a great improvised meal into a reusable template.
- **Changes**:
  - `MealRepository` / `RoomMealRepository`:
    - `moveMeal(mealLogId, targetDay, targetSlot)` and `moveItem(itemId, targetSlot)`.
    - `updateMealMeta(mealLogId, name, atMinuteOfDay, note)`.
    - `copySlot(fromDay, fromSlot, toDay, toSlot)` — copies only one slot instead of the entire day.
    - `saveSlotAsTemplate(day, slot, templateName, servings)` — converts logged ingredient-backed items in a slot into a `MealTemplate` (skipping or warning on quick-add items).
  - `NutritionScreen.kt`:
    - Add a confirmation guard on top-bar `"Copy yesterday"` when the target day already has logged meals (`"Today already has meals. Add yesterday's meals anyway?"`).
    - Add slot-level `⋮` menu: **Copy yesterday's `<Slot>`**, **Move to another slot/day**, **Save as meal template**, **Clear slot**.
    - Collapse empty optional slots (`MORNING_SNACK`, `AFTERNOON_SNACK`, `EVENING_SNACK`, `PRE_WORKOUT`, `POST_WORKOUT`) into a compact `"+ Add snack / workout fuel"` chip row (keeping Breakfast, Lunch, Dinner always expanded, plus any slot that already has items).
    - Compact `WaterCard`: display current progress bar + `+250 / +500 / Custom` in one sleek card, with the list of individual water log timestamps collapsed behind an expandable chevron (`"5 drinks ▾"`) so Breakfast starts near the top of the screen.
    - Fix `addWater` on past days to omit the current wall-clock timestamp (or let the user pick time) and allow editing water amounts.
- **Tests**:
  - `RoomMealRepositoryTest`: `copySlot`, `moveMeal`, `saveSlotAsTemplate`, duplicate copy guard.

### Task 3.4 — Open Food Facts Text Search & Template Search
- **Reasoning**: Removes the friction of manually looking up nutrition values for fresh or unbarcoded foods, and makes large template libraries usable.
- **Changes**:
  - `shared/src/commonMain/kotlin/com/myhealth/data/off/OffClient.kt`:
    - Add `search(query: String, limit: Int = 20): Outcome<List<OffSearchHit>>` against Open Food Facts search API (`/cgi/search.pl?search_terms=...&json=1&page_size=20&fields=code,product_name,product_name_de,product_name_en,brands,nutriments,serving_size`), sharing the existing 15 req/min token bucket.
    - Improve `OffMapper` to prefer localized `product_name_de` / `product_name_en` fallback when `product_name` is blank.
  - `AddFoodScreen.kt`:
    - Under the `SEARCH` tab, when local results are sparse (or via a `"Search Open Food Facts"` button at the bottom of results), display online hits; tapping one opens `IngredientEditRoute` prefilled (then returns straight to `QuantityEditor` via Task 1.2).
    - Add a search bar and per-serving kcal/macro subtitles to `AddFoodTab.TEMPLATES` and `MealTemplatesScreen.kt`.
    - In `MealTemplateEditScreen.kt`, keep the ingredient picker open (or add multi-select) and include a `"+ New ingredient"` shortcut + drag/up-down item reordering.
- **Tests**:
  - `OffClientTest`: fixture JSON parsing for search hits, localized name preference, throttle compliance, offline error handling.

### Task 3.5 — Nutrition Trends, Adherence & Adaptive TDEE Calibration
- **Reasoning**: Closes the feedback loop between eating, training, and body weight. Formulaic TDEE (Mifflin × NEAT) can easily be off by ±250–400 kcal/day for an individual; comparing real intake vs weight trend reveals the user's true energy balance.
- **Domain Engine (`domain/engine/nutrition/NutritionAnalyticsEngine.kt` — pure Kotlin)**:
  - Inputs: `fromDay..toDay` logged meals (`MacroTotals` per day), daily `NutritionTarget`s, and smoothed body weights (`BodyMeasurement`).
  - Outputs:
    - **Period Averages** (7d / 14d / 30d): average kcal, P, C, F, fiber, water, days logged (excluding unlogged 0-kcal days from averages so skipped tracking days don't skew averages).
    - **Adherence**: % of logged days within ±10% of calorie target and ≥90% of protein target; weekly net calorie surplus/deficit vs target budget.
    - **Adaptive TDEE Calibration** (requires ≥10 logged days and ≥4 weight measurements over 14–28 days): computes linear/EWMA weight slope (`Δkg/week`), converts to implied daily energy balance (`Δkg/wk × 7700 / 7`), and derives `observedTdee = avgIntake - impliedDailyBalance`, comparing it against `avgEstimatedTdee` with a plain-English explanation (*"Over the last 21 days your intake averaged 2,680 kcal and weight dropped 0.3 kg/wk → estimated real TDEE ~3,010 kcal, +180 kcal above formula"*). Advisory first; optional opt-in calibration offset in Settings later.
- **UI**:
  - Add a **"Trends"** button/tab on `NutritionScreen` opening `NutritionTrendsScreen`: range selector (`7d / 30d / 90d`), intake-vs-target dual bar/line chart (reusing `ui/common/charts/`), macro split averages, adherence tiles, and the Adaptive TDEE Calibration card.
- **Tests**:
  - `NutritionAnalyticsEngineTest`: skipped-day exclusion, exact adherence thresholds, synthetic 21-day weight-loss calibration math (`±20 kcal` accuracy), insufficient-data guard.

### Task 3.6 — Optional Meal Planning Ahead & Shopping List (Phase 2 of Nutrition)
- **Reasoning**: Many athletes meal-prep on Sundays around their week's match/training schedule. Separating *planned* meals from *eaten* meals enables weekly meal prep and auto-generated grocery lists without corrupting consumption totals.
- **Data Model (optional follow-up in DB v17/v18)**:
  - Add `status: MealLogStatus` (`EATEN` default, `PLANNED`) to `meal_log`. Planned meals show as checkable cards in future/today's diary and don't count toward `intake` until ticked `EATEN` (or auto-prompted).
  - Pure `ShoppingListEngine.aggregate(plannedMeals, templates)` groups ingredient quantities across a chosen date range (`Mon–Sun`) by ingredient + compatible unit (`g`/`ml`/`piece`) into a checkable shopping list screen.

---

## Verification Plan
- `bash tools/verify.sh` green, including `MigrationSqlTest` (chain 1 → 17) and `BackupSerializerTest` (schema 17 round-trip).
- Emulator verification:
  1. Log a quick-add restaurant meal (`720 kcal, 30 g P`) → diary totals update, Ingredients list remains clean.
  2. Log 3 breakfast items in one `AddFoodScreen` visit → 1 `MealLog`, no duplicate item titles, next visit prefills yesterday's quantities.
  3. Copy yesterday's Breakfast slot only; save Lunch slot as a new template.
  4. Search Open Food Facts by name → prefill editor → log into diary.
  5. Open Nutrition Trends with 21 days of seeded meals + weights → verify average, adherence, and TDEE calibration card.
