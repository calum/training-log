package com.calum.traininglog.core

import java.time.LocalDate

/**
 * Inverse of [PublicExport]: rebuilds [SessionRecord]s from the public CSV files (paths like `data/gym/2026-10.csv`).
 * Only the public columns exist there, so private fields get neutral defaults: feeling GOOD, no knee score, no notes.
 * Ids are deterministic (`gh-<date>-<type>-<n>`), so importing the same files twice gives the same records.
 * Pure and forgiving: malformed lines are skipped rather than failing the whole import.
 */
object PublicImport {
    /** Minutes assumed per gym set; the export doesn't carry session length. */
    private const val GYM_MIN_PER_SET = 3

    /** Minutes assumed per Hyrox station; the export doesn't carry session length. */
    private const val HYROX_MIN_PER_STATION = 8

    fun records(files: Map<String, String>): List<SessionRecord> {
        val paths = files.keys.sorted()
        fun under(dir: String) = paths.filter { it.startsWith("data/$dir/") && it.endsWith(".csv") }.map { files.getValue(it) }
        val out = mutableListOf<SessionRecord>()
        out += gym(under("gym"))
        out += treadmill(under("treadmill"))
        out += other(under("other"))
        out += hyrox(under("hyrox"))
        out += sims(under("hyrox-sim"))
        return out.sortedWith(compareBy({ it.date }, { it.type }, { it.id }))
    }

    /** The imported records whose (date, type) is not already in [local]. Never replaces anything. */
    fun newOnly(local: List<SessionRecord>, imported: List<SessionRecord>): List<SessionRecord> {
        val have = local.map { it.date to it.type }.toSet()
        return imported.filter { (it.date to it.type) !in have }
    }

    private fun gym(contents: List<String>): List<SessionRecord> {
        // date -> exercise id (in order of appearance) -> (set number, set)
        val byDate = sortedMapOf<LocalDate, LinkedHashMap<String, MutableList<Pair<Int, LoggedSet>>>>()
        for (c in contents) for (cells in rows(c)) {
            if (cells.size < 5) continue
            val date = date(cells[0]) ?: continue
            val ex = cells[1].trim()
            if (ex.isEmpty()) continue
            val n = cells[2].trim().toIntOrNull() ?: continue
            val kg = cells[3].trim().toDoubleOrNull() ?: continue
            val reps = cells[4].trim().toIntOrNull() ?: continue
            val target = cells.getOrNull(5)?.trim()?.toIntOrNull() ?: reps
            val rir = cells.getOrNull(6)?.trim()?.toIntOrNull()
            byDate.getOrPut(date) { LinkedHashMap() }.getOrPut(ex) { mutableListOf() }.add(n to LoggedSet(kg, reps, target, rir))
        }
        return byDate.map { (date, exs) ->
            val logs = exs.map { (id, sets) -> ExerciseLog(id, sets.sortedBy { it.first }.map { it.second }) }
            val mins = logs.sumOf { it.sets.size } * GYM_MIN_PER_SET
            SessionRecord(
                id = "gh-$date-gym-1", date = date, type = SessionType.GYM,
                minutesAvailable = mins, minutesActual = mins, feeling = Feeling.GOOD, exercises = logs,
            )
        }
    }

    private fun treadmill(contents: List<String>): List<SessionRecord> {
        val out = mutableListOf<SessionRecord>()
        val perDate = mutableMapOf<LocalDate, Int>()
        for (c in contents) for (cells in rows(c)) {
            if (cells.size < 4) continue
            val date = date(cells[0]) ?: continue
            val style = TreadmillStyle.entries.firstOrNull { it.name.equals(cells[1].trim(), ignoreCase = true) } ?: continue
            val planned = secs(cells[2]) ?: continue
            val done = secs(cells[3]) ?: continue
            val n = (perDate[date] ?: 0) + 1
            perDate[date] = n
            out += SessionRecord(
                id = "gh-$date-treadmill-$n", date = date, type = SessionType.TREADMILL,
                minutesAvailable = Math.round(planned / 60.0).toInt(), minutesActual = Math.round(done / 60.0).toInt(),
                feeling = Feeling.GOOD, treadmill = TreadmillLog(style, planned, done),
            )
        }
        return out
    }

    private fun hyrox(contents: List<String>): List<SessionRecord> {
        val byDate = sortedMapOf<LocalDate, MutableList<StationLog>>()
        for (c in contents) for (cells in rows(c)) {
            if (cells.size < 2) continue
            val date = date(cells[0]) ?: continue
            val stationId = cells[1].trim().takeIf { it == HyroxRuns.ID } ?: HyroxStation.byId(cells[1].trim())?.id ?: continue
            fun cell(i: Int) = cells.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }
            byDate.getOrPut(date) { mutableListOf() }.add(
                StationLog(
                    stationId = stationId,
                    weightKg = cell(2)?.toDoubleOrNull(),
                    distanceM = cell(3)?.toIntOrNull(),
                    reps = cell(4)?.toIntOrNull(),
                    seconds = cell(5)?.toIntOrNull(),
                    rpe = cell(6)?.toIntOrNull(),
                )
            )
        }
        return byDate.map { (date, logs) ->
            val mins = maxOf(10, logs.size * HYROX_MIN_PER_STATION)
            SessionRecord(
                id = "gh-$date-hyrox-1", date = date, type = SessionType.HYROX,
                minutesAvailable = mins, minutesActual = mins, feeling = Feeling.GOOD, stations = logs,
            )
        }
    }

    /** Simulations: rows grouped by (date, sim_no), legs placed by their 1-based `leg`; gaps become skipped legs. */
    private fun sims(contents: List<String>): List<SessionRecord> {
        class Row(val leg: Int, val log: StationLog, val transition: Int?)
        class Group(val format: SimFormat, val load: Double, val mode: RunMode, val rows: MutableList<Row> = mutableListOf())
        val groups = sortedMapOf<Pair<LocalDate, Int>, Group>(compareBy({ it.first }, { it.second }))
        for (c in contents) for (cells in rows(c)) {
            if (cells.size < 7) continue
            val date = date(cells[0]) ?: continue
            val no = cells[1].trim().toIntOrNull() ?: continue
            val format = SimFormat.byId(cells[2].trim()) ?: continue
            val load = (cells[3].trim().toIntOrNull() ?: 100).coerceIn(10, 100) / 100.0
            val mode = RunMode.byId(cells[4].trim()) ?: continue
            val leg = cells[5].trim().toIntOrNull()?.takeIf { it in 1..format.legCount } ?: continue
            val stationId = cells[6].trim().takeIf { it == HyroxRuns.ID } ?: HyroxStation.byId(cells[6].trim())?.id ?: continue
            fun cell(i: Int) = cells.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() }
            val g = groups.getOrPut(date to no) { Group(format, load, mode) }
            g.rows += Row(
                leg,
                StationLog(
                    stationId, weightKg = cell(7)?.toDoubleOrNull(), distanceM = cell(8)?.toIntOrNull(), reps = cell(9)?.toIntOrNull(),
                    seconds = cell(10)?.toIntOrNull(), rpe = cell(11)?.toIntOrNull(),
                ),
                cell(12)?.toIntOrNull()?.takeIf { it > 0 },
            )
        }
        return groups.map { (key, g) ->
            val rows = g.rows.sortedBy { it.leg }.distinctBy { it.leg }
            val last = rows.maxOf { it.leg }
            val have = rows.map { it.leg - 1 }.toSet()
            val skipped = (0 until last).filter { it !in have }
            val trans = (0 until g.format.legCount - 1).map { k -> rows.firstOrNull { it.leg == k + 2 }?.transition ?: 0 }
            val total = rows.sumOf { it.log.seconds ?: 0 } + trans.sum()
            val mins = maxOf(10, (total + 59) / 60)
            SessionRecord(
                id = "gh-${key.first}-hyrox-sim-${key.second}", date = key.first, type = SessionType.HYROX,
                minutesAvailable = mins, minutesActual = mins, feeling = Feeling.GOOD, dayLabel = g.format.dayLabel,
                stations = rows.map { it.log },
                sim = SimMeta(g.format, g.load, g.mode, total, null, skipped, endedEarly = last < g.format.legCount, transitionSec = trans),
            )
        }
    }

    private fun other(contents: List<String>): List<SessionRecord> {
        val out = mutableListOf<SessionRecord>()
        val perKey = mutableMapOf<Pair<LocalDate, SessionType>, Int>()
        for (c in contents) for (cells in rows(c)) {
            if (cells.size < 3) continue
            val date = date(cells[0]) ?: continue
            val type = listOf(SessionType.CORE, SessionType.HIKE, SessionType.BIKE).firstOrNull { it.name.equals(cells[1].trim(), ignoreCase = true) } ?: continue
            val minutes = cells[2].trim().toDoubleOrNull()?.let { Math.round(it).toInt() } ?: continue
            val n = (perKey[date to type] ?: 0) + 1
            perKey[date to type] = n
            out += SessionRecord(
                id = "gh-$date-${type.name.lowercase()}-$n", date = date, type = type,
                minutesAvailable = minutes, minutesActual = minutes, feeling = Feeling.GOOD,
            )
        }
        return out
    }

    private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim()) }.getOrNull()

    private fun secs(minutes: String): Int? = minutes.trim().toDoubleOrNull()?.let { Math.round(it * 60).toInt() }

    /** Data rows of a CSV (header skipped), honouring quotes as written by [PublicExport.csv]. */
    internal fun rows(csv: String): List<List<String>> =
        csv.lines().filter { it.isNotBlank() }.drop(1).map(::splitLine)

    private fun splitLine(line: String): List<String> {
        val cells = mutableListOf<String>()
        val sb = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                quoted && ch == '"' && line.getOrNull(i + 1) == '"' -> { sb.append('"'); i++ }
                ch == '"' -> quoted = !quoted
                ch == ',' && !quoted -> { cells += sb.toString(); sb.clear() }
                ch != '\r' -> sb.append(ch)
            }
            i++
        }
        cells += sb.toString()
        return cells
    }
}
