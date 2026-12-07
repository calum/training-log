# Bike coach: evidence and limits

The bike coach recommends a session category and a plain description sized to the time you have, how you feel and your knee score. You then pick a matching workout in the MyWhoosh catalogue yourself and log the ride by hand. There are no workout files and no sync (MyWhoosh has no public API and its terms forbid copying workouts).

Every rule in the app carries a tag: **EVIDENCE** (backed by a guideline or trial), **PARTLY** (backed, with a gap) or **DESIGN** (an app choice, not a finding). Where the research does not settle a number, it is DESIGN and says so. Sources were read as abstracts or commentary only, so treat "moderate" as "plausible, not verified in full text".

## Rules and how strong each is

| Rule | Basis | Tag |
|---|---|---|
| Any amount of activity counts; there is no minimum bout, so 25 minutes gets a 25 minute session | WHO 2020 guidelines dropped the 10 minute bout rule (read via commentary: https://www.doi.org/10.1186/S12966-020-01048-W) | EVIDENCE |
| Heavy gym loads build strength better than light loads; muscle growth is similar | Schoenfeld et al. 2017 meta-analysis https://pubmed.ncbi.nlm.nih.gov/28834797/ and a 2021 network meta-analysis https://pubmed.ncbi.nlm.nih.gov/33433148/ | EVIDENCE (abstracts only) |
| Home single-leg work taken near failure still builds muscle | Same reviews (their trials went to failure). No single-leg bodyweight trial was found, and the heavy-load advantage shrinks when tested on a different movement | PARTLY |
| About 80 percent easy, 20 percent hard across the week | `docs/hyrox-plan-evidence.md` source 1; moderate for VO2peak, weak for performance | PARTLY |
| Short low-volume intervals can match moderate riding for VO2max | https://pubmed.ncbi.nlm.nih.gov/30733142/ (time efficiency only, cycling effect smaller). **Not used** to prescribe hard work on short days | not used |
| Feeling steps a category down: rough means easy, unwell means rest | App rule. Reviews of feeling-based loading disagree (https://pubmed.ncbi.nlm.nih.gov/35038063/) | DESIGN |
| Under about 20 minutes: the hip routine or an easy spin. Structured work needs about 25 to 35 minutes (sweet spot from 25, threshold from 23, VO2max from 36) | App rule | DESIGN |
| A short day is never a cut-down hard session; if the hard block does not fit, the category steps down | App rule | DESIGN |
| Block lengths and percent-of-FTP ranges per category | App rule | DESIGN |
| Gym when minutes are at least 2 x travel + 30 (50 with 10 minutes each way); otherwise a home single-leg session, chosen automatically | App rule using your own travel time | DESIGN |
| Knee 5 or more drops squat variants; 7 or more is gentle mobility only | Existing knee rules, `docs/hyrox-plan-evidence.md` | DESIGN |
| The bike never replaces strength as a strength stimulus; it is the fallback on a rough day, a flared knee or by choice | App rule | DESIGN |
| Easy and endurance rides fill any time given (typed minutes up to 6 hours); hard sessions keep a longest sensible length (sweet spot 95, threshold 70, VO2max 60 minutes) | Two hours is a rule of thumb, not a physiological limit; impact, not duration, is the main reason running is capped (`docs/aerobic-base-evidence.md`). A hard session is warm-up, blocks and cool-down, so longer is just a longer cool-down | DESIGN |
| Estimated load: IF = average watts / FTP, TSS = hours x IF^2 x 100, shown as an estimate | Standard training-load formula applied to average (not normalised) power, so it understates variable rides | DESIGN, labelled "estimate" |

## Weekly check-in

Once a week (the reminder is Saturday about 09:00, opt-in, and never required) you get a look back at the week, a short tap interview (fatigue, sleep, soreness, stress, knee, next week's days and minutes, gym or home) and a proposal you accept, edit or keep as planned, with an Undo.

- Self-reported wellbeing tracks training load reasonably in a 56-study review (https://bjsm.bmj.com/content/50/5/281.short), but single-item measures are inconsistent in a later one (https://pmc.ncbi.nlm.nih.gov/articles/PMC7534939). So answers are signals, and every threshold is DESIGN.
- It may change only: sessions per week, the weekly minutes cap, rest days, "repeat this week" and "swap this week's hard session for an easy one". It never touches the race date, the taper, race week or saved records.
- A week under 60 percent of the minutes due so far proposes a repeat; knee 5 or more, an unwell day, or several flags (fatigue, poor sleep, soreness, stress) propose an easy week. All DESIGN, except the easy/hard balance reason (PARTLY).
- Answers and accepted changes stay on the phone (and in your own Drive backup if you use it). They are never in the public GitHub export. Proposals are never made for the taper, race week or the maintenance plan.
- "Copy summary for Claude" puts a plain-text summary on the clipboard for changes bigger than the rules cover.

## Honest gaps

- No trial was found for single-leg bodyweight work against gym loads, so the home session is a reasoned substitute, not a proven equivalent.
- Percent-of-FTP ranges and the minimum time for structured work are design choices. FTP is typed in and goes stale until you retest.
- The reminder, notification and tap-to-open were tested in unit tests only, not on a device at release time.
- MyWhoosh catalogue names are never stored or shown; the app only suggests a search term such as "Sweet spot, 45 min".
