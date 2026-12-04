package com.calum.traininglog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.calum.traininglog.core.Coach
import com.calum.traininglog.core.EvidenceTag
import com.calum.traininglog.core.RacePlanSettings
import com.calum.traininglog.core.WeeklyCheckIn
import com.calum.traininglog.core.WeeklyCheckIn.ChangeKind
import com.calum.traininglog.ui.AppColors
import com.calum.traininglog.ui.BigActionButton
import com.calum.traininglog.ui.Pill
import com.calum.traininglog.ui.SecondaryButton
import com.calum.traininglog.ui.SectionCard
import com.calum.traininglog.ui.SelectChip
import com.calum.traininglog.ui.Spacing
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/*
 * The weekly check-in screen (docs/bike-coach-spec.md D10, D11, T8). Everything it asks and proposes comes from
 * Coach / WeeklyCheckIn; nothing here decides what to train. Every question can be skipped. The wording is kind: a quiet
 * week is never a failure and there is no streak language.
 *
 * Test tags: `checkin-screen`, `checkin-summary`, `checkin-summary-minutes`, questions `checkin-fatigue-N`, `checkin-sleep-N`, `checkin-soreness-N`,
 * `checkin-stress-N` (1..5), `checkin-knee-N` (0..10), `checkin-day-MON..SUN`, `checkin-minutes-N`, `checkin-place-GYM|HOME|EITHER`,
 * `checkin-note`; `checkin-see-proposal`, `checkin-edit-answers`; per change i (0-based): `checkin-change-i`, `checkin-accept-i`,
 * `checkin-edit-i`, `checkin-keep-i`, `checkin-reason-i`, `checkin-tag-i`, editors `checkin-edit-minus-i`, `checkin-edit-plus-i`,
 * `checkin-edit-day-i-MON..SUN`, `checkin-edit-norun-i`; `checkin-save`, `checkin-saved`, `checkin-undo`, `checkin-undone`;
 * `checkin-copy`, `checkin-back`.
 */

private enum class Decision { NONE, ACCEPT, KEEP }

private fun tagText(t: EvidenceTag) = when (t) { EvidenceTag.EVIDENCE -> "EVIDENCE"; EvidenceTag.PARTLY -> "PARTLY"; EvidenceTag.DESIGN -> "DESIGN" }

@Composable
fun CheckInScreen(vm: AppViewModel) {
    val data by vm.data.collectAsState()
    val ctx = LocalContext.current
    val today = LocalToday.current ?: LocalDate.now()
    val profile = data.profile
    val records = data.records
    var answers by remember { mutableStateOf(WeeklyCheckIn.Answers()) }
    var showProposal by remember { mutableStateOf(false) }
    var savedId by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    val decisions = remember { mutableStateOf(mapOf<Int, Decision>()) }
    val edits = remember { mutableStateOf(mapOf<Int, WeeklyCheckIn.Change>()) }
    var editing by remember { mutableStateOf<Int?>(null) }

    val plan = remember(profile, records, today) { Coach.racePlan(profile, records, today) }
    val summary = remember(plan, records, profile, today) { Coach.checkInSummary(plan, records, profile, today) }
    val proposed = remember(plan, records, answers, profile, today) { Coach.checkInProposal(plan, records, answers, profile, today) }
    val shown = proposed.mapIndexed { i, c -> edits.value[i] ?: c }
    val saved = savedId?.let { id -> profile.checkIns.firstOrNull { it.id == id } }

    Page {
        Column(Modifier.testTag("checkin-screen"), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Title("Weekly check-in")
            Muted("A look back at this week and a few taps about next week. Every question is optional, and nothing changes until you save.")

            SummaryCard(summary)

            if (saved != null) {
                SavedCard(saved, onUndo = { vm.undoCheckIn(saved.id) })
            } else if (!showProposal) {
                Questions(answers, { answers = it })
                if (!summary.planActive) Muted("The race plan is switched off, so there is nothing to change. You can still copy the summary.")
                BigActionButton(
                    "See what I would change",
                    onClick = { decisions.value = emptyMap(); edits.value = emptyMap(); editing = null; showProposal = true },
                    modifier = Modifier.fillMaxWidth().testTag("checkin-see-proposal"),
                )
            } else {
                SectionCard(title = "Proposed changes") {
                    if (shown.isEmpty()) Text(
                        "Nothing to change. The plan stays as it is.",
                        Modifier.testTag("checkin-nochange"), style = MaterialTheme.typography.bodyLarge, color = AppColors.textPrimary,
                    )
                    Muted("These are suggestions. Accept the ones you want, edit them, or keep the plan as it is.")
                }
                shown.forEachIndexed { i, c ->
                    val d = decisions.value[i] ?: Decision.NONE
                    SectionCard(Modifier.testTag("checkin-change-$i")) {
                        Text(c.title, style = MaterialTheme.typography.titleMedium, color = AppColors.textPrimary)
                        c.reasons.forEachIndexed { r, reason ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                Pill(tagText(reason.tag), Modifier.testTag(if (r == 0) "checkin-tag-$i" else "checkin-tag-$i-$r"), color = AppColors.info)
                                Text(reason.text, Modifier.weight(1f).testTag("checkin-reason-$i"), style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            SelectChip(
                                "Accept", d == Decision.ACCEPT, { decisions.value = decisions.value + (i to Decision.ACCEPT) },
                                Modifier.testTag("checkin-accept-$i"),
                            )
                            if (c.type != ChangeKind.REPEAT_WEEK) SelectChip(
                                "Edit", editing == i, {
                                    editing = if (editing == i) null else i
                                    if (editing == i) decisions.value = decisions.value + (i to Decision.ACCEPT)
                                },
                                Modifier.testTag("checkin-edit-$i"),
                            )
                            SelectChip(
                                "Keep as planned", d == Decision.KEEP, {
                                    decisions.value = decisions.value + (i to Decision.KEEP)
                                    if (editing == i) editing = null
                                },
                                Modifier.testTag("checkin-keep-$i"),
                            )
                        }
                        if (editing == i) ChangeEditor(i, c) { edits.value = edits.value + (i to it) }
                    }
                }
                val accepted = shown.filterIndexed { i, _ -> decisions.value[i] == Decision.ACCEPT }
                BigActionButton(
                    "Save check-in",
                    onClick = {
                        vm.saveCheckIn(answers, accepted, today)
                        // The saved record's id is derived from the profile it was saved into.
                        savedId = vm.data.value.profile.checkIns.lastOrNull()?.id
                    },
                    modifier = Modifier.fillMaxWidth().testTag("checkin-save"),
                )
                Muted(if (accepted.isEmpty()) "Nothing accepted: saving keeps the plan exactly as it is and stores your answers on this phone." else "Saving applies the ${accepted.size} you accepted. You can undo it afterwards.")
                SecondaryButton("Change my answers", { showProposal = false; editing = null }, Modifier.fillMaxWidth().testTag("checkin-edit-answers"))
            }

            val copyChanges = saved?.changes ?: if (showProposal) shown else emptyList()
            val copyAnswers = saved?.answers ?: answers
            SecondaryButton(
                if (copied) "Copied, now paste it to Claude" else "Copy summary for Claude",
                onClick = { copyToClipboard(ctx, "Weekly check-in", WeeklyCheckIn.summaryText(summary, copyAnswers, copyChanges, profile, today)); copied = true },
                modifier = Modifier.fillMaxWidth().testTag("checkin-copy"),
            )
            Muted("The summary includes your answers and note. It stays on this phone unless you paste it somewhere.")
            SecondaryButton("Back", { vm.back() }, Modifier.fillMaxWidth().testTag("checkin-back"))
        }
    }
}

@Composable
private fun SummaryCard(s: WeeklyCheckIn.Summary) {
    SectionCard(Modifier.testTag("checkin-summary"), title = "This week") {
        if (!s.planActive) {
            Text("${s.doneMinutes} minutes logged so far this week.", style = MaterialTheme.typography.bodyLarge, color = AppColors.textPrimary)
        } else {
            Text(
                "${s.doneMinutes} of ${s.plannedMinutes} planned minutes so far" + if (s.plannedWeekMinutes > s.plannedMinutes) " (${s.plannedWeekMinutes} for the whole week)" else "",
                Modifier.testTag("checkin-summary-minutes"), style = MaterialTheme.typography.bodyLarge, color = AppColors.textPrimary,
            )
            Text("${s.doneSessions} of ${s.plannedSessions} sessions done" + if (s.skippedSessions > 0) ", ${s.skippedSessions} skipped" else "", style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted)
        }
        Text(
            "Easy ${s.easyMinutes} min, hard ${s.hardMinutes} min, strength ${s.strengthMinutes} min" + (s.balanceLabel?.let { " ($it)" } ?: ""),
            style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted,
        )
        if (s.rides.isNotEmpty()) Text("Rides: ${s.rides.size}", style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted)
        if (s.kneeScores.isNotEmpty()) Text("Knee scores: ${s.kneeScores.joinToString(", ") { "$it/10" }}", style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted)
    }
}

@Composable
private fun Scale(title: String, low: String, high: String, tag: String, range: IntRange, value: Int?, onPick: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            range.forEach { n -> SelectChip("$n", value == n, { onPick(if (value == n) null else n) }, Modifier.testTag("checkin-$tag-$n")) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(low, style = MaterialTheme.typography.labelSmall, color = AppColors.textMuted)
            Text(high, style = MaterialTheme.typography.labelSmall, color = AppColors.textMuted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KneeChips(value: Int?, onPick: (Int?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        (0..10).forEach { n -> SelectChip("$n", value == n, { onPick(if (value == n) null else n) }, Modifier.testTag("checkin-knee-$n")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Questions(a: WeeklyCheckIn.Answers, set: (WeeklyCheckIn.Answers) -> Unit) {
    SectionCard(title = "How are you?") {
        Scale("Fatigue", "1 fresh", "5 exhausted", "fatigue", 1..5, a.fatigue) { set(a.copy(fatigue = it)) }
        Scale("Sleep", "1 poor", "5 great", "sleep", 1..5, a.sleep) { set(a.copy(sleep = it)) }
        Scale("Soreness", "1 none", "5 very sore", "soreness", 1..5, a.soreness) { set(a.copy(soreness = it)) }
        Scale("Mood and stress", "1 calm", "5 very stressed", "stress", 1..5, a.stress) { set(a.copy(stress = it)) }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("Knee", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
            KneeChips(a.knee) { set(a.copy(knee = it)) }
            Text("0 no pain, 10 the worst", style = MaterialTheme.typography.labelSmall, color = AppColors.textMuted)
        }
    }
    SectionCard(title = "Next week") {
        Text("Days I can train", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach { d ->
                val on = a.availableDays?.contains(d) == true
                DayPickChip(
                    d.getDisplayName(TextStyle.SHORT, Locale.UK), null, on, true,
                    {
                        val cur = a.availableDays.orEmpty()
                        val next = if (on) cur - d else cur + d
                        set(a.copy(availableDays = next.ifEmpty { null }))
                    },
                    Modifier.weight(1f).testTag("checkin-day-${d.name.take(3)}"),
                )
            }
        }
        Text("Leave empty to keep the days as they are.", style = MaterialTheme.typography.labelSmall, color = AppColors.textMuted)
        Text("Minutes I can train in all", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            listOf(60, 90, 120, 150, 180, 240, 300, 360).forEach { m ->
                SelectChip("$m", a.weeklyMinutes == m, { set(a.copy(weeklyMinutes = if (a.weeklyMinutes == m) null else m)) }, Modifier.testTag("checkin-minutes-$m"))
            }
        }
        Text("Strength: gym or home", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            WeeklyCheckIn.Place.entries.forEach { p ->
                SelectChip(p.label, a.place == p, { set(a.copy(place = p)) }, Modifier.testTag("checkin-place-${p.name}"))
            }
        }
    }
    SectionCard(title = "Anything else?") {
        OutlinedTextField(
            value = a.note, onValueChange = { set(a.copy(note = it)) }, label = { Text("Note (optional)") },
            modifier = Modifier.fillMaxWidth().testTag("checkin-note"),
        )
    }
}

/** The "Edit" controls for one change; they rebuild it through the same constructors Coach's proposal used. */
@Composable
private fun ChangeEditor(i: Int, c: WeeklyCheckIn.Change, onChange: (WeeklyCheckIn.Change) -> Unit) {
    when (c.type) {
        ChangeKind.SESSIONS_PER_WEEK -> {
            val to = c.toInt ?: return
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("-", { onChange(WeeklyCheckIn.Change.sessionsPerWeek(c.fromInt ?: to, (to - 1).coerceIn(RacePlanSettings.SESSIONS_RANGE), c.reasons)) }, Modifier.testTag("checkin-edit-minus-$i"))
                Text("$to sessions a week", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
                SecondaryButton("+", { onChange(WeeklyCheckIn.Change.sessionsPerWeek(c.fromInt ?: to, (to + 1).coerceIn(RacePlanSettings.SESSIONS_RANGE), c.reasons)) }, Modifier.testTag("checkin-edit-plus-$i"))
            }
        }
        ChangeKind.WEEKLY_CAP -> {
            val to = c.toInt ?: return
            fun step(by: Int) = onChange(WeeklyCheckIn.Change.weeklyCap(c.fromInt, RacePlanSettings.snapCap(to + by), c.reasons))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("-", { step(-RacePlanSettings.CAP_STEP) }, Modifier.testTag("checkin-edit-minus-$i"))
                Text("$to minutes", style = MaterialTheme.typography.titleSmall, color = AppColors.textPrimary)
                SecondaryButton("+", { step(RacePlanSettings.CAP_STEP) }, Modifier.testTag("checkin-edit-plus-$i"))
            }
        }
        ChangeKind.REST_DAYS -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach { d ->
                val rest = d in c.toDays
                DayPickChip(
                    d.getDisplayName(TextStyle.SHORT, Locale.UK), if (rest) "rest" else null, rest, true,
                    { onChange(WeeklyCheckIn.Change.restDays(c.fromDays, if (rest) c.toDays - d else c.toDays + d, c.reasons)) },
                    Modifier.weight(1f).testTag("checkin-edit-day-$i-${d.name.take(3)}"),
                )
            }
        }
        ChangeKind.EASY_WEEK -> {
            val week = c.week ?: return
            SelectChip(
                "No running next week", c.noRun, { onChange(WeeklyCheckIn.Change.easyWeek(week, !c.noRun, c.reasons)) },
                Modifier.testTag("checkin-edit-norun-$i"),
            )
        }
        else -> Unit
    }
}

@Composable
private fun SavedCard(rec: WeeklyCheckIn.Record, onUndo: () -> Unit) {
    SectionCard(Modifier.testTag("checkin-saved-card"), title = if (rec.undone) "Check-in undone" else "Check-in saved") {
        if (rec.undone) {
            Text("Those changes are taken back. Your answers stay on this phone.", Modifier.testTag("checkin-undone"), style = MaterialTheme.typography.bodyLarge, color = AppColors.textPrimary)
        } else {
            Text(
                if (rec.changes.isEmpty()) "Saved. The plan stays as it is." else "Saved. Applied:",
                Modifier.testTag("checkin-saved"), style = MaterialTheme.typography.bodyLarge, color = AppColors.textPrimary,
            )
            rec.changes.forEach { Text("· ${it.title}", style = MaterialTheme.typography.bodyMedium, color = AppColors.textMuted) }
            SecondaryButton("Undo", onUndo, Modifier.fillMaxWidth().testTag("checkin-undo"))
        }
    }
}
