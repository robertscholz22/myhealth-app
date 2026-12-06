# Plan 06 — Sleep, Body, Cycle & Cross-Metric Health Insights (P2)

Priority: **P2 (Long-term insight & completeness)** · Estimated DB impact: **Schema v19 (additive tables: `body_circumference`, `cycle_daily_log`)** · Target workflows: `UF-5`

---

## Why This Plan Is Necessary

MyHealth already collects an impressive set of health signals (sleep stages, resting HR, HRV, SpO2, respiratory rate, VO2max, steps, body weight/fat, training load, menstrual cycle, nutrition), yet most of the health screens remain shallow, siloed, or read-only:
1. **Sleep analytics are hidden inside `RecoveryEngine`**: `RecoveryEngine.kt` already computes **sleep debt** and **14-night bedtime consistency**, and `SleepRecord` stores full stage intervals (`SleepStageInterval`), yet `SleepScreen` is locked to 14 nights, read-only, and shows only a plain duration bar chart.
2. **Stored wearable vitals have no home**: `DailyHealthSummary` persists `hrvRmssdMs`, `vo2Max`, `steps`, `floors`, `avgSpo2Percent`, `avgRespiratoryRate`, `bodyBattery`, and `stressAvg`, but none are charted anywhere in the app.
3. **Cycle tracking lacks daily clinical/athletic context**: Logging only period start/end dates misses the symptoms (cramps, fatigue, flow intensity, mood, headache, BBT) that explain *why* an athlete felt flat on day 1 or day 26—and older entries cannot even be edited without deleting and recreating them.
4. **Siloed screens prevent pattern discovery**: Understanding health requires seeing cause and effect (e.g., *Does late bedtime tank my resting HR and recovery? How does my weight respond to weekly TRIMP + calorie intake? How does my luteal phase affect RHR?*), which is impossible when every metric lives on a separate screen.
5. **Read-only performance screens**: `BikeScreen` lacks W/kg, FTP progression, and Coggan power zones; `ZonesScreen` has no quick link to edit HR zones in Settings.

---

## Scope & Detailed Tasks

### Task 6.1 — SleepScreen v2 (Ranges, Sleep Debt, Bedtime Consistency, Hypnogram & Manual Edit)
- **Reasoning**: Turns Sleep from a passive 14-day list into an actionable recovery tool and lets users fix bad wearable nights or log sleep manually when not wearing a watch.
- **Domain (`domain/engine/load/SleepAnalytics.kt` — pure Kotlin)**:
  - Extract reusable pure helpers from `RecoveryEngine` for:
    - **7d / 14d Cumulative Sleep Debt** (`Σ (targetMin - actualMin)`),
    - **Bedtime & Wake-time Consistency** (median bedtime/wake + mean absolute deviation in minutes),
    - **Sleep Efficiency** (`totalSleepMin / timeInBedMin`) and **Stage Percentages** (Deep %, REM %, Light %, Awake %).
- **UI (`SleepScreen.kt`, `SleepViewModel.kt`)**:
  - Add `14d / 30d / 90d` range selector chips (removing the hardcoded 14-night limit).
  - Add a **Sleep Summary Card**: Average duration vs target, **7d Sleep Debt**, **Bedtime Consistency** (`"Bedtime 23:10 ± 24 min"`), and average Deep/REM %.
  - Overlay a dashed **Target hours** reference line on the duration bar chart.
  - Tapping a night expands (or opens a detail sheet with) a **Sleep Stage Hypnogram** drawn on Compose `Canvas` from `SleepRecord.stages` (timeline blocks colored by Awake/REM/Light/Deep).
  - Add FAB `"+ Log sleep"` & tap-to-edit/delete on manual nights (bedtime, wake time, optional awake minutes, sleep quality 1–5, note), triggering `requestLoadRecompute(night)`.
- **Tests**:
  - `SleepAnalyticsTest`: sleep debt across midnight-crossing sessions, bedtime median & circular-midnight deviation (e.g. `23:50` vs `00:10` = 20 min, not 23h40m!), stage share math.

### Task 6.2 — BodyScreen v2 & Wearable Vitals Hub (HRV, VO2max, Steps, Circumferences)
- **Reasoning**: Surfaces valuable wearable metrics already synced into Room and supports body-recomposition tracking beyond scale weight alone.
- **Data Model (additive table `body_circumference`)**:
  - `id`, `day`, `waistCm?`, `hipsCm?`, `chestCm?`, `neckCm?`, `leftArmCm?`, `rightArmCm?`, `leftThighCm?`, `rightThighCm?`, `note?`.
- **UI (`BodyScreen.kt`, `BodyViewModel.kt`, `BodyCharts.kt`)**:
  - Compute and display **Lean Body Mass (kg)** and **Fat Mass (kg)** trend whenever body fat % is logged alongside weight.
  - Add a **"Measurements"** sub-tab or expandable section for tape measurements (waist/hips/chest/arms/thighs) with trend chart.
  - Add a **"Vitals & Activity"** section (or dedicated cards on `BodyScreen` / `LoadScreen`) charting stored `DailyHealthSummary` series over `30d / 90d / 365d` (only rendering cards that have ≥2 data points so screens stay clean when Garmin doesn't share a metric):
    - **HRV (ms)** with 7-day baseline band,
    - **Daily Steps** bar chart with configurable daily step goal line (e.g. `10,000` in Settings),
    - **VO2max** trend,
    - **SpO2 (%) & Respiratory Rate**,
    - **Body Battery / Stress** (when populated via imports or future sources).
- **Tests**:
  - `BodyUiStateTest`: LBM calculation, conditional chart visibility when sparse/empty, circumference series ordering.

### Task 6.3 — CycleScreen v2 (Daily Symptoms, Flow, Notes & Entry Editing)
- **Reasoning**: Gives female athletes genuine symptom-to-training insight and fixes the inability to correct older cycle dates.
- **Data Model (additive table `cycle_daily_log`)**:
  - `day: Long` (PK), `flow: FlowLevel?` (`NONE`, `SPOTTING`, `LIGHT`, `MEDIUM`, `HEAVY`), `cramps: Int?` (`0..3`), `energy: Int?` (`1..5`), `mood: String?`, `symptomsCsv: String` (enum tags: `HEADACHE`, `BLOATING`, `BACK_PAIN`, `POOR_SLEEP`, `HIGH_ENERGY`, `CRAVINGS`, `BREAST_TENDERNESS`), `bbtCelsius: Double?`, `note: String?`.
- **UI (`CycleScreen.kt`, `CycleViewModel.kt`)**:
  - Add **"Log today's symptoms"** card/sheet on `CycleScreen` (and `DayDetailScreen` when cycle tracking is on) with quick tag chips + flow selector + optional note.
  - Support **editing any historical `CycleEntry`** (start date, end date, and exposing existing `CycleEntry.note`).
  - Add a **Cycle Stats** summary card: average cycle length, min–max range / variability, average period length, and recurring symptom patterns by phase (*"Cramps logged on 4 of last 5 cycles on Days 1–2"*).
- **Tests**:
  - `CycleStatsTest`: average/variability math, phase-symptom frequency summary, editing a past entry validates non-overlap.

### Task 6.4 — Cross-Metric Correlations & Bike / Zones Polish
- **Reasoning**: Connects the dots across MyHealth's pillars so users get real insights from combining nutrition, sleep, load, body, and cycle data in one app.
- **Changes**:
  - **Correlations / Trends Explorer** (accessible from `LoadScreen` or `More → Insights`):
    - Dual-axis normalized overlay chart (`Canvas`) letting the user pick any two daily series over `30d / 90d / 365d` (e.g., *Sleep hours vs Recovery score*, *Weekly TRIMP vs Resting HR*, *Calorie intake vs 7d Weight avg*, *Cycle phase shading behind Recovery / RHR*), plus a plain-English summary stat (e.g., *"On nights with ≥7.5 h sleep, next-day recovery averages 78 vs 59"*).
    - Tap any point on `LoadScreen` charts (high-TRIMP day, recovery dip) to jump directly to `DayDetailRoute(day)`.
    - Make `LoadScreen`'s `MuscleLoadCard` interactive: tapping any muscle group on `BodyFigure` lists all 16 groups or shows the exact recent sessions that loaded that muscle group.
  - **Bike & Zones Polish (`BikeScreen.kt`, `ZonesScreen.kt`)**:
    - `BikeScreen`: display **W/kg** (`FTP / latestWeightKg`), an **FTP progression chart**, a **Coggan Power Zones (Z1–Z7)** table, manual FTP edit shortcut, and manual power/time PR entry.
    - `ZonesScreen`: add top-bar `"Edit zones"` button navigating straight to Settings' Heart-rate zones section, plus a Cycling Power Zones tab when cycling is enabled.
- **Tests**:
  - `CorrelationEngineTest`: bucketed comparison averages (≥ target vs < target) and Pearson/rank summary with minimum-sample guard (`n >= 14`); `PowerZonesTest`: Coggan Z1–Z7 watt bounds from FTP.

---

## Verification Plan
- `bash tools/verify.sh` green, including Room migration 18 → 19 and backup schema 19 round-trip.
- Emulator verification:
  1. Open `SleepScreen` → switch `14d / 30d / 90d`, view Sleep Debt & Bedtime Consistency, tap a night to inspect its stage hypnogram, log a manual night.
  2. Open `BodyScreen` → verify HRV/Steps/LBM charts render only for populated metrics; log a waist measurement.
  3. Open `CycleScreen` → log daily flow & symptoms, edit an older period entry's end date.
  4. Open Correlations → overlay Sleep vs Recovery and verify bucketed plain-English summary; tap a muscle on `LoadScreen`'s `BodyFigure` to inspect contributing sessions.
