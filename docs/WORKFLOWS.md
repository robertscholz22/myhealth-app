# MyHealth — user workflows

Every journey a user can take through the Android app, grouped by area. Each workflow has an ID,
the steps and the expected result; **Result** records the last full run (see the session named in
the header of that run in `docs/VERIFICATION.md`). The iOS build shares every screen; its own
platform workflows (Apple Health, Files, scanner) are listed at the end.

Legend: PASS · FAIL (with a BUG/NOTE id) · PART (works, with a finding) · N/T (cannot be run on the
test setup — reason given).

Last full run: **0.9.5**, VERIFICATION session 30 (emulator, synthetic data; iOS rows from the simulator CI of session 29):
156 workflows — 118 PASS, 28 PART, 6 FAIL (BUG-24, BUG-25, BUG-26, BUG-27, BUG-29, BUG-30), 4 N/T. Open bugs:
BUG-23 to BUG-30; polish items POLISH-22 to POLISH-62. Session 30 added 39 workflows to the 117 of session 29.

**0.9.6** fixes BUG-23 to BUG-30 and most of the polish items; VERIFICATION session 31 lists what was
fixed, what was left as designed and what is still open. Session 31 re-checked the fixed items only —
the Result column below is still the 0.9.5 run of session 30.

## 1. First start

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| ON1 | Onboarding validation | Fresh install → Continue with empty or out-of-range fields (name, birth date, height, weight, goal pace) | A field error per field, no step change | PASS |
| ON2 | Complete onboarding | Fill About you → Body & goals → Preferences (weekly sessions per sport, rides, mobility, sleep target) → finish | Health Connect prompt is offered; app lands on Today without a crash; Settings shows the entered profile | PART — POLISH-22 |
| ON3 | Relaunch after onboarding | Close and reopen the app | Starts on Today, onboarding not shown again | PASS |
| ON4 | Go back in onboarding | Step 2 or 3 → Back → Next | Earlier input is kept | PASS |
| ON5 | Female profile | Onboard with sex Female | Cycle entry in More and cycle card on Today without touching Settings | PASS |

## 2. Today

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| TD1 | Read the dashboard | Open Today | Plan, nutrition, recovery, training load, today's activities, body, sleep and (if enabled) cycle cards show values or a clear empty state | PASS |
| TD2 | Sync from Today | Tap Sync now | Sync runs; new Health Connect data appears; a failure shows "Sync failed: …" | PASS |
| TD3 | Open sections | Tap the nutrition card, the plan card, the load card, an activity, Day detail | Each opens its screen (diary, Training/review, Load, activity detail, Day detail) | PASS (POLISH-23) |
| TD4 | Suggested activity links | With an activity on a day with a matching event, accept or dismiss the suggested link | Accept links the activity to the event; dismiss hides the suggestion | PART — POLISH-25, POLISH-26, POLISH-48 |
| TD5 | Plan card actions | Today's planned session → tap / Done / Review | Tap opens the session screen; Done marks it done (a session with a workout opens the session screen's Finish sheet); Review opens the suggestion review | PART — tap and Done work (P30); Review not shown in the tested state |
| TD6 | Recovery and cycle cards | Read the recovery card; tap the cycle card | Score with confidence or a clear empty state; cycle card opens Cycle | PASS |
| TD7 | Day rollover | Leave the app in memory past midnight, reopen | Today shows the new day: diary total, plan, cycle day | FAIL — BUG-30 |

## 3. Calendar and events

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| CA1 | Browse the calendar | Month ↔ Week, previous/next, Jump to today | Days show dots for events, planned sessions, activities, meals | PASS |
| CA2 | Create a single event | New event → type, title, date, start time, duration, location, key event → Save | Event appears on its day in Calendar and Day detail | PASS |
| CA3 | Create a recurring event | New event → weekly on two weekdays, end date → Save | Every occurrence is shown until the end date | PART — BUG-23 |
| CA4 | Event validation | End date before start date → Save | "The end date must be on or after the start date." | PASS (POLISH-47) |
| CA5 | Edit an event | Open an event → change title/time → Save | Change shows everywhere | PASS |
| CA6 | Delete one occurrence | Recurring event → Delete → This occurrence | Only that day loses the event | PART — POLISH-24 |
| CA7 | Delete a series | Recurring event → Delete → Whole series | All occurrences removed, "Event deleted." | PASS |
| CA8 | All-day event | New event → All day on → Save | Shown as "All day", no start time | PASS |
| CA9 | Race event | Type race → target distance (and empty distance) → Save | Saved with distance; empty distance blocked with a visible error | PART — POLISH-31 |
| CA10 | Repeat every N weeks | Weekly, repeat every 2 weeks, no end date | Occurrences every second week, open-ended | PASS |
| CA12 | Open a planned session | Week agenda → tap a planned session | The session screen (ST22) | PASS (P30) |
| CA11 | Add from a selected day | Select a day → New event; tap an activity in the day's agenda | Date is prefilled with the selected day; activity opens its detail | PASS |

## 4. Day detail

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| DD1 | Read a day | Calendar → a day | Events, planned sessions, activities, meals, sleep, targets vs intake, load; previous/next day | PASS |
| DD2 | Link an activity to an event | Event → Link activity → pick → (Manage link → Unlink) | "Activity linked." / "Activity unlinked."; the activity shows the linked event | PASS |
| DD3 | Open / mark a planned session | Tap the planned session; ⋮ → Mark done / Skip | Tap opens the session screen; Mark done on a session with a workout opens it with the Finish sheet, otherwise "Session marked …" | PASS (P30) |
| DD4 | Open from the day | Tap a meal, an activity, an event | Opens diary for that day, activity detail, event edit | PART — POLISH-45, POLISH-58 |
| DD5 | Sleep and cycle on a day | Open a day with synced sleep; with cycle tracking on | Sleep stages and score; cycle phase (predicted marked as such) | PASS |

## 5. Training plan and suggestions

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| TR1 | Generate a week | Training → Generate suggestions | Review shows a proposal with a phase, target load, rationale per session and rest days | PASS (POLISH-27) |
| TR2 | Accept a proposal | Review → select/deselect → Accept selected | Accepted sessions appear in Training and Calendar | PASS |
| TR3 | Regenerate | Training → Regenerate (also after a calendar change: "Calendar changed — regenerate") | New proposal replaces the earlier suggested sessions; locked and hand-planned sessions stay | FAIL — BUG-24 |
| TR4 | Add a session by hand | + Session → sport, type, intensity, duration, distance, start time, lock → Save | Session on its day, shown as locked when locked | PASS |
| TR5 | Edit / delete a session | Session → Edit → change → Save; Delete | Change saved; "Session deleted." | PASS (POLISH-50, POLISH-49) |
| TR6 | Done / skip / reopen | Session card → tap; ⋮ → Mark done, Skip, Reopen | Tap opens the session screen; Mark done on a session with a workout opens its Finish sheet; status changes with a message | PASS (P30) |
| TR7 | Lock / unlock | Session → lock toggle | "Session locked." / "Session unlocked."; regenerate keeps it | PASS |
| TR8 | Browse weeks | Previous week / Next week | Planned vs target vs actual per week; phase badge only from a covering batch | PASS (POLISH-41) |
| TR9 | Session steps | An interval / structured session → Show steps / Hide steps | Warm-up, repeats with recovery, cool-down with targets | PART — in a recovery week the interval run has no steps by design (POLISH-62); not reachable in a build week on this data |
| TR10 | Select in the review | Review → deselect one, Select all | "N of M selected · X AU" follows; only selected sessions are accepted | PASS |
| TR11 | Activity fulfils a planned session | Planned session on a day, then a matching synced activity | Session shows as linked/done with the actual load in the week totals | PASS |
| TR12 | Session targets | + Session run with distance and pace target; strength session with a workout picked | Targets and workout name shown on the session; estimated load | PASS |
| TR13 | Plan and get rowing | + Session → Rowing; Settings › Profile › Rowing sessions / week cap 2 → Generate suggestions | Easy / Steady / Recovery row, no pace per km; an easy row the day after hard legs with the reason; a synced row completes the planned one | PASS (P32) |

## 6. Strength and mobility

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| ST1 | Browse exercises | Exercises → search, equipment/pattern/muscle filters, tap a muscle on the body figure, Clear filters | List narrows accordingly | PASS |
| ST2 | Exercise detail | Open an exercise → animation plays; tap to pause; muscles on the figure | Figure with primary/secondary muscles, equipment, cue | PASS |
| ST3 | Add an exercise to a workout | Exercise detail → Add to workout… → pick | "Added to …" | PASS |
| ST4 | Create a workout | Strength workouts → New workout → name, kind, Add exercise…, sets/reps or seconds, load or bodyweight, rest, note, reorder, remove → Save | Workout listed with exercise count and minutes | PASS |
| ST5 | Workout validation | Save without name / a row without sets / reps and seconds both set | Field errors, no save | PART — POLISH-28 |
| ST6 | Duplicate / delete a workout | More actions → Duplicate; Delete | Copy appears; deleted workout gone, planned sessions keep their record | PART — POLISH-30 |
| ST7 | Plan a workout for a day | More actions → Plan for a day… | "Workout planned."; session on that day in Training | PASS (POLISH-29) |
| ST8 | Log sets with feedback | Open a strength session → tick sets, rate each exercise (too easy … too hard) → Finish → Save; or ⋮ → Mark done → Finish sheet with "Log the N sets not ticked as planned" on → Save | Session done; levels and the workout follow; "Next time: …" | PASS (P30) |
| ST9 | Use in suggestions | Workouts → toggle "Use in suggestions" off | Workout no longer picked by the suggester | PASS |
| ST10 | Mobility on rest days | Settings → Mobility on rest days on → generate | Rest days carry a mobility routine chosen from muscle load | PASS |
| ST11 | My equipment | Settings → Strength → select equipment | Exercises/workouts only use the selection; "Show all equipment" lifts the filter | PART — POLISH-53 |
| ST12 | Exercise kinds and equipment toggle | Exercises → All / Strength / Mobility; Only my equipment | List narrows; mobility rows marked | PASS |
| ST13 | Progression on an exercise | After a logged session open the exercise | Progression section with the last feedback and date | PASS |
| ST14 | Mobility session | A planned mobility routine → open, read exercises, Mark done | Routine name and exercises shown; done without set logging or with its own log | PASS |
| ST15 | My weights | Settings → Strength → My weights → Home: bar and plates (kg × pieces), dumbbells, kettlebells; Gym left off | A "Possible: …" line per kind (e.g. "20–50 kg in 10 kg steps", "8, 12, 16, 24 kg"); the Settings row reads "Home: … · Gym: fixed steps"; 2.5 and 1.25 shown as typed | PASS |
| ST16 | Workout place | Workout editor → Home / Gym chips; a new workout once home weights exist | New workouts start at Home; the list shows the place; loads follow that place's weights | PASS |
| ST17 | Loading hint | Open a Home workout's session (before P30: the set log) | "20 kg bar + each side: 5 + 2.5 + 1.25", "2 kg handle + each side: …", "Next: 16 kg", "Heaviest here"; prefilled loads are ones the weights can make | PASS |
| ST18 | At the top of the weights | Home kettlebells 8 / 12 only; Too easy on the swing twice | "Next time: … 3 × 12 @ 12 kg", then "3 × 14 @ 12 kg": reps past the 8–12 range, no heavier bell invented | PASS |
| ST19 | The workout follows what I log | An AI workout (squat 3 × 5 @ 60 kg, swing 3 × 10 @ 16, goblet squat 3 × 10 @ 12, push-up 3 × 10, plank 2 × 40 s) → Mark done; squat Too hard, swing Too easy, goblet squat logged with 12 reps and Hard, push-up and plank Easy → Save | The set log starts at the workout's 60 kg × 5 (not the level's estimate). "Next time: Barbell back squat 3 × 5 @ 57.5 kg; Kettlebell swing 3 × 12 @ 16 kg; Goblet squat 3 × 12 @ 12 kg; Push-up 3 × 11; Plank 2 × 45 s"; the card and the next set log show the same; the AI sees those rows and levels. A video workout or a family member's keeps its rows; a gym level above the home weights stays | PASS |
| ST22 | Open a planned session | Calendar (week agenda; month → day → Day detail), a Training card or Today's row → tap | Session screen: sport, intensity, target line, AI badge, Why, Details, structure steps; workout name, place, minutes, notes (Show more); a card per row in order with figure, "4 × 8 @ 20 kg · rest 75 s", the row's note and its sets | PASS (P30) |
| ST23 | Tick a set, rest | Tick a set | Ticked, "N of M sets"; "Rest 1:15" with +15 s / Skip counts down and the phone vibrates at zero; the screen stays on | PASS (P30) |
| ST24 | What I actually did | Tap a set's numbers → reps −1, kg + one step → Done | The set ticks with those numbers; the card's later unticked sets show them | PASS (P30) |
| ST25 | Feedback per exercise | Tick all sets of an exercise (tick-all) | The card turns green and asks "How did it feel?" — under the exercise's last card only when it is in the workout twice; the choice is stored at once | PASS (P30) |
| ST26 | Survives a closed app | Force-stop, open the session again | Ticks and ratings still there | PASS (P30) |
| ST27 | Finish | Finish → only the unrated exercises (Hard preselected) → Save; Reopen → Finish again | "Next time: …" with the workout's own number of sets, an exercise in it twice left out; read-only view ("Not done", "Felt: …") with Reopen; finishing again gives the same levels | PASS (P30) |
| ST28 | Video and run sessions | Open a video workout's session; a run with intervals | Video: exercises without ticks, Watch video, Mark done → effort sheet → "Completed · Linked", Open the recording; run: every step, zone chip, Mark done; Delete → confirm → back | PASS (P30) |
| ST29 | Rest timer and vibration switches | Settings › Workout sessions, or the session's ⋮ → Turn off vibration / rest timer | Vibration off: the rest runs out silently; timer off: a tick starts no rest and the vibration switch is greyed; on again: the rest bar is back | PASS (P30) |
| ST30 | Warm-ups are not rated | A workout with warm-up rows (editor: Warm-up switch; AI: `warmup: true`; older rows noted as warm-ups are marked by the v16 migration) → open its session, tick the warm-ups, then a working exercise's sets → Finish | Warm-up cards say "Warm-up · …", turn green without "How did it feel?"; Finish does not ask about them; their sets are stored as warm-ups and set no level; the exercise's working row follows even when the same exercise is also a warm-up; the warm-up row keeps its numbers | PASS (P30.6) |
| ST31 | Strength load without a watch | Open a planned strength session, tick its sets, rate the exercises → Finish → Save | The session is done and linked to a "Strength" recording as long as the ticks took; its load says "from your sets"; all Hard = the planned AU, easier ratings less | PASS (P31) |
| ST32 | Strength load with a watch | A strength recording syncs on the day of a planned strength session (sets logged or not) | It completes the session; its load comes from the logged sets ("from your sets"), not from the heart rate; without sets: the plan's effort × the recorded minutes. A recording synced after Finish replaces its stand-in and keeps the sets' load | PASS (P31) |
| ST33 | Planned load from the workout | Plan a strength session with a workout; change the workout's sets or rests | The editor's "Estimated load" and the session's planned AU come from the sets; more sets or longer rests = more AU; a done session keeps its planned AU | PASS (P31) |

## 7. Goals

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| GO1 | Race goal | New goal → race time, distance, target time, date, race on this date, link race event → Create | Listed with progress (current best vs target) | PASS |
| GO2 | Deadline goal | Race time goal with "Race on this date" off | Plan keeps building, no taper | PASS |
| GO3 | Other goal types | Body weight, strength lift, consistency, soccer availability, bike FTP, bike volume, bike event | Each form shows its own fields; saved goal lists with its progress | PASS |
| GO4 | Goal validation | Create without required fields | Field errors | PASS |
| GO5 | Goal status | Make primary, Achieved, Abandon, Reactivate | Status and primary marker change | PASS |
| GO7 | Weight goal sets the calories | Body weight goal → By date / By weekly pace, "Adjust my calories" on; pick a date that is too soon | Preview in kg a week and kcal a day; the earliest sensible date is offered; Nutrition follows after saving, past days stay | PASS (P33) |
| GO8 | Muscle, lift and race goals | Create Build muscle, strength lift or a race goal | The form and the goal page say what changes in Nutrition; the card shows it | PASS (P33) |
| GO9 | Weight goal from Settings | Settings › Profile, HR zones & FTP → Open / Add weight goal | Opens the goal, or a new body weight goal | PASS (P33) |
| GO6 | Edit / delete a goal | Open → change → Save; Delete | Saved; "Goal deleted." | PASS (POLISH-32) |

## 8. Activities

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| AC1 | List and filter | Activities → sport chips | Reverse-chronological list with source badges; filter narrows | PASS |
| AC2 | Activity detail | Open an activity | Overview, HR/pace/speed/altitude/power charts or empty states, zones Z1–Z5, laps, TRIMP | PASS |
| AC3 | Edit an activity | Title, notes, RPE | Saved and shown after reopening | PASS (POLISH-46) |
| AC4 | Link to an event | Link to event… → pick; Change; Unlink | Linked event shown / removed | PASS |
| AC5 | Delete an activity | Delete activity → confirm | Gone from list, load recomputed | FAIL — BUG-25 |
| AC6 | Empty state | Activities on a fresh install → Sync now | Empty message; Sync now syncs or reports the missing permission | PASS (POLISH-22) |
| AC7 | Indoor rowing | Record "Indoor Row" on the watch → sync → Activities → Rowing chip → open it | Rowing icon, split per 500 m in list, detail and pace chart; load from heart rate | PASS (P32) |

## 9. Performance screens

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| PF1 | Running PRs | More → Running PRs | Personal bests per distance, Riegel predictions, progression; tap → activity | PASS |
| PF2 | Manual PR | Add manual PR → distance, minutes, seconds, date | PR appears (estimated badge where relevant) | PASS |
| PF3 | Bike & power | More → Bike & power | FTP card (or hint), power and time bests, links to rides | PASS |
| PF4 | Zones & paces | More → Zones & paces | Five zones with bpm, scheme, pace bands, Daniels paces, polarisation | PART — POLISH-33, POLISH-34, POLISH-54 |
| PF5 | Load & recovery | More → Load & Recovery → 28d/90d/365d | ATL/CTL/TSB, ACWR, daily TRIMP, recovery history, muscle load card | PASS (POLISH-35) |

## 10. Nutrition diary and water

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| NU1 | Read a day's diary | Nutrition → previous/next day | Target header, meals per slot, totals, water | PART — BUG-28 |
| NU2 | Why this target? | Expand the explanation | BMR, TDEE source, day type, goal, macro reasoning | PASS (POLISH-37) |
| NU3 | Day type follows the calendar | Add a match tomorrow → open tomorrow | Day type pre-match: carbs up, fat down, no deficit | PART — POLISH-36 |
| NU4 | Edit / remove a logged item | Item actions → change quantity; remove; Meal actions → remove meal | Totals update; "Item removed." / "Meal removed." | PASS |
| NU5 | Copy yesterday | Copy yesterday's meals | Yesterday's meals appear today with the same numbers | PASS |
| NU6 | Water | +250/+500 ml, Custom (and invalid 0), delete a drink | Total updates; validation for 0; drink removed | PASS (POLISH-45) |
| NU7 | Log on another day | Open a past and a future day → add food | Item lands on that day, not today | PASS |
| NU8 | Training day vs rest day | Compare a day with a planned session and a rest day | Target and day type differ and the explanation says why | PART — POLISH-36 |

## 11. Add food

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| AF1 | Search and add | Meal slot + Add → Search → ingredient → quantity + unit → Add | Live macro preview; item in that slot | PASS |
| AF2 | Recents / Favorites | Recents and Favorites tabs | Recently logged / starred ingredients listed | PASS |
| AF3 | Template with servings | Templates tab → template → Servings eaten → Log | Scaled items in that slot | PASS |
| AF4 | New ingredient from Add food | + (New ingredient) → save → back | Ingredient available to add | PASS |
| AF5 | Scan from Add food | Search tab → Scan | Opens the scanner | PASS |
| AF6 | Units and quantity validation | Add with g, piece and serving units; quantity 0 or empty | Preview converts per unit; "Enter a quantity above zero." | PASS |

## 12. Ingredients, scanning and lookup

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| IN1 | Create an ingredient | New ingredient → name, brand, basis (per 100 g / 100 ml / piece), piece weight, default serving, macros, more nutrients → Save | Listed with kcal/100; sodium derived from salt | PASS |
| IN2 | Ingredient validation | Missing name / implausible values | Field errors or warnings | PASS (POLISH-55, POLISH-45) |
| IN3 | Edit / favorite an ingredient | Change values, star | Saved; appears under Favorites | PASS |
| IN4 | Delete an ingredient | Unused → deleted; used in a meal or template → archived | Matches the dialog text | PASS |
| IN5 | Search ingredients | Ingredients search | List filters | PASS (POLISH-45) |
| IN6 | Barcode lookup in the editor | Enter a barcode → Look up barcode | Open Food Facts fills the form; unknown code → clean error | PASS |
| IN7 | Label OCR from a photo | Scan → From photo → a nutrition label → review → Accept | Fields prefilled with confidence; nothing saved until Accept → editor | N/T — text-recognition model cannot download on the emulator |
| IN8 | Barcode from a photo | Scan → Barcode → From photo | Lookup → prefilled editor | N/T — same |
| IN9 | Live camera | Scan → Allow camera → preview, Capture label | Preview runs; capture goes to review or a clean "nothing recognised" | PART — screen and mode switch only (no camera feed on the emulator) |
| IN10 | Enter manually from the scanner | Scan → Enter it manually | Empty editor | N/T — needs a decoded barcode |
| IN11 | Scan from the ingredient editor | Ingredient editor → Scan | Opens the scanner; result returns to the editor | PASS |
| IN12 | Camera permission denied | Scan → deny camera | "Camera access is off" with Allow camera / Open settings; From photo still offered | PART — POLISH-56 |
| IN13 | Review a scan | Check the scan → edit a value, per-serving column, Retake | Edited values carried to the editor; Retake returns to the scanner | N/T — needs a recognised label |
| IN14 | Archived ingredients | Ingredients → Show archived | Archived list; archived items not offered in Add food | PART — POLISH-57 |

## 13. Meal templates

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| MT1 | Create a template | New template → name, servings, default slot, note, add ingredients + quantities → Save | Listed with per-serving macros | PASS |
| MT2 | Edit a template (BUG-22) | Open → change name, servings, quantities, add/remove an item → Save | Saved, list updated | PASS (BUG-22) |
| MT3 | Favorite a template | Star on the list | Sticks, items kept | PASS |
| MT4 | Log now with servings | Log now → date, slot, servings eaten → Log | Scaled items in the diary; 0 servings blocked | PASS |
| MT5 | Delete a template | Delete template → confirm | Gone; meals logged from it keep their items | PASS |
| MT6 | Template validation | No name / no items / servings 0 | Field errors | PASS |
| MT7 | Template with a removed ingredient | Archive/delete an ingredient used in a template → open and log the template | Template marks the missing item and still logs the rest | PASS |

## 14. Body and health

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| BO1 | Log weight and body fat | Body & Health → Log weight → weight, body fat | Current weight, chart, 7-day average, goal distance | PASS |
| BO2 | Chart ranges | 30d / 90d / 365d | Charts rescale | PART — POLISH-39 |
| BO3 | Synced health data | After a sync | Resting HR chart and sleep bars from Health Connect | PASS |
| BO4 | Correct a weight | Log a second weight on the same day | Latest value counts; no duplicate point | PASS |

## 15. Cycle

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| CY1 | Enable tracking | Settings → Track menstrual cycle | Cycle entry in More, cycle card on Today | PASS |
| CY2 | Log a period | Log period start → Period ended | Status, phase, forecast of six cycles, history | PASS |
| CY3 | Cycle validation | Second start on the same day; end before start | Clear errors | PASS |
| CY4 | Delete an entry | History → delete | Entry removed | PASS |
| CY5 | Cycle across the app | With a logged period: Today, Calendar, Day detail, Training proposal | Phase on Today, markers on calendar days, phase in Day detail; the plan rationale names the phase when a cycle rule applies | PART — Today, Calendar, Day detail, plan rationale; nutrition does not use the cycle |

## 16. Import

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| IM1 | Import a FIT file | Import → Choose file → `.fit` | "Import finished" summary; activity in the list with the FIT badge | PASS |
| IM2 | Duplicate file | Import the same file again | "Already imported"; Import anyway / Dismiss | PASS (POLISH-59) |
| IM3 | Undo an import | History row → More actions → Undo import | Activities only from that file removed; file can be imported again | PART — POLISH-59 |
| IM4 | Import a CSV / ZIP | Choose a Garmin CSV or export ZIP | Summary with parsed / inserted / duplicates | PASS |
| IM5 | Share sheet / open with | Share a `.fit`/`.zip`/`.csv` to MyHealth, or open a `.fit` with it | Import screen runs the file | FAIL — BUG-26 (.fit); .csv share PASS |
| IM6 | Unsupported or broken file | Choose a `.txt`; a truncated `.fit` | "… is not a .fit, .csv or .zip file." / a clean failure, no crash, nothing saved | PASS |
| IM7 | Import history | After several imports | Rows with kind, date and counts; newest first | PASS |

## 17. Backup

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| BK1 | Export | Backup → Export backup → file name | "N rows over M tables written", schema and app version | PASS |
| BK2 | Import, merge | Import backup with Merge | Only missing rows added | PASS |
| BK3 | Import, replace | Import backup with Replace | Device data equals the file | PASS (POLISH-40) |
| BK4 | Wrong file as backup | Import backup → a non-backup JSON / other file | "That file is not a MyHealth backup …", nothing changed | FAIL — BUG-29, POLISH-40 |
| BK5 | Backup from the previous release | Import a backup written by the previous schema | Imported and migrated, no error | PASS |

## 18. Health Connect

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| HC1 | Status and permissions | Integrations → Grant permissions → Allow all | Status "Available", permissions Granted | PASS |
| HC2 | Sync now | Integrations → Sync now | Last sync time; activities, sleep, resting HR, weight arrive | PASS |
| HC3 | Backfill | Backfill from a date → Start backfill | "Backfilled back to …" | PASS |
| HC4 | Open Health Connect settings | Open Health Connect settings | System HC screen for MyHealth | PASS |
| HC5 | Privacy screen from Health Connect | HC → MyHealth → privacy policy | MyHealth's permission rationale screen | PASS |
| HC6 | Permission revoked | Revoke a permission in Health Connect → return, sync | Row shows Not granted; sync reports it; Grant permissions offered again | PART — works; message does not name the permission |
| HC7 | Optional power permission | Grant cycling power later | Recent rides are re-read with power; nothing duplicated | PASS (BUG-25) |
| HC8 | New data arrives | New workout and weight in Health Connect → Sync now | Activity, load and weight update | PASS |

## 18a. Calendar import

Added after 0.9.6 (schema 10). Results are from VERIFICATION session 32 (emulator, synthetic calendar).

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| CI1 | Allow access | More → Calendar import → Allow calendar access | System prompt; afterwards the phone's calendars are listed with their upcoming count | PASS |
| CI2 | Choose a calendar | Tick a calendar | Its entries are grouped (matches of a team, repeated titles, other); match and practice groups are switched on and imported at once | PASS |
| CI3 | Group defaults | Change "Import as", duration, key event | The upcoming events of that group change in place | PASS |
| CI4 | Switch a group off / on | Toggle the group | Its upcoming events are removed / come back | PASS |
| CI5 | Cancelled entry | The calendar's app deletes an entry → Check now | The event disappears from MyHealth | PASS |
| CI6 | Delete in MyHealth | Delete an imported event in the day view | It is not imported again; "Bring back" restores it | PASS |
| CI7 | Untick the calendar | Untick → tick | All its upcoming events are removed → imported again with the stored group settings | PASS |
| CI8 | Sync without the screen | Entry added in the calendar → restart the app | The event is there after the start-up sync | PASS |

## 18b. Family sharing

Added for 0.12.0 (schema 13). Results are from VERIFICATION session 37 (emulator against the Firebase
emulator; "Anna" is a scripted second member).

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| FS1 | Create a library | More → Family sharing → Create a library | Five Firebase steps, the rules with this library's join code, "Share rules…", project ID / API key / name fields (Next moves on) | PASS |
| FS2 | Wrong rules or code | Connect while the published rules have another join code | "The library refused this …"; nothing stored | PASS |
| FS3 | Join | Join with a code → paste the message → Connect | "Connected as …", members, the library's items with their status | PASS |
| FS4 | Import with dependencies | Tap a recipe's / workout's status → Import | The recipe with its ingredients (an ingredient with the same barcode stays mine and is used), the workout with its own exercises | PASS |
| FS5 | Someone else's item | Open it | "By Anna · read-only", no Save / Edit, "Make my copy" | PASS |
| FS6 | Make my copy | Make my copy | The copy opens, "Based on X by Anna", editable, shareable as mine | PASS |
| FS7 | Share and upload changes | Share with family → edit → save | "Shared · changes not uploaded", "Upload changes"; the library shows "Upload my changes (1)" | PASS |
| FS8 | Author's update | The author changes the item → Refresh → Update all | "Update available" → updated; my copy and my favourite unchanged | PASS |
| FS9 | Stop sharing | The author stops sharing | The item stays here, "no longer shared" | PASS |
| FS10 | Lists and filters | Exercises / Ingredients / Meal templates / Workouts; library chips | "by Anna" / "Shared" on rows; type and creator filters (search from 9 items) | PASS |
| FS11 | Leave | Leave library → confirm | Back to Create / Join; all content and "based on" credits stay | PASS |
| FS13 | iPhone join and import | `testSharedFamilyLibraryJoinAndImport` (ios.yml seeds the Firebase emulator with `tools/share-seed.py`) | Joined, Anna listed, recipe imported with its ingredients ("Imported 3") | PASS |
| FS12 | Real Firebase project | The owner creates one with the guide; emulator + scripted second member, then two phones | As FS1–FS9; rules refuse others' writes and strangers | emulator PASS, phones open |

## 18c. AI planning

Added for 0.13.0 (schema 14); AI12–AI15 for 0.14.0 (schema 15, VERIFICATION session 39). Results are from VERIFICATION session 38 (emulator against
`tools/relay-dev.sh`; `relay/scripts/mcp-client.mjs` plays the AI app).

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| AI1 | Connect | More → AI planning → paste the connection code → Connect | Connected, "Last sync …", "No AI app paired yet" | PASS |
| AI2 | Wrong code | Paste text that is not a code | "That is not a connection code …"; nothing stored | PASS (unit) |
| AI3 | Pair the AI app | Show pairing code → type it on the connector's sign-in page | Code shown as 4 + 4, valid 10 minutes, once; "Paired: <app>" | PASS |
| AI4 | AI plans a week | The AI creates an exercise, a workout with it and three sessions → Sync now | "Synced: 5 applied"; the log lists them with Undo; the week board shows them with "Planned with AI" and the workout's exercises | PASS |
| AI5 | Locked meanwhile | The AI changes a session; the owner locks it before the sync | "1 rejected"; the log and the AI's sync status give "… is locked by the owner …" | PASS |
| AI6 | Data groups | Switch Body and recovery off | The AI's training status: body "Not shared"; a group on without data: "no data yet" | PASS |
| AI7 | Undo | Undo on the batch | "5 changes undone", rows struck through; sessions, workout and exercise gone; the AI sees none | PASS |
| AI8 | Disconnect | Disconnect → confirm | Back to Connect; the relay refuses the AI app's token | PASS |
| AI10 | Workout from a training video | The AI reads a YouTube video's exercise list, reuses library moves (Glute bridge), creates the missing one, creates the workout with the video link and schedules it → sync | "New video workout: …"; the card shows the workout's moves, "Planned with AI" and "Watch video", which opens YouTube; the AI sees the cleaned-up link | PASS |
| AI11 | AI corrects an exercise | Ask the AI to fix an exercise's muscles → sync | "Changed exercise: X (muscles)"; built-in and family exercises refused with the reason; Undo restores the old muscles | PASS (unit, relay, Claude) |
| AI12 | AI sets my weights | The AI calls set_weights for home (bar + plates, handles + plates, kettlebells) → Sync now | The relay answers with the possible loads at once; "Synced: … applied"; the log reads "My weights (home): barbell (1 bar, 12 plates), …"; Settings › My weights shows them. An invalid count is refused before it is queued | PASS |
| AI13 | AI loads rounded to my weights | The AI creates a home workout with 61 / 13 / 21 / 17 kg → Sync now | The relay's answer and the phone's log both say "loads rounded to my weights: Barbell back squat 61 → 60 kg, Goblet squat 13 → 12 kg, Biceps curl 21 → 19.5 kg, Kettlebell swing 17 → 16 kg"; the workout is Home with those loads; get_sync_status gives the same reason | PASS |
| ST20 | Bodyweight reps go on | Full body A (push-ups 3 × 12, the top of 8–12) → Mark done, push-ups Too easy → Save | "Next time: … Push-up 3 × 14 …"; the workout card reads "Push-up 3 × 14"; up to 24, then it stays | PASS |
| AI16 | Levels come from my sessions | After ST19, Sync now → get_workout / get_training_status; then update_workout on the same workout | The workout reads 57.5 kg × 5, 16 kg × 12, 12 kg × 12, 11, 45 s; progress lists the five levels with their feedback; the AI's rewrite (4 × 5 @ 55 kg) is applied and the next set log starts from it | PASS |
| ST21 | No pair assumed | My weights › Home › Dumbbells on, Add dumbbell (10 kg × 2), then Pieces 1 | "In pairs: 10 kg" becomes "In pairs: nothing yet"; "One at a time: 10 kg" | PASS |
| AI14 | Undo my weights | Undo on a weights change, then on the batch with the workout | "1 change undone" / "2 changes undone"; Settings › My weights back to the owner's own weights; the AI's workout gone, its sessions kept without it | PASS |
| AI9 | Real relay and Claude | The owner deploys the relay (`relay/README.md`), adds the connector in Claude, plans a week | As AI1–AI8 | open |
| AI15 | Real: Claude sets my weights | After the relay redeploy for 0.14.0 the owner tells Claude their plates, dumbbells and kettlebells | Settings › My weights shows them; Claude's next home workout uses possible loads | open |

## 19. Settings

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| SE1 | Edit the profile | Name, sex, birth date, height, goal weight, goal pace, activity level, HR overrides, sleep target | Saved; nutrition target follows | PART — BUG-27 |
| SE2 | Weekly caps | Sessions / week per sport, rides / week | Suggestions respect the caps | PART — POLISH-41, POLISH-42 |
| SE3 | Heart-rate zones | Scheme, LTHR, four bounds with preview; invalid order | Preview updates; ascending check | PASS (POLISH-54) |
| SE4 | Cycling | FTP override, indoor trainer | Bike & power and suggestions use them | PASS |
| SE5 | App preferences | Theme, wallpaper colours, sync interval, suggestion horizon, treadmill in PRs, Open Food Facts contact | Applied immediately / on next sync | FAIL — BUG-27; POLISH-43 (in part) |
| SE6 | Maintenance | Remove orphaned import data; Recompute training load | Confirmations and result messages | PASS |
| SE7 | Garmin direct (experimental) | Toggle and open | Screen explains the experimental client; nothing breaks | PART — POLISH-44 |
| SE9 | Workout sessions | Rest timer after each set; Vibrate when the rest is over | Used by the session screen at once; vibration greyed while the timer is off | PASS (P30) |
| SE8 | HR overrides | Resting HR and max HR override → Zones & paces | Zones recomputed from the overrides; cleared → measured values | PART — BUG-27 (override fields) |

## 20. Across the app

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| X1 | Bottom navigation and Back | Switch tabs, go deep, Back | Tabs keep their state; Back returns step by step | PASS |
| X2 | Rotation | Rotate on the main screens and editors | No crash, no lost input | PASS |
| X3 | Offline | Airplane mode → use the app, try a barcode lookup | Everything works except the lookup, which fails cleanly | PASS |
| X4 | Dark theme | System dark mode | All screens readable | PASS |
| X5 | Process death | Kill the app in the background, reopen | No crash; data intact | PASS |
| X6 | Background sync | Periodic worker | Last sync time advances without opening the app | PASS |
| X7 | German device locale | System language Deutsch (Deutschland): enter decimals with a comma, read numbers and dates | Comma input accepted; consistent formats; app text stays English | PART — POLISH-60 |
| X8 | Large font | System font size at maximum | No clipped or overlapping controls on the main screens | PART — POLISH-61 |
| X9 | Update over the previous release | Install the previous release, add data, install the current APK over it | Data and settings kept, database migrated, no crash | PASS |
| X10 | After a reboot | Reboot the device, do not open the app | Periodic sync is still scheduled and runs | PASS |

## 21. iPhone (shared screens + iOS platform layer)

| ID | Workflow | Steps | Expected | Result |
|---|---|---|---|---|
| IO1 | Apple Health sync | Connect Apple Health → sync | Workouts, HR, sleep, weight in the app | PASS (simulator CI, not rerun) |
| IO2 | Files import / backup | Import a FIT from Files; export/import a backup | Same as IM1 / BK1–BK3 | PASS (simulator CI, not rerun) |
| IO3 | Scanner | Label photo and barcode photo | Same as IN7 / IN8 | PASS (simulator CI, not rerun) |
