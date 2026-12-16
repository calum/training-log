# Training Log: notes for agents

## One source of truth for "what should I do next"

There are two planners, and they must never contradict each other on screen:

- **`RacePlanner`** (`core/.../RacePlanner.kt`): the Hyrox race plan, including the kick-off lead-in. Sessions can be rowing, ski-erg, incline walk, bike, strength and so on, and they respect the knee and run stage.
- **`WeekPlanner`** (`core/.../WeekPlan.kt`, used by `NextUp.describe`): the older weekly gym and treadmill targets. It knows nothing about the race plan.

**Rule: anything that says what to do next, today or soon (cards, notifications, reminders, widgets) must ask `Coach` (`core/.../Coach.kt`), never `RacePlanner`, `WeekPlanner`, `NextUp` or `Recommender` directly.** While the race plan is on (`profile.settings.racePlan.enabled`, the default) `Coach` answers from the race plan only; otherwise it falls back to the weekly-target text. This stops two cards disagreeing, e.g. "Next up: Kick-off: easy aerobic, 30 min, Sun 22 Nov" on the Hyrox card and "Treadmill day" on the NEXT UP card.

- Home's NEXT UP card and the evening reminder both call `Coach.nextUpText`. If nothing is left this week the card is hidden, not filled from the weekly planner.
- Build the race plan once per screen with `Coach.racePlan(...)` and pass it on; use `Coach.nextPlanned` for "the next open session".
- `CoachRulesTest` scans the sources and fails if anything other than `Coach` calls `NextUp.describe(`, or if a new file calls `WeekPlanner.plan(` or `Recommender.recommend(`. If you add a legitimate caller, say why in the test's allowlist comment.
- While the plan is on, reminder wording must not name an activity of its own (`Reminder.planPhrases`).

The agreed plan to remove the two-planner problem for good, plus the data-safety rules, is in `docs/unified-design.md`. Read it before touching planning, Home, rewards or storage, and never drop or rewrite saved records.

The "good week" (Home ring, its number and headline, and when the reminder stops nudging) comes from `Coach.goodWeek` / `Coach.weekProgress`: the plan's own sessions while a race plan is on, the old gym 2 / treadmill 3 targets otherwise. Screens never read `goodWeekDone` or `rewards.ring` themselves (`CoachRulesTest`). Streak and XP never depended on the targets. The "Early bird week" badge still uses the targets on purpose: badges are recomputed from history, so changing its rule could take away one you already earned.

After race week (Sunday after the race date) `Coach.plan` returns the maintenance plan (`RacePlanner.buildMaintenance`: 2 strength + 2-3 easy aerobic sessions, nothing hard, no countdown, `RacePlan.maintenance == true`) instead of the race plan. Only `Coach` builds plans (`CoachRulesTest`), so a screen can never show the wrong one. Use `Coach.plan(profile, records, today)` for the Plan screen (always built) and `Coach.racePlan(...)` when the plan may be switched off.

Known gaps: the Start screen's free-choice picker below the planned session still uses `Recommender` on purpose; Home is one Today card (`TodayCard`: today's session or the next one with Start, plus I have some time / Skip today / Something different), a compact This week card, a level card and six buttons plus More…; with no plan on, Home shows `FreeChoiceCard` instead (see Free choice), with a "Guided sessions and more" button to the Start screen. The current block's goal (`BlockGoalCard`) is shown on Home and at the top of the Plan screen; a block is only a goal and must never schedule or change a session. Do not bring back a separate NEXT UP card or Start button.

## Free choice (race plan off)

With `profile.settings.racePlan.enabled == false` the app is in free choice (`Coach.freeChoice`): Home shows `FreeChoiceCard` (pick an activity, minutes, feeling, knee) and `Coach.check` answers go / shorter / not today / rest. Only `Coach` calls `ActivityCheck.check(` (`CoachRulesTest`). The good week is sessions this week against `sessionsPerWeek` (`Coach.freeWeek`), `nextUpText` is null and the reminder names no activity. The old gym 2 / treadmill 3 weekly targets are no longer shown anywhere. Every free-choice rule and its evidence tag is in `docs/free-choice-rules.md`; change the rule there and in `ActivityCheck` together.

## Evidence notes

Training rules must be evidence-based or labelled a design choice. The saved evidence lives in `docs/`: `hyrox-plan-evidence.md` (race plan, knee, running return), `bike-coach-evidence.md` (bike coach, weekly check-in), `aerobic-base-evidence.md` (session length, long easy work, the two-hour rule, history of base building) and `free-choice-rules.md` (free choice: knee lines, weekly load ceiling, strength spacing, the run ladder). Read the relevant one before changing a session length, the easy/hard balance or a running rule, tag any new rule EVIDENCE, PARTLY or DESIGN, and add new research to the note instead of replacing it.

## Working here

- Unit tests: `./gradlew :app:testDebugUnitTest` and `:core:test`. The Android Gradle plugin can't be resolved offline in the cloud container, so rely on CI (`.github/workflows/ci.yml`) for the app module.
- Add a line to `CHANGELOG.md` for user-visible changes.
- Before cutting a release, bump `versionName` and `versionCode` in `app/build.gradle.kts` to match the tag. The in-app updater compares the release tag with `versionName`; if they differ it offers the same update forever (the Release workflow now fails on a mismatch).
