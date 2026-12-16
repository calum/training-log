package com.calum.traininglog.core

/**
 * The three home strength routines from Calum's own strength plan ("Your home strength plan: A, B and C", a Claude Docs
 * page made outside this app). A and B alternate; C is the short stand-in that counts as the week's session. The plan's
 * own rules: about 25 minutes, 2 sessions a week, never two to catch up, effort by reps left in the tank, never to failure.
 *
 * The app adds a knee layer the original plan left out on purpose (it was written "not adapted around the ITB history";
 * that changed after the December 2026 flare): impact work only once running is back, and the loaded single-leg squat
 * only with a calm knee. See docs/free-choice-rules.md.
 */
enum class HomeRoutine(val letter: String) { A("A"), B("B"), C("C") }

/** How much the knee allows in a strength session today. */
enum class KneeMode {
    /** Knee calm: the routine as written, loaded single-leg squat included. */
    NORMAL,
    /** Knee 3/10 or a flare in the last 7 days: a two-leg sit-to-stand or a wall sit instead of the single-leg squat. */
    CAREFUL,
    /** Knee 4/10 or more (or 3 with a flare in the last 48 h): no squat at all. */
    NO_SQUAT,
}

object HomeRoutines {
    const val FULL_MIN = 30
    const val SHORT_MIN = 20
    const val C_MIN = 12

    /** The last A or B logged, or null. C never changes the order. */
    fun lastAB(records: List<SessionRecord>): HomeRoutine? =
        records.filter { it.homeRoutine == "A" || it.homeRoutine == "B" }.maxWithOrNull(compareBy({ it.date }, { it.id }))
            ?.let { if (it.homeRoutine == "A") HomeRoutine.A else HomeRoutine.B }

    /** The A/B routine after the last logged one (A when none). */
    fun nextAB(records: List<SessionRecord>): HomeRoutine = if (lastAB(records) == HomeRoutine.A) HomeRoutine.B else HomeRoutine.A

    fun minutes(r: HomeRoutine, full: Boolean): Int = when {
        r == HomeRoutine.C -> C_MIN
        full -> FULL_MIN
        else -> SHORT_MIN
    }

    /** One line naming what is in the routine, for a glance. */
    fun summary(r: HomeRoutine, knee: KneeMode): String {
        val squat = when (knee) { KneeMode.NORMAL -> "single-leg squat"; KneeMode.CAREFUL -> "two-leg sit-to-stand"; KneeMode.NO_SQUAT -> null }
        val parts = when (r) {
            HomeRoutine.A -> listOfNotNull(squat, "pull-ups", "single-leg deadlift", "push-ups", "calf raises", "hip block")
            HomeRoutine.B -> listOfNotNull(squat, "chin-ups", "single-leg hip thrust", "pike push-ups", "calf hold", "hip block")
            HomeRoutine.C -> listOfNotNull(squat, "pull-ups", "single-leg deadlift or hip thrust", "calf raises")
        }
        return parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }

    /** The routine as steps to follow. [full] is 3 working sets, otherwise 2 ("Short 20"). */
    fun steps(r: HomeRoutine, full: Boolean, knee: KneeMode, impact: Boolean, kneeScore: Int): List<String> {
        val sets = if (full) 3 else 2
        val squat: (String) -> String? = { loaded ->
            when (knee) {
                KneeMode.NORMAL -> loaded
                KneeMode.CAREFUL -> "Two-leg sit-to-stand from a high box or chair, 2 x 8, or a wall sit with the knees bent 45-60 degrees, 3 x 20 s. Only with no outer-knee pain; leave it out if it hurts."
                KneeMode.NO_SQUAT -> null
            }
        }
        val hip = "Hip block, 5 min: side plank 2 x 30 s each side, side-lying hip abduction 2 x 12 each side."
        // No squats in the warm-up on a sore knee: glute bridges instead.
        val warmSquat = if (knee == KneeMode.NORMAL) "10 bodyweight squats" else "10 glute bridges"
        val out = mutableListOf<String>()
        when (r) {
            HomeRoutine.A -> {
                out += "Warm-up, 4 min: $warmSquat, 10 good mornings, 10 slow calf raises, 20 s dead hang and 5 push-ups."
                if (impact) out += "Pogo rebounds, 2 x 10 quick, stiff-ankle contacts. Rest 45 s."
                squat("Single-leg squat to a box with the 8 kg kettlebell, $sets x 4-6 per leg, 3 s down, 2-3 reps left in the tank.")?.let { out += it }
                out += "Pull-ups, $sets x 5-7, 2 s lowering, 2-3 reps left in the tank."
                out += "Single-leg Romanian deadlift with the kettlebell, $sets x 8-10 per leg, 3 s lowering."
                out += "Feet-raised push-ups, $sets x 8-10."
                out += "Single-leg calf raise off a stair with the kettlebell, $sets x 8-10 per leg, 3 s down, 2 s pause."
                out += hip
            }
            HomeRoutine.B -> {
                out += "Warm-up, 4 min: $warmSquat, 10 good mornings, 10 slow calf raises, 20 s dead hang and 5 push-ups."
                if (impact) out += "Stick landings, 2 x 5 stepping off 15-20 cm, land on both feet and hold 2 s. Rest 45 s."
                squat("Single-leg squat with a 3 s pause at the bottom, 8 kg kettlebell, $sets x 4-6 per leg, 2-3 reps left in the tank.")?.let { out += it }
                out += "Chin-ups, $sets x 5-7, 2 s lowering, 2-3 reps left in the tank."
                out += "Single-leg hip thrust, shoulders on a sofa or chair, kettlebell on the hip, $sets x 8-10 per leg."
                out += "Pike push-ups, $sets x 6-8."
                out += "Single-leg calf hold at the top, kettlebell in hand, $sets x 15-20 s per leg, hard but not maximal."
                out += hip
            }
            HomeRoutine.C -> {
                out += "Mini warm-up, 2 min: $warmSquat, 5 hip hinges, 5 calf raises."
                out += "2 rounds, 60-90 s rest after each:"
                squat("  Single-leg squat with the kettlebell, 5 per leg, 2 reps left in the tank.")?.let { out += "  " + it.trimStart() }
                out += "  Pull-ups, 5-6, 2-3 reps left in the tank."
                out += "  Single-leg Romanian deadlift or hip thrust, 8 per leg."
                out += "  Single-leg calf raise, 8 per leg."
            }
        }
        if (knee == KneeMode.NO_SQUAT) out += "Squat left out today: knee $kneeScore/10."
        if (!impact && r != HomeRoutine.C) out += "No jumps or landings until running is back with a calm knee."
        if (knee != KneeMode.NORMAL) out += "Hold the sets and reps; no progression until the knee has been 2/10 or less for a week."
        return out
    }
}
