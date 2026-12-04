# Bike coach: spec and tickets

Status: agreed direction, implementation in progress. Background and evidence are in `docs/mywhoosh-feasibility.md` (section 0 records every decision made with Calum). Read `CLAUDE.md` and `docs/unified-design.md` before touching planning, Home, rewards or storage. Never drop or rewrite saved records.

## 1. What we are building

1. **A manual bike log.** After a MyWhoosh ride, Calum logs category, minutes and optionally average watts, normalised power and TSS. FTP is typed in Settings.
2. **A session advisor under `Coach`.** It asks (uses) minutes available, how he feels and the knee score, and returns one recommended session with a plain description, a reason with an evidence tag, and a shorter alternative. Bike sessions are recommended as a **category** ("Sweet spot, 3 x 12 min, 211-226 W; search MyWhoosh for sweet spot, about 60 min"). Strength is recommended at the gym or at home, whichever fits the time.
3. **A weekly check-in** (Saturday), with a short tap interview and a proposed change to next week and the longer plan, plus a Saturday 9am opt-in notification and a "copy summary for Claude" button.

Not building: workout files, `.zwo`, any MyWhoosh or intervals.icu sync, Bluetooth, a workout library.

## 2. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | Add `SessionType.BIKE`. Bump `Store.CURRENT_SCHEMA` 2 to 3 with an identity migration and a test that loads a byte-for-byte schema 2 file. | History, export and the good week must say "bike". Rule from `unified-design.md`: format changes bump the schema. Existing guided bike timer records stay as they are (HIKE/HYROX with a `bike` station); they are never rewritten. |
| D2 | Ride details live in an optional `SessionRecord.ride: RideLog?` (`category`, `avgWatts`, `normalizedWatts`, `tss`, `tssEstimated`). Minutes use `minutesActual`. FTP is `UserSettings.ftpWatts: Int?` (null = not set; watts then show as percent of FTP only). | Additive fields with defaults decode old data (`ignoreUnknownKeys = true`). |
| D3 | A logged `BIKE` record counts toward the good week for every planned kind except STRENGTH (`RacePlanner.compatible`). Past weeks do not change: a test over stored records proves streak, XP and trophies identical. The "Early bird week" badge keeps its old rule. | Decided with Calum (bike counts toward the good week). Badges are recomputed from history. |
| D4 | Categories: `RECOVERY, ENDURANCE, SWEET_SPOT, THRESHOLD, VO2MAX`. Percent of FTP ranges 45-55, 60-70, 88-94, 95-100, 110-120. Block lengths and warm-up 10 / cool-down 5 are as in the demo of the visual plan. **Design choices**, not research. | Labelled as such in the evidence note. |
| D5 | The existing `Feeling` enum is used as is: GOOD = fresh, OKAY = normal, ROUGH = rough (easy only), ILL = rest. **No new "tired" value.** | The demo had a tired step-down; a new enum value is not worth a schema change. ROUGH already means "easy only". |
| D6 | Plan slot to category: STRENGTH = strength; KEY = by `rpeTarget.last` (9 or more VO2MAX, 8 THRESHOLD, otherwise SWEET_SPOT); LONG_EASY and EASY = ENDURANCE (RECOVERY when ROUGH); SIM and REST = no advice, the existing plan flow stays. | `PlannedSession.rpeTarget` is an `IntRange`; Base key sessions are RPE 6-7, Build 8-9, threshold 7-8. |
| D7 | Strength: **gym** when minutes available is at least `2 * UserSettings.travelMinEachWay + 30` (50 by default); otherwise **home**. Home is 20 minutes of single-leg work plus the 10 minute hip and knee routine (30 and up), the hip routine plus easy bike (20-29), or the hip routine or an easy spin (under 20). Knee 5 or more drops the squat variant; 7 or more is gentle mobility only. When the gym fits, the home version is offered as the alternative. | Confirmed with Calum (travel 10 minutes each way; home automatic when the gym does not fit; 20 minute line). The planned-session path (`GuidedPlan.liftingWindow`) takes no travel off, so the advisor applies travel itself. |
| D8 | A home strength session is logged as a `GYM` record with `dayLabel = "Home strength"` and no exercises, so it matches a planned STRENGTH session (`compatible` STRENGTH matches GYM only). Code that assumes a gym record has exercises must tolerate an empty list. | Smallest change that makes it count toward the plan. |
| D9 | The advisor is a pure object in `core` (`SessionAdvisor`). **Only `Coach` calls it** (`Coach.advise`); screens never do. `CoachRulesTest` gets a new source-scan assertion for this. | `CLAUDE.md`: anything that says what to do next asks `Coach`. |
| D10 | The check-in is pure logic in `core` (`WeeklyCheckIn`): answers in, proposed changes out. Changes may touch only `RacePlanSettings.sessionsPerWeek`, `maxWeeklyMinutes`, `Profile.restWeekdays`, plus "repeat this week" and "swap this week's hard session for an easy one" through `PlanAdjustments`. Never the race date, taper, race week or saved records. Answers and accepted changes are stored locally in `Profile.checkIns` (schema 4, identity migration) and are never exported or synced. Every change has Accept / Edit / Keep as planned and an Undo. | Decided with Calum (next week and the longer plan). Feelings and notes stay private. |
| D11 | A check-in is **due** on Saturday and Sunday of a plan week when none was saved since that Saturday. It is always available from Home "More...". `Coach.checkInDue(...)` decides; the notification and the Home card both ask it. | One source of truth. |
| D12 | The reminder: separate WorkManager one-time chain `checkin-reminder`, Saturday 09:00, same safety rules as `ReminderWorker` (no exact alarms, dropped when more than 2 hours late, no guilt wording, names no activity), own counter, own settings (`checkInReminderEnabled`, default true, `checkInReminderHour` 9, `checkInReminderMinute` 0). Does not use the evening nudge's weekly quota. Skipped when the check-in is already done. | Asked for by Calum; permission check as in the existing worker. |

## 3. Rules and evidence tags

Each advisor reason carries a tag, shown to the user: `EVIDENCE`, `PARTLY`, or `DESIGN`. The full table with sources is in `docs/mywhoosh-feasibility.md` section 0 and is copied into `docs/bike-coach-evidence.md` (T10).

## 4. Tickets

Each ticket is one pull request, built by a subagent, reviewed against its acceptance criteria, merged only when CI is green. Order matters; later tickets depend on earlier ones.

### T1. Bike session type and ride model (core)
- `SessionType.BIKE`, `RideLog`, `SessionRecord.ride`, `UserSettings.ftpWatts` (sanitized 80-600 or null), `Store.CURRENT_SCHEMA = 3` with identity migration.
- Every exhaustive `when` on `SessionType` and every manual `==` list gets a deliberate BIKE decision: `countsAsOther` false for BIKE (it is its own thing), `RacePlanner.compatible`, intensity classification (a BIKE record is easy unless `ride.category` is SWEET_SPOT, THRESHOLD or VO2MAX), XP (like HIKE), `PublicExport` (an `other` row `date,bike,minutes` only), `PublicImport` round-trip, `Export` text, `ProgressStats`.
- Tests: schema 2 file loads byte for byte and migrates (StoreTest); old JSON decodes; a BIKE record counts toward `doneSessions` for EASY, LONG_EASY and KEY and not STRENGTH; goodWeek counts it; **history before this change gives identical streak, XP and trophies**; public export privacy test includes a BIKE record with a secret note and feeling; export headers unchanged.
- Verify: `./gradlew :core:test --offline`, then the app module compiles (CI or local SDK).

### T2. Bike log screen and FTP setting (app)
- Manual log gets a Bike option with category, minutes, optional average watts, normalised power, TSS; with only average watts the load is estimated from FTP (`IF = avg / FTP`, `TSS = hours x IF^2 x 100`) and saved with `tssEstimated = true`, shown as "estimate". Without FTP no estimate is made.
- Settings: FTP field in a small "Bike" group with reset.
- History and detail show "Bike", category, minutes, watts. `typeName`, `typeEmoji`, `begin(type)`, `LightScreen` and any other app `when` handled.
- Tests: Robolectric flow test that logs a ride and checks the disk; back navigation list updated if a screen is added.

### T3. Bike categories and prescriber (core)
- `BikeCategory` with label, %FTP range, and `BikePrescriber.fit(category, minutes, ftp)` returning a `BikePrescription` (structure segments, text, watts text, MyWhoosh search hint) or null when it does not fit; `stepDown` order VO2MAX to THRESHOLD to SWEET_SPOT to ENDURANCE to RECOVERY.
- Rules as in the visual plan demo: structured work needs warm-up 10 and cool-down 5 and a block of at least 10 minutes (sweet spot), 8 (threshold), 4 x 3 or more (VO2); leftover minutes go to the cool-down; under 10 minutes returns null.
- Tests: a table test over minutes 10 to 120 and every category, asserting totals equal the minutes asked, never exceed them, and the structure is never a cut-down hard session.

### T4. SessionAdvisor and Coach.advise (core)
- `SessionAdvisor.advise(slot: PlannedSession?, minutes, feeling, kneePain, settings, ftp)` returns `Advice(primary, alternative, reasons)` where a `Reason` is `(tag, text)`. Rules per D5 to D7 and the report: sized to the minutes given, ILL = rest, ROUGH = easy, structured work needs the time, short days never a cut-down hard session, strength gym or home, hip routine under the 20 minute line, shorter alternative about 65 percent of the primary.
- `Coach.advise(...)` is the only caller. `CoachRulesTest` asserts that.
- Tests: a table test over minutes, feelings, knee scores and every session kind, asserting the rules, the tags present, and that SIM and REST return null.

### T5. Advice on Home (app)
- The "I have some time" panel asks knee (0 to 10, optional) as well as minutes and feeling; today's card shows the advice (category, description, reason with tag, shorter alternative) when the planned session is a bike-capable slot or strength. A "Log it" button opens the log pre-filled. The existing plan flow, Start, Skip and Something different stay.
- No change to what the plan itself schedules.
- Tests: flow tests for gym versus home at 30 and 60 minutes, rough feeling, short day; testTags documented.

### T6. Home strength log (core + app)
- "Log it" for a home strength advice saves a GYM record with `dayLabel = "Home strength"`, no exercises, minutes, feeling, knee. Everything that reads GYM records tolerates empty exercises (progression, history, stats, export).
- Tests: it matches a planned STRENGTH session; it does not disturb lift progression; export row exists for gym with no exercise lines.

### T7. Weekly check-in logic (core)
- `WeeklyCheckIn`: `Answers` (fatigue, sleep, soreness, mood or stress 1 to 5; knee 0 to 10; next week's days and minutes and gym or home; free-text note), `Summary` (planned vs done minutes, easy and hard balance, knee scores, rides), `propose(...)` returning changes with reasons and tags, `apply` and `undo` through `Profile` (D10), and `ReplanExport`-style summary text. Schema 4 with identity migration, `Profile.checkIns`. `Coach.checkInDue` (D11).
- Rules reuse the existing ones (a week under 60 percent done repeats; knee 5 or more steps the run stage back; ILL or several unwell days drop the hard session) and add fatigue and sleep as inputs. Thresholds are DESIGN tags.
- Tests: table of answer combinations; apply then undo restores the profile exactly; nothing outside D10 changes; `checkInDue` on every weekday.

### T8. Weekly check-in screen (app)
- A Check-in screen: progress summary, tap questions, proposal with Accept, Edit, Keep as planned, Undo; "Copy summary for Claude". Home shows a quiet card when due (and "Weekly check-in" under More...). Never nags, no guilt wording.
- Tests: flow test through a whole check-in; privacy: answers never appear in the public export or the GitHub files.

### T9. Saturday reminder (core + app)
- D12. Pure `CheckInReminder` in core (`nextFire(now)`, `shouldNudge`, phrases that name no activity) with tests; `CheckInReminderWorker` and manager wired from `onAppStart` and the Settings effect; a Settings card toggle.
- Tests: pure logic in core; no WorkManager test needed (matches the existing convention).

### T10. Evidence note, changelog, release (docs and release)
- `docs/bike-coach-evidence.md`: the rules table with sources and strengths, limits, honest gaps. Update `README.md` feature list and `CHANGELOG.md` `## v0.13.0` in plain language. Bump `versionCode` 27 and `versionName` "0.13.0".
- After merge to `main` with CI green, dispatch the Release workflow with tag `v0.13.0` and confirm the release and APK exist.

## 5. How the work is run

- One ticket at a time on the branch `ccr-01f06343-j27y98`. A subagent implements it with tests; the diff is reviewed against the acceptance criteria and `CLAUDE.md` rules; core tests run locally with `./gradlew :core:test --offline`; the app module is compiled and tested locally when the Android SDK is available, otherwise by CI; the PR is merged only when CI is green; the branch is then restarted from `main` for the next ticket.
- Every user-visible change adds a plain-language line to `CHANGELOG.md` (collected under the unreleased heading and finalised in T10).
- Honest gaps stay in the evidence note, not hidden in code.

## 6. Risks

| Risk | Mitigation |
|---|---|
| A new enum value breaks exhaustive `when`s | Compile locally (core) and in CI (app); T1 lists every site found by the survey |
| Old data or an old app reading new data | Additive fields with defaults; schema bumps with identity migrations and byte-for-byte tests |
| Two planners disagreeing again | One advisor, only `Coach` calls it, source-scan test |
| Check-in proposes something harsh | Only proposals, always undoable, limited to the fields in D10, reasons shown with tags |
| Notification noise | Separate counter, opt-out in Settings, at most once a week, skipped when done |
