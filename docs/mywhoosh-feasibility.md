# MyWhoosh workout integration: technical feasibility report

Status: research only, dated 4 Dec 2026. Nothing is implemented. Findings come from public web pages read on this date; items marked **(unverified)** rest on a single secondary source or on community posts, not on MyWhoosh documentation.

## 0. Update, 4 Dec 2026: scope changed after review

The research below stands. The design changed: **no workout files and no MyWhoosh sync.** Sections 5, 6, 8, 10 and 12 describe the file-export design and are kept as a record, not as the plan.

### Decided with Calum

- The coach recommends a **category plus a plain description** of the session. Calum picks a matching workout in the MyWhoosh catalogue himself.
- Completed rides are **logged by hand**: category (pre-filled), minutes, optionally average watts, normalised power and TSS from MyWhoosh's summary. If only average watts is given, load is estimated from FTP and marked as an estimate. FTP is typed in and updated after a test. No Bluetooth or trainer connection.
- The coach **asks first**: time available, how he feels, knee score. Nothing is sized to a default; 25 minutes gets a 25 minute prescription. A short day is never a cut-down hard session.
- **Gym travel is 10 minutes each way** (`travelMinEachWay`, default 10). A planned gym strength session needs about 30 minutes plus 20 travelling, so the gym is offered from about 50 minutes available. Below that the **home session is chosen automatically**.
- **Home strength** is single-leg work (single-leg Romanian deadlift, slow single-leg squat to a chair, single-leg calf raise, single-leg bridge), about 20 minutes plus the existing 10 minute hip and knee routine. Reps are whatever the move allows near failure, not 6-12. Squat variants stay gated by the knee score (5 or more drops them, 7 or more is gentle mobility only).
- The bike never replaces strength as a strength stimulus. It is the fallback on a rough day, a flared knee, or by choice.
- **Weekly check-in reminder: built into the app, Saturday 9am**, not a scheduled task from Claude. It is built with the check-in (the last step), so nothing reminds Calum until then. It follows the existing reminder rules (`Reminder`, `ReminderWorker`): opt-in, one quiet notification, never exact alarms, dropped if more than 2 hours late, no guilt wording, and it names no activity. Extra rules for this one: at most once a week, not sent if the check-in is already done, and `Coach` decides whether a check-in is due (`CoachRulesTest` applies). Saturday morning means the week is not finished, so the progress part covers Monday to Friday plus anything already logged, and next week's proposal can be revisited on Sunday.

- **The check-in may change next week and the longer plan.** Longer-plan changes are limited to the existing plan settings (sessions per week, the weekly minutes cap, rest days, and the starting load through the rebaseline). It never moves the race date, the taper or race week, and never edits saved records. Each change is a proposal with Accept, Edit and Keep as planned, and an Undo afterwards (`PlanAdjustments` already works this way).
- **The check-in has a "copy summary for Claude" button**, like the replan card (`ReplanExport`), for changes bigger than the rules cover.
- **Bike rides count toward the plan's good week.** A logged ride counts like any other cardio session of the right kind and time, through `Coach.goodWeek`. Two guards from `docs/unified-design.md` apply: streak, XP and trophies for past weeks must come out identical (a migration test on stored records), and the "Early bird week" badge keeps its old rule, because badges are recomputed from history.
- **Under about 20 minutes means the hip routine or an easy spin.** Confirmed; still labelled a design choice.

### Rules and how strong each is

| Rule | Basis | Strength |
|---|---|---|
| Any amount of activity counts; no minimum bout | WHO 2020 guidelines dropped the 10 minute bout rule (read via commentary: https://www.doi.org/10.1186/S12966-020-01048-W) | Guideline-level, secondary reading |
| Heavy loads (gym) beat low loads for strength; growth is similar | Schoenfeld et al. 2017 meta-analysis https://pubmed.ncbi.nlm.nih.gov/28834797/ and a 2021 network meta-analysis https://pubmed.ncbi.nlm.nih.gov/33433148/ | Moderate. Abstracts only. |
| Home low-load work taken near failure still builds muscle | Same reviews (their trials went to failure) | Partly. No bodyweight single-leg trial found; heavy-load advantage shrinks when tested on a different movement. |
| Short low-volume intervals can match moderate riding for VO2max | https://pubmed.ncbi.nlm.nih.gov/30733142/ | Moderate for time efficiency, not for extra fitness; cycling effect smaller. Not used to prescribe hard work on short days. |
| About 80% easy, about 20% hard | existing source 1 in `hyrox-plan-evidence.md` | Moderate for VO2peak, weak for performance |
| Feeling steps a category down; rough means easy; unwell means rest | App rule | **Design choice.** Reviews of feeling-based loading disagree (https://pubmed.ncbi.nlm.nih.gov/35038063/). |
| Under about 20 minutes: hip routine or an easy spin; structured work needs about 25 to 35 minutes | App rule | **Design choice** |
| Block lengths and % FTP ranges per category | App rule | **Design choice** |

### Weekly check-in (proposed, not yet agreed in detail)

Once a week (Saturday 9am, never required): an automatic progress summary, a two minute tap interview (fatigue, sleep, soreness, mood or stress, knee, next week's time, anything coming up), then a **proposed** change to next week that Calum accepts, edits or declines. It reuses the existing rules (a week under 60% repeats, gap step-back, knee and illness rules) and adds fatigue and sleep as inputs. Self-reported wellbeing tracks training load well in a 56-study review (https://bjsm.bmj.com/content/50/5/281.short) but single-item measures are inconsistent in a later one (https://pmc.ncbi.nlm.nih.gov/articles/PMC7534939), so answers are signals and thresholds are design choices. Answers stay on the phone and out of the public sync. Rule-based and offline; an optional "copy summary" for pasting to Claude, as the replan card does. It is built last, after the bike log exists. Decided: it may change next week and the longer plan (within the limits above), and the "copy summary for Claude" button is wanted. No open questions remain.

### To verify before building

- Whether the planned-session time fitting (`GuidedPlan.kt`, comment "no gym travel") and `suggestForTime` take travel off. The gym builder does (`liftingMinutes`).
- How `RacePlanner.doneSessions` matches a logged bike ride to a planned session, so rides count toward the good week as decided. The plan already uses the bike for aerobic sessions, so this may need little or no change.
- The Coach rule: the category recommender is a selector beneath `Coach`, with an allowlist line in `CoachRulesTest`.

## 1. Summary

| Question | Answer |
|---|---|
| Can the full MyWhoosh library be downloaded? | **No supported way.** No bulk export, no public API, no developer programme found. |
| Does an unofficial API expose the catalogue (names, intervals, %FTP, TSS)? | **Nothing credible found.** Only activity-download tools exist (see 3). Using one would breach the terms. |
| Can it be extracted via website or app? | Only by scraping or reverse engineering, which the Terms of Use prohibit. **Not recommended.** |
| Can we generate workouts and get them into MyWhoosh? | **Yes, semi-automatically.** Two supported-looking routes: (a) intervals.icu calendar sync into MyWhoosh, (b) a `.zwo` or JSON file uploaded to the official Workout Builder, then "Export to MyWhoosh". |
| Is a fully hands-off push possible without a third party? | No. MyWhoosh offers no inbound API. |
| Is the recommendation engine feasible? | **Yes**, on our own original workout library, with the existing Kotlin `core` module. |

Recommendation: build a **local library of original, openly licensed workouts**, recommend from it, and export `.zwo` (and optionally push via intervals.icu). Do not ingest MyWhoosh's catalogue.

## 2. Is the MyWhoosh library accessible?

- MyWhoosh's Terms and Conditions (last updated 12 Nov 2026) prohibit "data mining techniques including robots to extract the data from the Site or App", reverse engineering ("duplicate, modify, reengineer, and redistribute the App or Services") and, under the Training Plan Terms, reproducing or redistributing any Training Plan or Workout "unless expressly authorized by My Whoosh in writing". Coach-created plans are licensed to MyWhoosh, and users get a personal, non-transferable licence to use them in the app.
- The terms mention no API, developer programme, OAuth or sanctioned third-party sync.
- MyWhoosh's own Workout Builder article describes builder, import and export only. It says nothing about a library download or API.
- intervals.icu's developer wrote in Nov 2024 that MyWhoosh has "no public API"; the integration that later shipped appears to be built by or with MyWhoosh itself.

**Conclusion:** the complete library cannot be obtained legitimately, and we would not want to copy it anyway (see 7).

## 3. Unofficial API

- Searched GitHub, PyPI and forums. No project exposing a workout catalogue (names, durations, intervals, %FTP, TSS) was found.
- `mywhoosh-to-garmin` (GPL-3.0 per sidebar; README says "as-is for personal use") logs in with the user's MyWhoosh credentials and downloads the latest **activity** FIT file. It claims an "official" API, pointing at a `mywhoosh-community/mywhoosh-api` repo. I did not read that repo or the service code, so that claim and the endpoints are **unverified**. It is about completed rides, not workouts.
- `pyWhooshConnect` (GPL-3.0) does **not** call MyWhoosh. It converts Garmin Connect workouts into a JSON file for manual upload to the Workout Builder.
- Credentialed logins from scripts also fall under the terms' "automated scripts or bots" and "unauthorized access" language.

**Conclusion:** no usable unofficial workout API; depending on one would be fragile and contrary to the terms. Not recommended.

## 4. Extraction via website or app

Technically possible only through scraping the builder or intercepting app traffic. Both are prohibited above, workouts would still be proprietary content, and any change on their side would break it. **Rejected.**

## 5. The `.zwo` format

Zwift's format, with no official specification. Best reference: `h4l/zwift-workout-file-reference` (MIT or CC-BY-4.0, stale since 2021, derived from analysing Zwift's built-in workouts; "work in progress"). Details below follow it; units are partly inferred.

Structure: XML, root `<workout_file>` with `author`, `name`, `description`, `sportType` (`bike`), `tags`, then `<workout>` containing ordered blocks.

| Element | Key attributes | Meaning |
|---|---|---|
| `Warmup`, `Cooldown`, `Ramp` | `Duration`, `PowerLow`, `PowerHigh` | linear ramp |
| `SteadyState` | `Duration`, `Power` | constant |
| `IntervalsT` | `Repeat`, `OnDuration`, `OffDuration`, `OnPower`, `OffPower` | repeated on/off |
| `FreeRide` | `Duration`, `FlatRoad` | no ERG target |
| `MaxEffort` | `Duration` | self-selected hard effort |
| `textevent` / `TextEvent` | `timeoffset`, `message` | caption inside a block |
| any block | `Cadence`, `CadenceResting` | rpm targets |

Units: power is a **fraction of FTP** (0.96 = 96%), durations **seconds**, cadence rpm. Quirks a parser must tolerate: mixed case (`FreeRide`/`Freeride`, `textevent`/`TextEvent`, `timeoffset`/`timeOffset`), `.5` without a leading zero, float noise (0.50449997), `Power=0` meaning free ride in some tools, ramps with `PowerLow > PowerHigh` (cooldowns), and many decorative or ineffective attributes (`Quantize`, `TextNotification`).

**Parse and categorise.** Normalise to an internal model: list of steps `{type, seconds, startPct, endPct, cadence, messages}`. Derive:

- Duration = sum of steps (expanding `IntervalsT`).
- Normalised intensity: per-second %FTP profile → IF and TSS = `hours × IF² × 100` (use a 30 s rolling fourth-power mean for NP-style IF, or the simple time-weighted version for steady workouts).
- Time in zones (Coggan %FTP bands), longest interval, number of hard efforts, work/rest ratio.
- Stimulus tag by rules on those features: recovery, endurance, tempo, sweet spot, threshold, VO2max, anaerobic, sprint, over-under.

**Generate.** Emit `.zwo` from the internal model with consistent casing (`FreeRide`, `textevent`), `Power` rounded to 2 decimals, UTF-8, XML-escaped text.

## 6. Getting workouts into MyWhoosh

| Route | Automation | Notes |
|---|---|---|
| **Workout Builder** (`workout.mywhoosh.com`): import file, then "Export to MyWhoosh" | Manual, ~3 clicks per workout | MyWhoosh states importing "different file formats" is supported but names none; `.zwo` is reported to work by multiple community posts (intervals.icu forum, third-party guides). No official `.zwo` statement found. **(partly unverified)** Imported workouts land in the "MyWorkout"/custom folder. Builder has a JSON import too (field names in 3 are from pyWhooshConnect and not documented by MyWhoosh). |
| **intervals.icu integration** (in MyWhoosh app since v5.1, mid-2025) | Automatic | We write planned workouts to intervals.icu via its documented API; MyWhoosh syncs the calendar. Forum reports: next-7-days window only, some display bugs (per-interval wattage collapsing, step titles with digits misparsed, ramps/RPM issues, Android "Link" calendar gaps as of Sep 2026). Whether MyWhoosh or intervals.icu maintains it is not stated. **(community-reported)** |
| Third-party calendar sites (mywhooshinfo.com etc.) | Automatic | Unofficial; one such service had features switched off in 2025. Avoid. |

intervals.icu details that matter: documented REST API with bearer/OAuth, `GET /athlete/{id}/events?category=WORKOUT&ext=zwo&resolve=true` returns workouts as base64 `.zwo`/`.fit`/`.mrc`/`.erg` plus a structured `workout_doc`; its own text syntax (`- 10m ramp 50%-75%`, `5x` repeats, no nested repeats, `rpm` cadence). Writing events needs `CALENDAR:WRITE`; I did not read the write docs, so verify before relying on them.

**Answer to "without manual reconstruction":** yes, no re-keying is needed. The practical floor is one manual import per workout via the Builder. Zero-touch needs intervals.icu in the middle, which adds an account dependency but uses a documented API on our side.

## 7. Content and licensing

- Do not import, scrape or ship MyWhoosh coach workouts, plans or names. Terms reserve them; our app would be redistributing.
- **Original content:** write our own workout library (classic structures such as 3×10 min sweet spot or 5×4 min VO2 are generic training concepts; our descriptions, names and exact interval files are ours). Store with an SPDX-style `license` and `source` field per workout.
- **Reusable outside content, only if the licence is checked per item:** the h4l reference docs (MIT or CC-BY-4.0; docs only, not workouts). I did not find a large open-licensed workout corpus; any candidate (community collections, forum posts) needs an explicit licence before inclusion. Default is to exclude.
- Zwift's built-in workouts are proprietary as well; the reference repo only analyses their tag usage.
- Users' own exported workouts are theirs; allow importing a `.zwo` the user supplies into their local DB, marked `source=user`, never synced to the public GitHub export.

## 8. Existing open-source building blocks

| Project | Lang / licence | Last activity | Use for us |
|---|---|---|---|
| `h4l/zwift-workout-file-reference` | docs, MIT or CC-BY-4.0 | Feb 2021 | Reference for schema and quirks |
| `pablo-albaladejo/kaiord` | TypeScript, MIT | active Dec 2026 | Has ZWO ↔ FIT/TCX/KRD adapters; useful as a conformance oracle or CLI, not on-device |
| `breiko83/zwo-editor` | TS/React, LICENSE.md (type not confirmed) | Nov 2026 | Editor reference; check licence before reuse |
| `msimms/ZwoReader` | Python, MIT | 2019 | Dormant |
| `mherb/workout-converter` | Python, MIT | 2022 | Reads ZWO, writes Wahoo only |
| `michallaskowski/WorkoutDecoders` | Swift, MIT | 2021 | Reference model of flattening intervals |
| `pyWhooshConnect` | Python, GPL-3.0 | Nov 2025 | Reference for the Builder JSON shape only; GPL means do not copy code into our app |
| `zwog` (PyPI) | Python | not checked (page blocked) | Unknown |

Nothing fits a Kotlin/JVM core directly. The format is small enough that **writing our own parser and writer** (≈300 lines on `javax.xml`/`XmlPullParser`, plus tests against samples we author) is lower risk than adopting a stale dependency. Kaiord can be used in CI or as a manual cross-check.

## 9. Fit with this codebase

The app is a Kotlin Android app with a pure `core` module and local-first storage. Constraints from `CLAUDE.md` and `docs/unified-design.md`:

- **One source of truth for "what next".** Anything that says what to do must go through `Coach`. The workout recommender must therefore be a *selector beneath Coach*, not a new planner: `Coach` (via `RacePlanner`) decides the stimulus, duration and intensity of today's bike session; the workout library picks a concrete file for that slot. It must not surface its own "next up". `CoachRulesTest` will need an allowlist entry for the new caller, with a comment.
- The race plan already has bike sessions and respects the knee; reuse that, don't duplicate.
- Never drop or rewrite saved records: the library gets its own store, with a schema version, atomic writes and copy-before-migration like existing data.
- The public GitHub sync must not include workouts imported from users, notes or feelings.
- No FTP, power or TSS fields exist in the codebase today (a search of `core` found only unrelated "ftp"-substring hits). FTP, power-zone and training-load data would be new `Profile`/`Record` fields. Where load comes from (manual FTP entry, intervals.icu import, a FIT upload) is an open question.

## 10. Proposed design

**Data model (Room or the existing JSON store, local only):** `Workout{id, title, description, source, license, author, steps[], durationSec, if, tss, zoneSeconds[], stimulus, tags, createdAt}`; steps as 4.

**Search:** SQLite FTS over title, description, tags, plus filters on duration, stimulus, TSS and IF.

**Recommender (pure function in `core`, takes slot from `Coach`):**

1. Hard filters: duration ≤ available time, stimulus matches the plan slot, not repeated within N days, nothing exceeding the knee/fatigue gate.
2. Score: closeness to target TSS or IF for the week's remaining load, variety, recency penalty, fit to FTP (interval lengths and watt targets feasible), phase weighting.
3. Output: best workout, a plain-language "why" built from the factors that decided it (e.g. "plan asks for threshold; 45 min fits your window; last threshold session was 5 days ago"), and a shorter alternative: either a time-trimmed variant (drop or shorten sets while preserving the stimulus, with a warm-up and cool-down floor) or the best-scoring workout with less duration.
4. Fatigue/recovery: reuse existing feelings, knee score and recent-load inputs; no new nagging, consistent with the no-guilt rule.

**Export:** `ZwoWriter` (own code) → Android share/Storage Access Framework, with the Builder upload as the manual step. Optional second adapter: write to intervals.icu (OAuth, user opt-in).

**Risks**

| Risk | Mitigation |
|---|---|
| MyWhoosh changes or drops `.zwo` import | Keep the internal model neutral; keep the JSON/other exporters as fallbacks; test with real uploads |
| Builder import may round or drop features (cadence, captions, ramps) | A small manual acceptance checklist per release; restrict to features verified working |
| intervals.icu sync bugs (reported) | Treat as optional; always offer the file route |
| Licence on any outside workouts | Default-deny; per-item licence field; CI check that every row has one |
| TSS wrong for ramps/free rides | Document the model; unit-test against hand-calculated cases |
| Terms of other services (intervals.icu API terms) | Read before building that adapter |

## 11. Open questions for the owner (superseded by section 0, all answered)

1. Where will FTP and ride history come from (manual entry, intervals.icu, FIT import)?
2. Is the intervals.icu dependency acceptable, or is file export enough?
3. Is the first library target ~30 workouts authored by us, and who reviews them?
4. Should bike workouts count toward the race plan's good week, and does Hyrox training need bike at all? (That is a `Coach`/`RacePlanner` decision.)
5. A hands-on check is still needed: upload one generated `.zwo` to `workout.mywhoosh.com` with a real account and confirm ramps, repeats, cadence and captions survive. I could not do this from here.

## 12. Suggested phases (when approved)

1. `ZwoModel` + parser + writer + TSS/IF calculator in `core`, with tests on workouts we author.
2. Local library store, FTS search, categorisation, 20-30 original workouts.
3. Recommender selector wired behind `Coach` (+ `CoachRulesTest` allowlist) and an explanation string.
4. Export/share UI; manual import check against MyWhoosh.
5. Optional intervals.icu push.

## Sources

- MyWhoosh Terms and Conditions: https://mywhoosh.com/terms-and-conditions/
- MyWhoosh Workout Builder article: https://mywhoosh.com/everything-you-need-to-know-about-the-new-mywhoosh-workout-builder/
- intervals.icu forum, MyWhoosh integration thread: https://forum.intervals.icu/t/mywhoosh-integration/79532
- intervals.icu forum, downloading planned workouts via API: https://forum.intervals.icu/t/downloading-planned-workouts-from-the-api/93737
- intervals.icu workout syntax guide: https://forum.intervals.icu/t/workout-builder-syntax-quick-guide/123701
- ZWO reference: https://github.com/h4l/zwift-workout-file-reference
- pyWhooshConnect: https://pypi.org/project/pywhooshconnect/ ; https://github.com/federicopellegatta/pyWhooshConnect
- mywhoosh-to-garmin: https://github.com/marcelorodrigo/mywhoosh-to-garmin
- Kaiord: https://github.com/pablo-albaladejo/kaiord
- zwo-editor: https://github.com/breiko83/zwo-editor
- ZwoReader, workout-converter, WorkoutDecoders: https://github.com/msimms/ZwoReader ; https://github.com/mherb/workout-converter ; https://github.com/michallaskowski/WorkoutDecoders
- Zwift forum on ZWO documentation: https://forums.zwift.com/t/documentation-on-zwo-custom-workouts/10141
- TrainingPeaks help on Zwift export: https://help.trainingpeaks.com/hc/en-us/articles/32432105650573
