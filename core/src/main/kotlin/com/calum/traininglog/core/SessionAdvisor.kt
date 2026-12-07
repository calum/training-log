package com.calum.traininglog.core

/** How well a rule is backed. Shown next to every advisor reason (docs/bike-coach-spec.md section 3). */
enum class EvidenceTag { EVIDENCE, PARTLY, DESIGN }

@kotlinx.serialization.Serializable
data class Reason(val tag: EvidenceTag, val text: String)

enum class AdviceKind { BIKE, STRENGTH_GYM, STRENGTH_HOME, HIP_ROUTINE, EASY_SPIN, REST }

/**
 * One suggested session. [minutes] is the time to spend on the session itself (0 for REST; for the gym it is the
 * lifting time, travel comes on top). [category] and [bike] are set for BIKE and EASY_SPIN when the ride fits.
 */
data class Suggestion(
    val kind: AdviceKind,
    val minutes: Int,
    val description: String,
    val category: BikeCategory? = null,
    val bike: BikePrescription? = null,
)

data class Advice(val primary: Suggestion, val alternative: Suggestion?, val reasons: List<Reason>)

/**
 * Pure rules behind "I have some time" (docs/bike-coach-spec.md D5 to D7). Only [Coach.advise] may call this
 * (`CoachRulesTest`). Sized to the minutes given, never padded; a hard session is stepped down, never cut down.
 * Every threshold here is a DESIGN choice unless a reason says otherwise.
 */
object SessionAdvisor {
    const val SHORT_DAY_LINE = 20
    const val HIP_ROUTINE_MIN = 10
    const val HOME_SINGLE_LEG_MIN = 20
    const val HOME_MIN = HOME_SINGLE_LEG_MIN + HIP_ROUTINE_MIN
    private const val GYM_LIFT_MIN = 30
    private const val ALT_PERCENT = 0.65
    private const val KNEE_NO_SQUAT = 5
    private const val KNEE_GENTLE_ONLY = 7

    /** Null when the slot is SIM or REST (the existing plan flow stays). Slot null = free choice by feeling and time. */
    fun advise(slot: PlannedSession?, minutes: Int, feeling: Feeling, kneePain: Int, settings: UserSettings, ftp: Int?): Advice? {
        if (slot != null && (slot.kind == SessionKind.SIM || slot.kind == SessionKind.REST)) return null
        val reasons = mutableListOf<Reason>()
        val knee = kneePain.coerceIn(0, 10)
        if (feeling == Feeling.ILL || minutes <= 0) {
            reasons += Reason(EvidenceTag.DESIGN, if (feeling == Feeling.ILL) "Unwell means rest today." else "No time given, so nothing to size a session to.")
            return Advice(Suggestion(AdviceKind.REST, 0, "Rest today. Nothing needed."), null, reasons)
        }
        if (feeling == Feeling.ROUGH) reasons += Reason(EvidenceTag.DESIGN, "Feeling rough means easy only today.")
        val easyOnly = feeling == Feeling.ROUGH || knee >= KNEE_GENTLE_ONLY
        if (knee >= KNEE_GENTLE_ONLY && feeling != Feeling.ROUGH) reasons += Reason(EvidenceTag.DESIGN, "Knee score $knee: gentle work only.")

        if (slot?.kind == SessionKind.STRENGTH) return strength(minutes, knee, easyOnly, feeling, settings, ftp, reasons)

        if (minutes < SHORT_DAY_LINE) {
            reasons += Reason(EvidenceTag.DESIGN, "Under $SHORT_DAY_LINE minutes: the hip routine or an easy spin, never a cut-down hard session.")
            reasons += anyActivity()
            val spin = if (minutes >= BikePrescriber.MIN_MINUTES) easySpin(minutes, ftp) else null
            val hip = hip(minOf(minutes, HIP_ROUTINE_MIN))
            return if (spin != null) Advice(spin, shorter(hip, minutes), reasons) else Advice(hip, null, reasons)
        }

        var cat = categoryFor(slot, feeling, easyOnly)
        // Easy riding can fill any amount of time; hard work is warm-up, a few blocks and a cool-down, so each type has a
        // longest sensible length (BikePrescriber.longest).
        val longest = BikePrescriber.longest(cat)
        val rideMinutes = if (longest != null) minOf(minutes, longest) else minutes
        val rx = fitStepping(cat, rideMinutes, ftp)
        if (rx.category == cat && rideMinutes < minutes) {
            reasons += Reason(EvidenceTag.DESIGN, "A ${cat.label.lowercase()} session is kept to about $rideMinutes minutes. With $minutes minutes, ride easy before or after it if you want more time on the bike.")
        }
        if (rx.category != cat) {
            reasons += Reason(EvidenceTag.DESIGN, "${cat.label} needs more time than $minutes minutes, so this steps down to ${rx.category.label}.")
            cat = rx.category
        }
        reasons += if (cat.isHard) Reason(EvidenceTag.PARTLY, "Hard work is kept to about a fifth of the week; the rest stays easy.")
        else Reason(EvidenceTag.PARTLY, "Easy riding keeps the roughly 80 percent easy, 20 percent hard balance.")
        reasons += anyActivity()
        val primary = bike(rx)
        return Advice(primary, bikeAlternative(cat, rideMinutes, ftp), reasons)
    }

    private fun anyActivity() = Reason(EvidenceTag.EVIDENCE, "Any amount of activity counts; there is no minimum bout length (WHO 2020).")

    private fun categoryFor(slot: PlannedSession?, feeling: Feeling, easyOnly: Boolean): BikeCategory = when {
        easyOnly -> BikeCategory.RECOVERY
        slot == null -> if (feeling == Feeling.GOOD) BikeCategory.SWEET_SPOT else BikeCategory.ENDURANCE
        slot.kind == SessionKind.KEY -> when {
            slot.rpeTarget.last >= 9 -> BikeCategory.VO2MAX
            slot.rpeTarget.last == 8 -> BikeCategory.THRESHOLD
            else -> BikeCategory.SWEET_SPOT
        }
        else -> BikeCategory.ENDURANCE // LONG_EASY, EASY
    }

    /** Steps down until the time fits. RECOVERY fits from 10 minutes, so callers must pass at least that. */
    private fun fitStepping(start: BikeCategory, minutes: Int, ftp: Int?): BikePrescription {
        var c: BikeCategory? = start
        while (c != null) {
            BikePrescriber.fit(c, minutes, ftp)?.let { return it }
            c = c.stepDown
        }
        error("no category fits $minutes minutes")
    }

    private fun bike(rx: BikePrescription) = Suggestion(AdviceKind.BIKE, rx.minutes, rx.description, rx.category, rx)

    private fun easySpin(minutes: Int, ftp: Int?): Suggestion? =
        BikePrescriber.fit(BikeCategory.RECOVERY, minutes, ftp)?.let { Suggestion(AdviceKind.EASY_SPIN, minutes, it.description, it.category, it) }

    private fun hip(minutes: Int) = Suggestion(
        AdviceKind.HIP_ROUTINE, minutes,
        if (minutes >= HIP_ROUTINE_MIN) "The $HIP_ROUTINE_MIN minute hip and knee routine." else "The start of the hip and knee routine, $minutes min.",
    )

    private fun altMinutes(primary: Int) = Math.round(primary * ALT_PERCENT).toInt()

    /** The easy-spin / hip fallback used on short days: about 65 percent of [minutes], never longer than the other option. */
    private fun shorter(other: Suggestion, minutes: Int): Suggestion = hip(minOf(other.minutes, altMinutes(minutes)).coerceAtLeast(1))

    private fun bikeAlternative(cat: BikeCategory, minutes: Int, ftp: Int?): Suggestion {
        val m = altMinutes(minutes)
        // The step-down keeps hard work out of a shorter slot; a hard category only survives if it still fits.
        val rx = if (m >= BikePrescriber.MIN_MINUTES) fitStepping(cat, m, ftp) else null
        return rx?.let { bike(it) } ?: hip(minOf(m, HIP_ROUTINE_MIN).coerceAtLeast(1))
    }

    private fun strength(minutes: Int, knee: Int, easyOnly: Boolean, feeling: Feeling, s: UserSettings, ftp: Int?, reasons: MutableList<Reason>): Advice {
        if (feeling == Feeling.ROUGH && knee < KNEE_GENTLE_ONLY) {
            reasons += Reason(EvidenceTag.DESIGN, "On a rough day the bike is the fallback; it does not replace strength, so strength comes back when you feel better.")
            val spin = when {
                minutes < BikePrescriber.MIN_MINUTES -> null
                minutes < SHORT_DAY_LINE -> easySpin(minutes, ftp)
                else -> bike(fitStepping(BikeCategory.RECOVERY, minutes, ftp))
            }
            return if (spin != null) Advice(spin, shorter(hip(HIP_ROUTINE_MIN), minutes), reasons)
            else Advice(hip(minOf(minutes, HIP_ROUTINE_MIN)), null, reasons)
        }
        if (knee >= KNEE_GENTLE_ONLY) {
            reasons += Reason(EvidenceTag.DESIGN, "Knee score $knee: gentle mobility only, no loaded work.")
            return Advice(hip(minOf(minutes, HIP_ROUTINE_MIN)), null, reasons)
        }
        val noSquat = knee >= KNEE_NO_SQUAT
        if (noSquat) reasons += Reason(EvidenceTag.DESIGN, "Knee score $knee: squat variants dropped.")
        val travel = s.travelMinEachWay
        val gymNeeds = 2 * travel + maxOf(GYM_LIFT_MIN, s.minLiftingMin)
        if (minutes >= gymNeeds) {
            val lift = minutes - 2 * travel
            reasons += Reason(EvidenceTag.EVIDENCE, "Heavy loads at the gym build strength better than light loads; muscle growth is similar (Schoenfeld 2017).")
            reasons += Reason(EvidenceTag.DESIGN, "The gym fits: $minutes min covers about $lift min lifting plus $travel min each way travelling.")
            val gym = Suggestion(AdviceKind.STRENGTH_GYM, lift, "Gym strength, about $lift min lifting (plus travel)." + if (noSquat) " Leave the squat variants out." else "")
            return Advice(gym, homeStrength(minutes, noSquat), reasons)
        }
        reasons += Reason(EvidenceTag.DESIGN, "The gym needs about $gymNeeds minutes with travel, so this is the home session.")
        reasons += Reason(EvidenceTag.PARTLY, "Light single-leg work taken near failure still builds muscle, but no single-leg bodyweight trial was found.")
        val home = homeStrength(minutes, noSquat)
        return Advice(home, if (home.minutes >= SHORT_DAY_LINE) shorter(hip(HIP_ROUTINE_MIN), home.minutes) else null, reasons)
    }

    /** Home strength sized to [minutes]; never longer than the time given. */
    private fun homeStrength(minutes: Int, noSquat: Boolean): Suggestion {
        val legs = if (noSquat) "single-leg Romanian deadlift, single-leg calf raise, single-leg bridge"
        else "single-leg Romanian deadlift, slow single-leg squat to a chair, single-leg calf raise, single-leg bridge"
        return when {
            minutes >= HOME_MIN -> Suggestion(AdviceKind.STRENGTH_HOME, HOME_MIN,
                "Home strength: $HOME_SINGLE_LEG_MIN min of $legs, near failure, then the $HIP_ROUTINE_MIN min hip and knee routine.")
            minutes >= SHORT_DAY_LINE -> Suggestion(AdviceKind.STRENGTH_HOME, minutes,
                "Home: the $HIP_ROUTINE_MIN min hip and knee routine, then ${minutes - HIP_ROUTINE_MIN} min of easy bike.")
            else -> hip(minOf(minutes, HIP_ROUTINE_MIN))
        }
    }
}
