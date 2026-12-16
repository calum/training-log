package com.calum.traininglog.core

/**
 * The three home strength routines from Calum's own strength plan ("Your home strength plan: A, B and C", a Claude Docs
 * page made outside this app). A and B alternate; C is the short stand-in that counts as the week's session. The plan's
 * own rules: about 25 minutes, 2 sessions a week, never two to catch up, effort by reps in reserve (RIR), never to failure.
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
    /** Knee 3-4/10 or a flare in the last 7 days: bodyweight squat to a high box, in a pain-free range only. */
    CAREFUL,
    /** Knee 5-6/10: no squat at all. */
    NO_SQUAT,
}

object HomeRoutines {
    const val FULL_MIN = 30
    const val SHORT_MIN = 20
    const val C_MIN = 12

    /** The A/B routine after the last logged one (A when none). C never changes the order. */
    fun nextAB(records: List<SessionRecord>): HomeRoutine {
        val last = records.filter { it.homeRoutine == "A" || it.homeRoutine == "B" }.maxWithOrNull(compareBy({ it.date }, { it.id }))
        return if (last?.homeRoutine == "A") HomeRoutine.B else HomeRoutine.A
    }

    fun minutes(r: HomeRoutine, full: Boolean): Int = when {
        r == HomeRoutine.C -> C_MIN
        full -> FULL_MIN
        else -> SHORT_MIN
    }

    /** The routine as steps to follow. [full] is 3 working sets, otherwise 2 ("Short 20"). */
    fun steps(r: HomeRoutine, full: Boolean, knee: KneeMode, impact: Boolean, kneeScore: Int): List<String> {
        val sets = if (full) 3 else 2
        val squat: (String) -> String? = { loaded ->
            when (knee) {
                KneeMode.NORMAL -> loaded
                KneeMode.CAREFUL -> "Single-leg squat to a high box or chair, bodyweight only, 2 x 5 per leg at RIR 3. Only in a range with no outer-knee pain; leave it out if it hurts."
                KneeMode.NO_SQUAT -> null
            }
        }
        val hip = "Hip block, 5 min: side plank 2 x 30 s each side, side-lying hip abduction 2 x 12 each side."
        val out = mutableListOf<String>()
        when (r) {
            HomeRoutine.A -> {
                out += "Warm-up, 4 min: 10 bodyweight squats, 10 good mornings, 10 slow calf raises, 20 s dead hang and 5 push-ups."
                if (impact) out += "Pogo rebounds, 2 x 10 quick, stiff-ankle contacts. Rest 45 s."
                squat("Single-leg squat to a box with the 8 kg kettlebell, $sets x 4-6 per leg, 3 s down, RIR 2-3.")?.let { out += it }
                out += "Pull-ups, $sets x 5-7, 2 s lowering, RIR 2-3."
                out += "Single-leg Romanian deadlift with the kettlebell, $sets x 8-10 per leg, 3 s lowering."
                out += "Feet-raised push-ups, $sets x 8-10."
                out += "Single-leg calf raise off a stair with the kettlebell, $sets x 8-10 per leg, 3 s down, 2 s pause."
                out += hip
            }
            HomeRoutine.B -> {
                out += "Warm-up, 4 min: 10 bodyweight squats, 10 good mornings, 10 slow calf raises, 20 s dead hang and 5 push-ups."
                if (impact) out += "Stick landings, 2 x 5 stepping off 15-20 cm, land on both feet and hold 2 s. Rest 45 s."
                squat("Single-leg squat with a 3 s pause at the bottom, 8 kg kettlebell, $sets x 4-6 per leg, RIR 2-3.")?.let { out += it }
                out += "Chin-ups, $sets x 5-7, 2 s lowering, RIR 2-3."
                out += "Single-leg hip thrust, shoulders on a sofa or chair, kettlebell on the hip, $sets x 8-10 per leg."
                out += "Pike push-ups, $sets x 6-8."
                out += "Single-leg calf hold at the top, kettlebell in hand, $sets x 15-20 s per leg, hard but not maximal."
                out += hip
            }
            HomeRoutine.C -> {
                out += "Mini warm-up, 2 min: 10 bodyweight squats, 5 hip hinges, 5 calf raises."
                out += "2 rounds, 60-90 s rest after each:"
                squat("  Single-leg squat with the kettlebell, 5 per leg, RIR 2.")?.let { out += "  " + it.trimStart() }
                out += "  Pull-ups, 5-6, RIR 2-3."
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
