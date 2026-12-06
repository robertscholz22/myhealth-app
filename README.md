# MyHealth

Kotlin Multiplatform app (**Android** & **iOS**, Compose Multiplatform, Room KMP): a personal hub for sport performance, nutrition, recovery and health. Everything runs on your device; optional self-hosted/Cloudflare relay support exists only if you explicitly enable Family Sharing or the AI Coach MCP bridge.

## What it does

- **Health Connect (Android) & Apple Health (iOS)** — syncs workouts, heart rate, power, cadence, steps, calories, sleep stages, resting HR, HRV, weight and body composition incrementally; backfills history; deduplicates against FIT/CSV imports; optional opt-in write-back for nutrition, hydration, manual weight and manual strength sessions with echo-loop protection.
- **Today command center** — daily nutrition & hydration progress, recovery & load summary, today's calendar events + 48 h key-event countdown banner, quick actions (Log meal, +250 ml water, Log weight, Check-in, Start workout), AI Coach arrival banner with per-change undo, and a daily vitals strip.
- **Activities & gear** — unbounded searchable/filterable activity log with volume rollups, manual activity logging/editing, interactive scrubbed HR/pace/power/cadence charts, offline route map + GPX export, laps, HR zones, soccer match stats, and **Gear & shoes** mileage tracking with retirement warnings.
- **Training load, recovery & insights** — ATL/CTL/ACWR, monotony, strain, 16-muscle-group load heat map (tappable for contributing sessions), subjective **Daily check-in** wellness + illness/injury/travel disruption overrides, **Sleep analytics** (sleep debt, bedtime consistency, stage hypnogram, manual sleep log), **Body composition** (LBM/fat mass, wearable vitals charts, tape measurements), **Running PRs** (best-split detection, Riegel predictions, VDOT), **Cycling & power** (FTP estimation + progression, W/kg, Coggan Z1–Z7 power zones, ride bests), and **Health insights** (cross-metric overlay + Pearson correlation).
- **Calendar & device calendar import** — soccer matches, trainings, races and other events (with weekly recurrence and per-occurrence overrides), read-only device calendar import (Android CalendarProvider + iOS EventKit), and automatic or manual session↔recording linking.
- **Nutrition** — quick-add food, multi-item meal basket, local-first barcode lookup + Open Food Facts text search, camera nutrition-label OCR (German + English) & photo scanning, meal templates with servings, slot copy/move/clear/save-as-template, compact expandable water tracker, **adaptive daily targets** + **Nutrition trends** (adaptive TDEE calibration), and an auto-generated **Shopping list**.
- **Training plans & roadmap** — goals (race time, weight, consistency, bike FTP/volume/event, strength 1RM, soccer availability) with projected completion and detail trend charts, Week & multi-week Macrocycle **Roadmap** views, drag/move/swap sessions, structured interval builder, and rule-based **session suggestions** with full rationale.
- **Live strength & mobility sessions** — 87+ built-in exercises + custom exercises + video-linked workouts with animated body figures, **My equipment** & **My weights** plate/dumbbell inventories, one-tap Start & quick freestyle sessions, non-destructive mid-session edits (add/remove set, warmup toggle, swap/add exercise), structured supersets, rest & timed-hold countdowns with vibration/chime, live stopwatch, per-set RPE, double progression, and Epley 1RM / PR history.
- **Cycle tracker** — period starts/ends with overlap-validated editing, averages-based forecasts, daily symptom/flow/cramps/energy/BBT logging, cycle statistics & phase-symptom patterns, and cycle-aware training suggestions.
- **Family Sharing & AI Coach MCP Relay** (opt-in) — share ingredients, meal templates, meal plans, workouts and exercises with family members (with version-conflict checks, barcode macro-divergence dialog, and upstream fork updates); optionally connect an external AI coach via the Cloudflare Worker MCP relay (`relay/`) with granular data-group consent (including opt-in nutrition), foreground sync, and per-change undo.
- **Home-screen widgets, local reminders & backup** — Android AppWidgets (Today summary + Quick +250 ml hydration) & iOS WidgetKit extension; 100% on-device smart reminders (all off by default, auto-skipped when already logged); JSON database + settings backup/restore (with credential sanitization, onboarding restore, overdue status and automatic backup schedule); Metric/Imperial display units; Green Material 3 theme (wallpaper colours optional on Android).

## Build and install

Requirements: JDK 21, Android SDK with platform 36 (see `docs/TOOLCHAIN.md` for the exact, verified toolchain). For iOS, Xcode 26 + XcodeGen (`iosApp/project.yml`).

```bash
export JAVA_HOME=/path/to/jdk21 ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug            # Android debug APK
./gradlew :app:assembleRelease          # minified Android release APK (debug-signed, for sideloading)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On first launch complete onboarding (including optional one-tap Health Connect / Apple Health setup or backup restore), or connect anytime under More → Integrations.

## Releases

Stable releases are annotated git tags `vX.Y.Z` on `main` (the phone is only ever installed from a tag, never from main):

```bash
git checkout v0.2.1 && bash tools/verify.sh
adb install -r app/build/outputs/apk/release/app-release.apk
git checkout main
```

Each release is also published on GitHub with the APK attached. **Never commit personal data here**: no backups, health or Garmin exports, and no screenshots taken on a personal phone or with personal data restored.

## Verify

```bash
bash tools/verify.sh                     # assembleDebug + unit tests + lint (+ release)
bash tools/connected.sh emulator-5554    # instrumented tests — ONLY on a named emulator
cd relay && npm test && npx tsc --noEmit # Cloudflare Worker MCP & sharing relay tests
```

Emulator harness for runtime testing: `tools/emu.sh`, `tools/ui.sh`, and the Health Connect seeder app in `tools/hc-seeder/` (`seed.sh up && seed.sh seed 45`). Results are logged in `docs/VERIFICATION.md`.

## Layout

```
shared/src/
  commonMain/kotlin/com/myhealth/
    domain/   pure Kotlin: models, engines (nutrition, TRIMP/ACWR, recovery, PRs, cycling, strength, cycle, insights, widgets, reminders)
    data/     Room KMP DB (schema v19), repositories, FIT/CSV/ZIP, Open Food Facts, backup, sharing, AI relay sync
    ui/       Compose Multiplatform screens + ViewModels (no imports from data/)
    di/       CoreGraph & UiGraph (manual DI)
  androidMain/ Android actuals (Room driver, DataStore, platform UI, chimes)
  iosMain/     iOS actuals (HealthKit, EventKit calendar, UNUserNotificationCenter, Vision OCR, WidgetKit store, background tasks)
app/src/main/  Android shell (MainActivity, Health Connect, WorkManager, CameraX/ML Kit, AppWidgets, Notifications)
iosApp/        iOS XcodeGen shell, Share Extension & MyHealthWidget (SwiftUI WidgetKit)
relay/         Optional Cloudflare Worker for Family Sharing & AI Coach MCP bridge
docs/          BRIEF.md, PLAN.md, TOOLCHAIN.md, STATUS.md, WORKFLOWS.md, VERIFICATION.md, proposals/
```
