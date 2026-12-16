# Simplify plan (proposal, waiting for Calum's go-ahead)

Calum, 16 Dec 2026: "I quit the gym and I swapped the treadmill for the Wahoo Kickr ... probably time to do a fairly big refactor and simplify of the code and algorithms. Keeping all the science and injury prevention safety checks."

v0.14.0 already made free choice (`ActivityCheck`, `docs/free-choice-rules.md`) the way to use the app. About 11,000 lines across the core and app still serve the gym, the treadmill engine, the Hyrox race plan and its simulations. This is the proposed order to remove them, one PR each, CI green before the next.

## Rules for every step

- **No record is dropped or rewritten.** Old gym, treadmill and Hyrox sessions keep loading, keep showing in history and keep counting for streak, XP, badges and the 7-day load. Enum values and fields stay (`SessionType.GYM`, `TREADMILL`, `HYROX`; `TreadmillLog`, `StationLog`), only the code that *creates* new ones goes.
- **Every safety rule survives:** knee lines, the run ladder (`RunStageLogic`), flare holds, the physio note, the 7-day ceiling, ride growth, the easy/hard limit, strength spacing, knee care. Their tests move with them; none is deleted.
- The export, backups, sync and the updater are untouched.

## Steps

1. **Free choice by default.** New installs and the race plan switch start in free choice. The race plan code stays for one release so it can be switched back on. *(Small.)*
2. **Retire the treadmill engine.** Treadmill setup, live engine, service and notifications, treadmill calibration and the treadmill-style picker. Runs and run-walks are logged by hand (outdoors) as now. A real `RUN` session type replaces the "treadmill record labelled Run" storage trick, with old labelled records read as runs. *(Medium; needs a data migration test.)*
3. **Retire the gym.** Live gym logging, the gym builder, lift progression, deloads, rebaselining and the gym parts of the advisor. Home strength routines A/B/C (`HomeRoutines`) become the strength feature; a simple "tick off the routine" screen can replace the live gym screen. *(Large.)*
4. **Retire the Hyrox race plan and simulations.** `RacePlanner`, plan adjust, plan health, replan, the weekly check-in's plan proposals, the Hyrox station and simulation screens. The weekly check-in stays as a look back plus "copy summary for Claude". `Coach` shrinks to free choice plus the summary. *(Large.)*
5. **Tidy.** The two-planner rule in `CLAUDE.md` becomes "one rule engine: `ActivityCheck`", `CoachRulesTest` is simplified, and the docs are trimmed to match.

## Open questions for Calum

- The Hyrox event on 27 Feb: keep a small "race day" countdown, or nothing at all?
- Rower and SkiErg: keep them as activities (they were run substitutes in the plan), or drop them too?
- Gym history screens: keep the lift charts for old sessions (read-only), or retire them as well?
