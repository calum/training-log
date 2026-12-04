package com.calum.traininglog

import com.calum.traininglog.core.EvidenceTag
import com.calum.traininglog.core.Feeling
import com.calum.traininglog.core.BikeCategory
import com.calum.traininglog.core.Profile
import com.calum.traininglog.core.Reason
import com.calum.traininglog.core.RideLog
import com.calum.traininglog.core.SessionRecord
import com.calum.traininglog.core.SessionType
import com.calum.traininglog.core.TrashedRecord
import com.calum.traininglog.core.UserSettings
import com.calum.traininglog.core.WeeklyCheckIn
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoreTest {
    private lateinit var dir: File
    private var t = LocalDateTime.of(2026, 3, 1, 9, 0)

    @BeforeTest fun setUp() { dir = Files.createTempDirectory("store-test").toFile() }
    @AfterTest fun tearDown() { dir.deleteRecursively() }

    private fun store(migrations: List<Migration> = emptyList(), version: Int = 1) =
        Store(dir, migrations, version) { t }

    private fun rec(id: String, day: Int = 1) = SessionRecord(
        id, LocalDate.of(2026, 2, day), SessionType.HIKE, 60, 60, Feeling.GOOD, note = "n$id",
    )

    private fun data(vararg ids: String) = AppData(ids.map { rec(it) }, Profile())
    private val main get() = File(dir, "training-data.json")
    private val backups get() = File(dir, "backups").listFiles().orEmpty().map { it.name }.sorted()

    @Test fun freshInstallIsEmptyWithoutNote() {
        val s = store()
        assertEquals(emptyList(), s.load().records)
        assertNull(s.lastLoadNote)
        assertFalse(main.exists())
    }

    @Test fun roundTripWritesSchemaVersionAndNoTempFile() {
        val s = store()
        assertTrue(s.save(data("a", "b")))
        assertEquals(listOf("a", "b"), store().load().records.map { it.id })
        assertTrue(main.readText().contains("\"schemaVersion\": 1"))
        assertFalse(File(dir, "training-data.json.tmp").exists())
    }

    @Test fun oldFileWithoutVersionDecodesAsOne() {
        main.writeText("""{"records": [], "profile": {}}""")
        val s = store()
        assertEquals(1, s.load().schemaVersion)
        assertNull(s.lastLoadNote)
        assertEquals(emptyList(), backups) // no migration, so no pre-migration copy
    }

    @Test fun oneSafetyCopyPerDayHoldingThePreviousState() {
        val s = store()
        s.save(data("a"))
        assertEquals(emptyList(), backups) // nothing to protect yet
        s.save(data("a", "b"))
        assertEquals(listOf("training-data-20260301-0900.json"), backups)
        t = t.plusHours(3)
        s.save(data("a", "b", "c"))
        assertEquals(1, backups.size) // still the same day
        // The copy is the state BEFORE the first overwrite of the day.
        val copy = File(dir, "backups").listFiles()!!.single().readText()
        assertTrue(copy.contains("\"id\": \"a\"") && !copy.contains("\"id\": \"b\""))
        t = t.plusDays(1)
        s.save(data("a", "b", "c", "z"))
        assertEquals(2, backups.size)
    }

    @Test fun keepsNewestFourteenDailyPlusOneCopyPerOlderWeek() {
        val s = store()
        s.save(data("seed"))
        repeat(20) { i -> t = t.plusDays(1); s.save(data("seed", "r$i")) }
        val names = backups
        // Daily copies exist for 2 to 21 March 2026 (a Monday is 2 March). The newest 14 (8 to 21 March) stay;
        // of the older ones only the last of the week (7 March) is kept as the weekly copy.
        assertEquals(15, names.size)
        assertEquals("training-data-20260321-0900.json", names.last())
        assertTrue(names.contains("training-data-20260308-0900.json"))
        assertTrue(names.contains("training-data-20260307-0900.json"))
        assertFalse(names.contains("training-data-20260302-0900.json"))
        assertFalse(names.contains("training-data-20260306-0900.json"))
    }

    @Test fun savingFewerRecordsIsRefusedAndTheFileIsUntouched() {
        val s = store()
        s.save(data("a", "b", "c"))
        val before = main.readText()
        assertFalse(s.save(data("a")))
        assertEquals(SaveFailure.SHRINK_REFUSED, s.lastSaveFailure)
        assertEquals(before, main.readText())
        // Same count or more is fine again, and clears the failure.
        assertTrue(s.save(data("a", "b", "c", "d")))
        assertNull(s.lastSaveFailure)
    }

    @Test fun aDeliberateShrinkIsAllowed() {
        val s = store()
        s.save(data("a", "b", "c"))
        assertTrue(s.save(data("a"), allowShrink = true))
        assertEquals(listOf("a"), store().load().records.map { it.id })
        assertTrue(s.save(data("a"))) // the new count is the baseline now
    }

    @Test fun theShrinkGuardAlsoCoversAFreshStoreThatLoadedExistingData() {
        store().save(data("a", "b"))
        val s = store()
        s.load()
        assertFalse(s.save(data("a")))
        assertEquals(listOf("a", "b"), store().load().records.map { it.id })
    }

    @Test fun aFailedWriteIsReportedAndLeavesThePreviousFileIntact() {
        val s = store()
        s.save(data("a"))
        val before = main.readText()
        File(dir, "training-data.json.tmp").mkdirs() // makes writing the temp file impossible
        assertFalse(s.save(data("a", "b")))
        assertEquals(SaveFailure.WRITE_FAILED, s.lastSaveFailure)
        assertEquals(before, main.readText())
        File(dir, "training-data.json.tmp").deleteRecursively()
        assertTrue(s.save(data("a", "b"))) // retry works once the problem is gone
        assertNull(s.lastSaveFailure)
    }

    @Test fun blockedSaveReportsBlocked() {
        main.writeText("""{"schemaVersion": 7, "records": [], "profile": {}}""")
        val s = store(); s.load()
        assertFalse(s.save(data("x")))
        assertEquals(SaveFailure.BLOCKED, s.lastSaveFailure)
    }

    @Test fun snapshotKeepsACopyOfTheCurrentFileThatDailyRotationDoesNotPushOut() {
        val s = store()
        s.save(data("a", "b"))
        assertTrue(s.snapshot("restore"))
        val snap = File(dir, "backups").listFiles()!!.single { it.name.endsWith("-pre-restore.json") }
        assertEquals(main.readText(), snap.readText())
        repeat(20) { i -> t = t.plusDays(1); s.save(data("a", "b", "r$i")) }
        assertTrue(backups.any { it.endsWith("-pre-restore.json") })
    }

    @Test fun aPreEditCopyIsKeptLikeAPreRestoreCopy() {
        val s = store()
        s.save(data("a", "b"))
        assertTrue(s.snapshot("edit"))
        repeat(20) { i -> t = t.plusDays(1); s.save(data("a", "b", "r$i")) }
        assertTrue(backups.any { it.endsWith("-pre-edit.json") })
    }

    @Test fun snapshotOfAnUnreadableFileIsNotTaken() {
        main.writeText("{broken")
        assertFalse(store().snapshot("restore"))
        assertEquals(emptyList(), backups)
    }

    @Test fun corruptFileFallsBackToNewestValidBackupAndIsMovedAside() {
        val s = store()
        s.save(data("a"))
        s.save(data("a", "b")) // backup of {a}
        t = t.plusDays(1)
        s.save(data("a", "b", "c")) // backup of {a,b}
        main.writeText("{\"records\": [{\"id\": \"x\", ") // truncated
        val loaded = store()
        val d = loaded.load()
        assertEquals(listOf("a", "b"), d.records.map { it.id })
        assertEquals(StoreNote.Kind.RESTORED_FROM_BACKUP, loaded.lastLoadNote?.kind)
        assertEquals("We restored your data from a safety copy.", loaded.lastLoadNote?.message?.trimEnd('.')?.plus("."))
        val aside = dir.listFiles()!!.single { it.name.startsWith("training-data.corrupt-") }
        assertTrue(aside.readText().startsWith("{\"records\""))
        // The main file is healthy again.
        assertEquals(listOf("a", "b"), store().load().records.map { it.id })
    }

    @Test fun restoreNoteSurvivesUntilDismissedEvenIfAnotherStoreLoadedFirst() {
        val s = store()
        s.save(data("a")); s.save(data("a", "b"))
        main.writeText("")
        store().load() // e.g. a background worker
        val ui = store()
        ui.load()
        assertNotNull(ui.lastLoadNote)
        ui.dismissNote()
        assertNull(ui.lastLoadNote)
        val again = store(); again.load()
        assertNull(again.lastLoadNote)
    }

    @Test fun skipsACorruptBackupAndUsesAnOlderGoodOne() {
        val s = store()
        s.save(data("a")); s.save(data("a", "b"))
        t = t.plusDays(1); s.save(data("a", "b", "c"))
        File(dir, "backups").listFiles()!!.maxByOrNull { it.name }!!.writeText("garbage")
        main.writeText("not json")
        assertEquals(listOf("a"), store().load().records.map { it.id })
    }

    @Test fun emptyFileWithBackupRestoresAndEmptyFileWithoutBackupDoesNotCrash() {
        val s = store()
        s.save(data("a")); s.save(data("a", "b"))
        main.writeText("")
        assertEquals(listOf("a"), store().load().records.map { it.id })

        val other = Files.createTempDirectory("store-test2").toFile()
        try {
            File(other, "training-data.json").writeText("")
            val st = Store(other, emptyList(), 1) { t }
            assertEquals(emptyList(), st.load().records)
            assertTrue(File(other, "training-data.json").length() == 0L || !File(other, "training-data.json").exists())
        } finally { other.deleteRecursively() }
    }

    @Test fun corruptWithNoBackupKeepsTheOriginalAsideAndSaysSo() {
        main.writeText("{broken")
        val s = store()
        assertEquals(emptyList(), s.load().records)
        assertEquals(StoreNote.Kind.COULD_NOT_READ, s.lastLoadNote?.kind)
        assertEquals("{broken", dir.listFiles()!!.single { it.name.startsWith("training-data.corrupt-") }.readText())
    }

    @Test fun corruptMainIsNeverCopiedIntoTheBackups() {
        val s = store()
        s.save(data("a"))
        main.writeText("{broken")
        val st = store(); st.load() // moves it aside, nothing to restore
        st.save(data("fresh"))
        assertEquals(emptyList(), backups) // main was missing when saving, nothing to back up
    }

    @Test fun newerVersionIsNotLoadedAndNeverOverwritten() {
        val original = """{"schemaVersion": 7, "records": [], "profile": {}, "future": true}"""
        main.writeText(original)
        val s = store()
        assertEquals(emptyList(), s.load().records)
        assertTrue(s.blocked)
        assertEquals(StoreNote.Kind.TOO_NEW, s.lastLoadNote?.kind)
        assertFalse(s.save(data("x")))
        assertEquals(original, main.readText())
        assertEquals(emptyList(), backups)
        assertEquals(1, dir.listFiles()!!.count { it.name.startsWith("training-data") })
    }

    // ---- the real 1 -> 2 migration (adds the trash) ----

    @Test fun realMigrationFromV1KeepsEveryRecordAddsAnEmptyTrashAndTakesACopyFirst() {
        store().save(data("a", "b")) // a file written by the previous app version (schema 1)
        val original = main.readText()
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        val d = s.load()
        assertEquals(4, Store.CURRENT_SCHEMA)
        assertEquals(data("a", "b").records, d.records)
        assertEquals(data("a", "b").profile, d.profile)
        assertEquals(emptyList(), d.trash)
        assertNull(s.lastLoadNote)
        val pre = File(dir, "backups").listFiles()!!.single { it.name.endsWith("-pre-v1.json") }
        assertEquals(original, pre.readText())
        assertTrue(main.readText().contains("\"schemaVersion\": 4"))
    }

    // ---- the real 2 -> 3 migration (adds the BIKE type, ride and ftpWatts) ----

    /** A schema-2 file exactly as the previous app wrote it: every old session type, a trash entry, no bike fields. */
    private val schema2File = """{
  "records": [
    {"id": "g1", "date": "2026-10-05", "type": "GYM", "minutesAvailable": 60, "minutesActual": 50, "feeling": "GOOD",
     "exercises": [{"exerciseId": "squat", "sets": [{"weightKg": 80.0, "reps": 5, "targetReps": 5, "rir": 2}]}]},
    {"id": "t1", "date": "2026-10-06", "type": "TREADMILL", "minutesAvailable": 30, "minutesActual": 30, "feeling": "OKAY",
     "treadmill": {"style": "STEADY", "plannedSec": 1800, "completedSec": 1800}},
    {"id": "c1", "date": "2026-10-07", "type": "CORE", "minutesAvailable": 15, "minutesActual": 15, "feeling": "GOOD", "note": "mat"},
    {"id": "h1", "date": "2026-10-08", "type": "HIKE", "minutesAvailable": 90, "minutesActual": 95, "feeling": "ROUGH", "kneePain": 3},
    {"id": "x1", "date": "2026-10-09", "type": "HYROX", "minutesAvailable": 60, "minutesActual": 55, "feeling": "GOOD",
     "stations": [{"stationId": "bike", "seconds": 600}]}
  ],
  "profile": {},
  "trash": [
    {"record": {"id": "d1", "date": "2026-10-01", "type": "HIKE", "minutesAvailable": 30, "minutesActual": 30, "feeling": "GOOD"},
     "deletedOn": "2026-10-02"}
  ],
  "schemaVersion": 2
}"""

    @Test fun aSchema2FileLoadsByteForByteMigratesToFourAndLosesNothing() {
        main.writeText(schema2File)
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        val d = s.load()
        assertEquals(4, Store.CURRENT_SCHEMA)
        assertEquals(4, d.schemaVersion)
        assertNull(s.lastLoadNote)
        assertFalse(s.blocked)
        assertEquals(listOf("g1", "t1", "c1", "h1", "x1"), d.records.map { it.id })
        assertEquals(
            listOf(SessionType.GYM, SessionType.TREADMILL, SessionType.CORE, SessionType.HIKE, SessionType.HYROX),
            d.records.map { it.type },
        )
        assertTrue(d.records.all { it.ride == null })
        assertEquals("bike", d.records.last().stations.single().stationId) // guided bike timer records stay as they were
        assertEquals(listOf("d1"), d.trash.map { it.record.id })
        assertNull(d.profile.settings.ftpWatts)
        // The untouched original is kept as the pre-migration copy, byte for byte.
        val pre = File(dir, "backups").listFiles()!!.single { it.name.endsWith("-pre-v2.json") }
        assertEquals(schema2File, pre.readText())
        // Saving writes version 4 and keeps every record.
        assertTrue(s.save(d))
        assertTrue(main.readText().contains("\"schemaVersion\": 4"))
        assertEquals(d.records, Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.load().records)
    }

    @Test fun aSchema3FileWithABikeRecordRoundTrips() {
        val ride = SessionRecord(
            "b1", LocalDate.of(2026, 11, 2), SessionType.BIKE, 60, 55, Feeling.GOOD,
            ride = RideLog(BikeCategory.SWEET_SPOT, 190, 205, 62, tssEstimated = true),
        )
        val d = AppData(listOf(rec("a"), ride), Profile(settings = UserSettings(ftpWatts = 250)))
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        assertTrue(s.save(d))
        assertTrue(main.readText().contains("\"schemaVersion\": 4"))
        val back = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.load()
        assertEquals(d.records, back.records)
        assertEquals(250, back.profile.settings.ftpWatts)
    }

    // ---- the real 3 -> 4 migration (adds Profile.checkIns and two PlanAdjustments lists) ----

    /** A schema-3 file exactly as the previous app wrote it: a ride, a plan adjustment, no check-in fields. */
    private val schema3File = """{
  "records": [
    {"id": "g1", "date": "2026-11-02", "type": "GYM", "minutesAvailable": 60, "minutesActual": 50, "feeling": "GOOD",
     "exercises": [{"exerciseId": "squat", "sets": [{"weightKg": 80.0, "reps": 5, "targetReps": 5, "rir": 2}]}]},
    {"id": "b1", "date": "2026-11-03", "type": "BIKE", "minutesAvailable": 60, "minutesActual": 55, "feeling": "OKAY", "kneePain": 2,
     "ride": {"category": "SWEET_SPOT", "avgWatts": 190, "normalizedWatts": 205, "tss": 62, "tssEstimated": true}}
  ],
  "profile": {
    "restWeekdays": ["MONDAY", "THURSDAY"],
    "settings": {"ftpWatts": 250, "racePlan": {"raceDate": "2027-02-27", "sessionsPerWeek": 4, "maxWeeklyMinutes": 240}},
    "planAdjustments": {"skips": [{"date": "2026-11-04", "kind": "EASY", "reason": "UNWELL", "recordedOn": "2026-11-04"}]}
  },
  "trash": [],
  "schemaVersion": 3
}"""

    @Test fun aSchema3FileLoadsByteForByteMigratesToFourAndLosesNothing() {
        main.writeText(schema3File)
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        val d = s.load()
        assertEquals(4, d.schemaVersion)
        assertNull(s.lastLoadNote)
        assertFalse(s.blocked)
        assertEquals(listOf("g1", "b1"), d.records.map { it.id })
        assertEquals(BikeCategory.SWEET_SPOT, d.records.last().ride?.category)
        assertEquals(setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.THURSDAY), d.profile.restWeekdays)
        assertEquals(4, d.profile.settings.racePlan.sessionsPerWeek)
        assertEquals(240, d.profile.settings.racePlan.maxWeeklyMinutes)
        assertEquals(1, d.profile.planAdjustments.skips.size)
        assertEquals(emptyList(), d.profile.checkIns)
        assertEquals(emptyList(), d.profile.planAdjustments.holdWeeks)
        assertEquals(emptyList(), d.profile.planAdjustments.easyWeeks)
        val pre = File(dir, "backups").listFiles()!!.single { it.name.endsWith("-pre-v3.json") }
        assertEquals(schema3File, pre.readText())
        assertTrue(s.save(d))
        assertTrue(main.readText().contains("\"schemaVersion\": 4"))
        val back = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.load()
        assertEquals(d.records, back.records)
        assertEquals(d.profile, back.profile)
    }

    @Test fun aSchema4FileWithCheckInsRoundTripsAndASchema3AppRefusesIt() {
        val ci = WeeklyCheckIn.Record(
            "c1", LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 7),
            WeeklyCheckIn.Answers(fatigue = 4, sleep = 2, note = "busy week"),
            listOf(WeeklyCheckIn.Change.repeatWeek(LocalDate.of(2026, 12, 7), listOf(Reason(EvidenceTag.DESIGN, "Quiet week.")))),
        )
        val d = AppData(listOf(rec("a")), Profile(checkIns = listOf(ci)))
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        assertTrue(s.save(d))
        assertEquals(listOf(ci), Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.load().profile.checkIns)
        val before = main.readText()
        val old = Store(dir, listOf(Migration(1) { it }, Migration(2) { it }), 3) { t } // what the previous release knows
        old.load()
        assertTrue(old.blocked)
        assertFalse(old.save(data("x")))
        assertEquals(before, main.readText())
    }

    @Test fun aSchema2AppRefusesAFileWithABikeRecordInsteadOfDroppingIt() {
        val ride = SessionRecord("b1", LocalDate.of(2026, 11, 2), SessionType.BIKE, 60, 55, Feeling.GOOD)
        Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.save(AppData(listOf(ride), Profile()))
        val before = main.readText()
        val old = Store(dir, listOf(Migration(1) { it }), 2) { t } // what the previous release knows
        old.load()
        assertTrue(old.blocked)
        assertFalse(old.save(data("x")))
        assertEquals(before, main.readText())
    }

    @Test fun anOlderAppRefusesAFileThatHasATrashInsteadOfDroppingIt() {
        val trashed = TrashedRecord(rec("t"), LocalDate.of(2026, 3, 1))
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        s.save(AppData(listOf(rec("a")), Profile(), listOf(trashed)))
        val before = main.readText()
        val old = store() // schema 1
        old.load()
        assertTrue(old.blocked)
        assertFalse(old.save(data("x")))
        assertEquals(before, main.readText())
    }

    @Test fun trashRoundTripsAndMovingASessionIntoItIsNotAShrink() {
        val s = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }
        s.save(AppData(listOf(rec("a"), rec("b")), Profile()))
        val trashed = TrashedRecord(rec("b"), LocalDate.of(2026, 3, 1))
        assertTrue(s.save(AppData(listOf(rec("a")), Profile(), listOf(trashed)))) // deleting b: total unchanged
        val loaded = Store(dir, Store.MIGRATIONS, Store.CURRENT_SCHEMA) { t }.load()
        assertEquals(listOf("a"), loaded.records.map { it.id })
        assertEquals(listOf(trashed), loaded.trash)
        // Dropping the trash entry itself is a real shrink and needs to be deliberate.
        assertFalse(s.save(AppData(listOf(rec("a")), Profile())))
        assertTrue(s.save(AppData(listOf(rec("a")), Profile()), allowShrink = true))
    }

    // ---- migrations (fake list) ----

    private val addNote = Migration(1) { o ->
        // v1 -> v2: tag every record's note
        val recs = (o["records"] as JsonArray).map { r ->
            val ro = r as JsonObject
            JsonObject(ro + ("note" to JsonPrimitive((ro["note"] as? JsonPrimitive)?.content.orEmpty() + "+m1")))
        }
        JsonObject(o + ("records" to JsonArray(recs)))
    }
    private val addMore = Migration(2) { o ->
        val recs = (o["records"] as JsonArray).map { r ->
            val ro = r as JsonObject
            JsonObject(ro + ("note" to JsonPrimitive((ro["note"] as JsonPrimitive).content + "+m2")))
        }
        JsonObject(o + ("records" to JsonArray(recs)))
    }

    @Test fun migrationChainRunsInOrderTakesACopyFirstAndPersists() {
        store().save(data("a"))
        val original = main.readText()
        val s = store(listOf(addMore, addNote), version = 3) // deliberately unsorted
        val d = s.load()
        assertEquals("na+m1+m2", d.records.single().note)
        assertEquals(3, d.schemaVersion)
        assertTrue(main.readText().contains("\"schemaVersion\": 3"))
        val pre = File(dir, "backups").listFiles()!!.single()
        assertTrue(pre.name.endsWith("-pre-v1.json"))
        assertEquals(original, pre.readText())
        // Loading again does not migrate again.
        assertEquals("na+m1+m2", store(listOf(addMore, addNote), 3).load().records.single().note)
    }

    @Test fun partialChainStartsFromTheFileVersion() {
        store(listOf(addNote), 2).save(data("a")) // written at v2
        val d = store(listOf(addNote, addMore), 3).load()
        assertEquals("na+m2", d.records.single().note)
    }

    @Test fun failingMigrationKeepsDataSafe() {
        store().save(data("a"))
        val original = main.readText()
        val boom = Migration(1) { error("bug in migration") }
        val s = store(listOf(boom), 2)
        val d = s.load()
        // Fell back to a safe state, but the original is still on disk somewhere, never lost.
        val all = dir.walkTopDown().filter { it.isFile }.map { it.readText() }.toList()
        assertTrue(all.any { it == original }, "original must survive a failed migration")
        assertNotNull(d)
    }

    @Test fun backupsFromOlderVersionsAreMigratedWhenRestored() {
        store().save(data("a")); store().save(data("a", "b"))
        main.writeText("{broken")
        val d = store(listOf(addNote), 2).let { it.load() }
        assertEquals(listOf("a"), d.records.map { it.id })
        assertEquals("na+m1", d.records.single().note)
    }
}
