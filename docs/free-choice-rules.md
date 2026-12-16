# Free choice: the rules behind "what do you want to do?"

Since v0.14.0, turning the race plan off (Plan screen, "Turn the race plan off") puts the app in **free choice**. Nothing is scheduled. Home asks what you want to do (bike, strength, run, walk, hip routine), for how long, how you feel and how the knee is. `Coach.check` (built on `ActivityCheck`, `core/.../ActivityCheck.kt`) answers:

- **GO**: as asked.
- **SHORTER**: yes, but less (and why).
- **NOT TODAY**: something else fits better, with alternatives that do fit (tap one to check it).
- **REST**: unwell.

Calum's own words for the goal (16 Dec 2026): progress bike rides, running and strength "with the freedom to fit it into my schedule and around family", while keeping the progression safe. The Hyrox event (27 Feb 2027) is still on, but with no specific plan for it.

Tags as everywhere in this repo: **EVIDENCE** (backed by trials or meta-analyses), **PARTLY** (some evidence, or evidence from a related group), **DESIGN** (a sensible rule of thumb chosen here). Read `hyrox-plan-evidence.md` (knee, running return) and `aerobic-base-evidence.md` (session length) for the research behind the borrowed rules.

## Rules

| # | Rule | Numbers | Tag | Basis |
|---|------|---------|-----|-------|
| F1 | Unwell means rest | Feeling "Unwell": REST, train again 24-48 h after symptoms clear | DESIGN | Common sports-medicine practice |
| F2 | Knee lines (today's score) | 0-2 normal; 3-4 no running, no jumps, easy bike up to 45 min, flat walk up to 30 min, bodyweight squat only; 5-6 also no squat, bike up to 30 min very easy; 7+ hip routine or rest only | PARTLY | Pain-monitoring model (Silbernagel 2007, Achilles tendinopathy RCT) allows some pain; the app is stricter because of the ITB history. The lines match the existing advisor (`SessionAdvisor`: 5 no squat, 7 gentle only) |
| F3 | 7-day load ceiling | Riding, running and walking minutes in the last 7 days at most 1.3 x the average week of the last 28 days (those 7 days included, so steady training raises it; rounded to 5), never below 150, never above the weekly cap setting. Strength and knee care do not count: strength has its own limits (F6) | PARTLY | Nielsen 2014 (novice runners: weekly increases over 30% went with more injuries). Applying it to total minutes, including riding, is a DESIGN choice. The classic "10% rule" was not better than a faster build in a trial (Buist 2008), so 30% is used |
| F4 | Ride length grows 30 min at a time | Easy ride up to the longest ride of the last 4 weeks + 30, at least 60, at most 180 | DESIGN | `aerobic-base-evidence.md`: long easy rides to 3 hours are fine; the step size is a rule of thumb |
| F5 | Easy/hard balance on the bike | A hard ride (sweet spot or harder) is offered only with knee 0-2, not feeling rough, none in the last 48 h and fewer than 2 in the last 7 days | PARTLY | Polarised / 80-20 training (Seiler; Stöggl 2014). Already used by the bike coach |
| F6 | Strength twice a week, 48 h apart | No strength within 48 h of the last; 2 a Mon-Sun week is the dose; a missed one is never made up | EVIDENCE (twice beats once, Schoenfeld 2016 meta-analysis) / DESIGN (48 h, never catch up: Calum's strength plan) | |
| F7 | Which routine | A and B alternate (last logged A or B decides); under 20 min or a rough day: C; under 30 min: A/B "Short 20" (2 sets) | DESIGN | Calum's strength plan, section 2 |
| F8 | Knee layer on strength | Knee 3-4 or a flare in the last 7 days: squat bodyweight only to a high box, pain-free range, no progression; 5-6: no squat; jumps and landings only after 2 clean run-walks | DESIGN | Added after the Dec 2026 flare: the strength plan was written "not adapted around the ITB history" |
| F9 | Run = the knee-gated ladder | "Run" gives what `RunStageLogic` allows: walking only, then run-walk (1/2 x 8, 2/1 x 8, 3/1 x 6, 5/1 x 5), then continuous 10-30 min, then intervals, then race runs. Each step needs a clean run (knee 0-2/10, no flare in 7 days). Run-walks until 4 clean ones in a row, then proper runs | PARTLY | Staged return after ITB pain is clinical consensus, not trials (`hyrox-plan-evidence.md`) |
| F10 | Leaving walking only | 14 calm days with at least 4 knee-rated sessions at 2/10 or less, and no flare (3+) for 7 days. The verdict shows the earliest date | DESIGN | Same rule as before (`RunStageLogic`) |
| F11 | A day between runs | No run if one was logged today or yesterday | DESIGN | Same as the race plan rule ("no two run days in a row before intervals") |
| F12 | Run-walk sized to the time | The step's repeats, fewer if time is short (at least 3), after a 5 min walk; spare time: walk or easy spin | DESIGN | |
| F13 | Walks | Up to the longest walk of the last 4 weeks + 30, at least 90, at most 180; knee 3+: flat, up to 30 | DESIGN | |
| F14 | Hip routine is always fine | Any knee score, as long as it doesn't hurt | PARTLY | Hip-abductor strength is the mainstay of ITB rehab (clinical consensus) |
| F15 | Physio note | Shown with any sore-knee verdict while `RunStageLogic` says pain has stepped back or persisted | DESIGN | Same note as before; the app is not a medical tool |

## What a good week is in free choice

The Home ring counts sessions logged this Mon-Sun week (knee care not counted) against the "sessions per week" setting. There is no gym 2 / treadmill 3 target any more, and the evening reminder names no activity.

## Honest limits

- The knee lines and the 30% weekly step are rules of thumb. No trial tells us the right numbers for one person returning from ITB pain.
- The 7-day ceiling counts minutes, not intensity. A week of hard rides and a week of easy ones count the same; the hard-ride limit (F5) covers part of that.
- The app trusts the knee score it is given. Scoring the worst moment of the session (as Calum does) is the safer habit.
