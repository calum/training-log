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
| F2 | Knee lines (today's score) | 0-2 normal; 3-4 no running, no jumps, easy bike up to 45 min, flat walk up to 30 min; 5-6 bike up to 30 min very easy; 7+ hip routine (pain-free parts only) or rest. Any session at 3+ (bike, walk, strength) and every run shows the stop line: stop if the knee gets sorer than at the start or reaches 5/10 (at 5/10 or more: any rise), walk or spin easy for the rest, log the worst moment; and a next-morning check (worse = log a flare, hold running). Bike at 3+: low resistance, cadence 85-95, check saddle height | DESIGN | The stop line is a design choice (pain monitoring, Dec 2026 physio review). The next-morning check borrows from an Achilles pain-monitoring trial (Silbernagel 2007), not an ITB study. Saddle and cadence: standard bike-fit advice for ITB, clinical judgement. The 5 and 7 lines match `SessionAdvisor` |
| F3 | 7-day load ceiling | Riding, running and walking minutes in the last 7 days at most 1.3 x the average week of the 3 weeks before (days 8-28; rounded to 5). Floor 150, but never more than 30 over that average (at least 60), so a quiet spell can't jump straight to 150. While the knee is 3+ or flared in the last 7 days there is no growth: the ceiling is the average week, but below 5/10 a very easy spin or flat walk of up to 30 min still fits as recovery, once a day (not after riding, running or walking that day) and never past the weekly cap setting. Never above the weekly cap setting (which here caps aerobic minutes only). Strength and knee care do not count (F6). When used up, the verdict names the first day 30 min fit again | PARTLY | Nielsen 2014 (novice runners: weekly increases over 30% went with more injuries). Applying it to total minutes, including riding, and the no-growth hold are DESIGN. The "10% rule" was not better than a faster build in a trial (Buist 2008), so 30% is used |
| F4 | Ride length grows 30 min at a time | Easy ride up to the longest ride of the last 4 weeks + 30, at least 60, at most 180 | DESIGN | `aerobic-base-evidence.md`: long easy rides to 3 hours are fine; the step size is a rule of thumb |
| F5 | Easy/hard balance on the bike | A hard ride (sweet spot or harder) is offered only with knee 0-2, no flare in the last 7 days, not feeling rough, none in the last 48 h and fewer than 2 in the last 7 days | PARTLY | Polarised / 80-20 training (Seiler; Stöggl 2014). Already used by the bike coach |
| F6 | Strength twice a week, 48 h apart | No strength within 48 h of the last; 2 a Mon-Sun week is the dose; a missed one is never made up | PARTLY (twice a week is a good dose: twice beat once in Schoenfeld 2016, but much of the gap goes when weekly volume is equal, Schoenfeld 2019) / DESIGN (48 h, never catch up: Calum's strength plan) | |
| F7 | Which routine | A and B alternate (last logged A or B decides); under 20 min or a rough day: C; under 30 min: A/B short version (2 sets); under 12 min: the hip routine instead | DESIGN | Calum's strength plan, section 2 |
| F8 | Knee layer on strength | Knee 3, or a flare in the last 7 days: the single-leg squat is swapped for a two-leg sit-to-stand to a high box or a wall sit at 45-60 degrees of knee bend (away from the ~30 degree ITB zone); the warm-up swaps squats for glute bridges whenever the knee is sore; knee 4+ (or 3 with a flare in the last 48 h): no squat; any exercise that hurts the outer knee is left out; jumps and landings only after 2 clean run-walks. The headline says "Go gently" | DESIGN | Single-leg squat loads the ITB near 30 degrees of knee bend (clinical judgement, Dec 2026 physio review). Hip thrust, RDL, calf work, side plank and abduction stay: low ITB friction |
| F9 | Run = the knee-gated ladder | "Run" gives what `RunStageLogic` allows: walking only, then run-walk (1/2 x 8, 2/1 x 8, 3/1 x 6, 5/1 x 5), then continuous 10-30 min, then intervals, then race runs. Each step needs a clean run (knee 0-2/10, no flare in 7 days). Run-walks until 4 clean ones in a row, then proper runs | PARTLY | Staged return after ITB pain is clinical consensus, not trials (`hyrox-plan-evidence.md`) |
| F10 | Leaving walking only | 14 calm days with at least 4 knee-rated sessions at 2/10 or less, and no flare (3+) for 7 days. The verdict shows the earliest date | DESIGN | Same rule as before (`RunStageLogic`) |
| F11 | A day between runs | No run if one was logged today or yesterday | DESIGN | Same as the race plan rule ("no two run days in a row before intervals") |
| F12 | Run sized to the step | Only the full step is offered (run-walk: all repeats after a 5 min walk; continuous: the full target; intervals and race runs: about 40 min). Less time: not today, a walk or spin instead, because a shorter run would still count as a step up. Spare time: walk or easy spin. Not on a rough day | DESIGN | Code review: shortened runs let the ladder be climbed on less volume |
| F13 | Walks | Up to the longest walk of the last 4 weeks + 30, at least 90, at most 180; knee 3+: flat, up to 30; a rough day: up to 30 | DESIGN | |
| F14 | Hip routine is always fine | Any knee score, as long as it doesn't hurt; 7+: only the pain-free parts, with red flags (swelling, locking, giving way, night or rest pain: see a physio or GP) | PARTLY | Hip-abductor strength is a mainstay of ITB rehab (small studies such as Fredericson 2000, an uncontrolled series, and clinical consensus) |
| F15 | Physio note | Shown with any sore-knee verdict while `RunStageLogic` says pain has stepped back or persisted | DESIGN | Same note as before; the app is not a medical tool |

## What a good week is in free choice

The Home ring counts sessions logged this Mon-Sun week (knee care not counted) against the "sessions per week" setting. There is no gym 2 / treadmill 3 target any more, and the evening reminder names no activity.

## Honest limits

- The knee lines and the 30% weekly step are rules of thumb. No trial tells us the right numbers for one person returning from ITB pain.
- The 7-day ceiling counts minutes, not intensity. A week of hard rides and a week of easy ones count the same; the hard-ride limit (F5) covers part of that.
- The app trusts the knee score it is given. Scoring the worst moment of the session (as Calum does) is the safer habit.
- Each run-walk step needs one clean run. A physio review (Dec 2026) suggested two clean runs per step from 3/1 upward, and counting a run as clean only if the next morning is calm too. That changes `RunStageLogic`, which is shared with the race plan, so it is a follow-up, not in this version. Until then the next-morning check on screen asks you to log a worse morning as a flare.
- The no-growth hold while sore stops growth, not movement: a 30 min recovery spin or flat walk still fits below 5/10. It is limited to once a day, not per week.

## Review history

- Dec 2026, round 2: stop line on strength and walks too, no squats in a sore-knee warm-up, a 30 min recovery allowance under the hold, honest DESIGN tag for the load rule outside running, no hard ride within 7 days of a flare, red flags at 7+.
- Dec 2026, round 1: physio content review and code review. Added the stop line and next-morning check, fixed the Silbernagel citation, dropped the single-leg squat from knee 3, the no-growth hold and the lower floor, full run steps only, the harder ride logged as hard, no run on a rough day, and softer evidence tags.
