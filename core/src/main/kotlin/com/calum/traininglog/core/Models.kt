package com.calum.traininglog.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.builtins.SetSerializer
import java.time.DayOfWeek
import java.time.LocalDate

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

object DayOfWeekSerializer : KSerializer<DayOfWeek> {
    override val descriptor = PrimitiveSerialDescriptor("DayOfWeek", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: DayOfWeek) = encoder.encodeString(value.name)
    override fun deserialize(decoder: Decoder): DayOfWeek = DayOfWeek.valueOf(decoder.decodeString())
}

object DayOfWeekSetSerializer : KSerializer<Set<DayOfWeek>> by SetSerializer(DayOfWeekSerializer)

/** Kit sets are stored as lists of enum names. Unknown names (from a newer app) are not expected; they would fail loudly. */
object HyroxGearSetSerializer : KSerializer<Set<HyroxGear>> by SetSerializer(kotlinx.serialization.serializer<HyroxGear>())

object LocalDateSetSerializer : KSerializer<Set<LocalDate>> by SetSerializer(LocalDateSerializer)

enum class Feeling { GOOD, OKAY, ROUGH, ILL }
/** Append new values at the END only: records store the enum by name, and old files must keep decoding. */
enum class SessionType { GYM, TREADMILL, CORE, HIKE, HYROX, BIKE }

/**
 * Sessions counted as "other" in weekly stats (never in the gym or treadmill targets). BIKE is included: the
 * gym / treadmill / other split (Home week card, Progress bars, text export) has no bike column, and leaving rides
 * out would make "sessions done" no longer add up and hide them from the charts.
 */
val SessionType.countsAsOther: Boolean get() = this == SessionType.CORE || this == SessionType.HIKE || this == SessionType.HYROX || this == SessionType.BIKE
enum class MissReason { ROUGH_DAY, AT_LIMIT }
enum class Effort { TOO_EASY, JUST_RIGHT, TOO_HARD }

@Serializable
data class LoggedSet(
    val weightKg: Double,
    val reps: Int,
    val targetReps: Int,
    val rir: Int? = null,
    /** Home calf ladder level (1-6) this set was done at; null for every other exercise and for older logs. */
    val level: Int? = null,
)

@Serializable
data class ExerciseLog(
    val exerciseId: String,
    val sets: List<LoggedSet>,
    val missReason: MissReason? = null,
    /** Display name for free-text exercises (ids like `custom:cable_face_pull`); null for library exercises. */
    val customName: String? = null,
    /** Movement group chosen for a free-text exercise (e.g. "vertical-pull"); null when none/library. */
    val customMovement: String? = null,
)

@Serializable
data class TreadmillLog(
    val style: TreadmillStyle,
    val plannedSec: Int,
    val completedSec: Int,
    val effort: Effort? = null,
    /** Estimated from the plan's speeds and inclines (see [TreadmillStatsCalc]); null on older sessions. */
    val distanceM: Int? = null,
    val climbM: Int? = null,
    val kcal: Int? = null,
    /** Seconds of actual running in a run or run-walk logged by hand (the rest was walking); null otherwise. */
    val runSec: Int? = null,
)

/**
 * One Hyrox station in a session. [distanceM] / [reps] are the TOTAL done at [weightKg] (per hand for the
 * farmers carry). [rpe] is 1-10, [technique] 1-3 (1 = needs work), [level] the ladder level that was prescribed.
 */
@Serializable
data class StationLog(
    val stationId: String,
    val weightKg: Double? = null,
    val distanceM: Int? = null,
    val reps: Int? = null,
    val seconds: Int? = null,
    val rpe: Int? = null,
    val technique: Int? = null,
    val level: Int? = null,
    /**
     * How much work (metres or reps) this block was meant to be, when that was less than the full level
     * (a plan fitted to a short session, or ended early). Null means 'the level's full work'. A shortened
     * block that was completed is neither 'hard' nor a reason to move up.
     */
    val plannedWork: Int? = null,
)

@Serializable
data class SessionRecord(
    val id: String,
    @Serializable(with = LocalDateSerializer::class) val date: LocalDate,
    val type: SessionType,
    val minutesAvailable: Int,
    val minutesActual: Int,
    val feeling: Feeling,
    val kneePain: Int? = null,
    val dayLabel: String? = null,
    val deload: Boolean = false,
    val exercises: List<ExerciseLog> = emptyList(),
    val treadmill: TreadmillLog? = null,
    val note: String? = null,
    val stations: List<StationLog> = emptyList(),
    /** Set on a finished Hyrox SIMULATION: its format, loads, run mode and total time (see [HyroxSim]). Null otherwise. */
    val sim: SimMeta? = null,
    /** Ride details of a BIKE session. Null on every older record and on rides logged with minutes only. */
    val ride: RideLog? = null,
    /** The home strength routine done ("A", "B" or "C", see [HomeRoutines]); null on everything else and older records. */
    val homeRoutine: String? = null,
)

/** The `dayLabel` of a home strength session logged from the advice ("Log it"): a GYM record with no exercises. */
const val HOME_STRENGTH_LABEL = "Home strength"

/** The `dayLabel` of a treadmill-type record that is a run or a run-walk (the knee-gated run stage counts labels starting with "Run"). */
const val RUN_WALK_LABEL = "Run-walk"
const val RUN_LABEL = "Run"

/**
 * True for a home strength log (see [HOME_STRENGTH_LABEL]): a GYM record with no exercises. It counts as strength for
 * the week and matches a planned strength session, but it is not a barbell session, so it must not move the gym
 * break, easing-in or deload clocks. Plain gym logs and older records are untouched by this.
 */
val SessionRecord.isHomeStrength: Boolean get() = type == SessionType.GYM && exercises.isEmpty() && dayLabel == HOME_STRENGTH_LABEL

/**
 * What the user chose to note about a ride. Every field is optional. [tss] is the training load; [tssEstimated] is
 * true when it was worked out from average watts and FTP rather than typed in from a head unit. Private: never
 * written to the public export.
 */
@Serializable
data class RideLog(
    val category: BikeCategory? = null,
    val avgWatts: Int? = null,
    val normalizedWatts: Int? = null,
    val tss: Int? = null,
    val tssEstimated: Boolean = false,
)

/** Persisted user state that is not a session: calibration and tuning. */
@Serializable
data class Profile(
    val treadmill: Calibration = Calibration(),
    @Serializable(with = LocalDateSerializer::class) val lastDeload: LocalDate? = null,
    /** Weekdays that are rest days every week. Default Tuesday and Friday (older saved data without the field gets this too). */
    @Serializable(with = DayOfWeekSetSerializer::class) val restWeekdays: Set<DayOfWeek> = DEFAULT_REST_WEEKDAYS,
    @Serializable(with = LocalDateSetSerializer::class) val restDates: Set<LocalDate> = emptySet(),
    @Serializable(with = LocalDateSetSerializer::class) val workoutOverrides: Set<LocalDate> = emptySet(),
    /** Plan screen headline target (lift id and kg). */
    val headlineExerciseId: String = "squat",
    val headlineKg: Double = 100.0,
    /** User-editable tuning (starting weights, increments, rest times, targets...). */
    val settings: UserSettings = UserSettings(),
    /** Training blocks and their history. */
    val blocks: BlockState = BlockState(),
    /** Race plan: moved and skipped sessions, and the replan alert snooze (see [PlanAdjustments]). */
    val planAdjustments: PlanAdjustments = PlanAdjustments(),
    /** Mat routine progression: the seconds and variant last done per exercise id, and how it went (see [CoreProgression]). */
    val coreProgress: Map<String, CoreProgressEntry> = emptyMap(),
    /**
     * Weekly check-ins: the answers and the accepted changes (see [WeeklyCheckIn]). PRIVATE: feelings and notes stay on
     * the phone. Never part of the public export, the public import or the GitHub files (privacy tests). Schema 4.
     */
    val checkIns: List<WeeklyCheckIn.Record> = emptyList(),
)

/** Rest weekdays a new (or older, field-less) profile starts with: Tuesday and Friday. */
val DEFAULT_REST_WEEKDAYS: Set<DayOfWeek> = setOf(DayOfWeek.TUESDAY, DayOfWeek.FRIDAY)

fun roundTo(x: Double, step: Double): Double = Math.round(x / step) * step
