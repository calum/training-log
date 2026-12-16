package com.calum.traininglog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.calum.traininglog.core.Activity
import com.calum.traininglog.core.CheckStatus
import com.calum.traininglog.core.Coach
import com.calum.traininglog.core.Feeling
import com.calum.traininglog.core.HOME_STRENGTH_LABEL
import com.calum.traininglog.core.Profile
import com.calum.traininglog.core.SessionRecord
import com.calum.traininglog.core.SessionType
import com.calum.traininglog.core.Verdict
import com.calum.traininglog.ui.AppColors
import com.calum.traininglog.ui.AppShapes
import com.calum.traininglog.ui.AppType
import com.calum.traininglog.ui.BigActionButton
import com.calum.traininglog.ui.Pill
import com.calum.traininglog.ui.SecondaryButton
import com.calum.traininglog.ui.SectionCard
import com.calum.traininglog.ui.Spacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Free choice (race plan off): pick what you want to do and for how long, say how you feel and how the knee is, and
 * Coach.check answers go, shorter, or something else. Nothing is scheduled. Test tags: free-choice,
 * free-minutes-<n>, free-minutes-custom, free-feeling-<name>, free-knee-<n>, free-knee-last, free-more, verdict,
 * verdict-headline, verdict-steps-toggle, verdict-step-N, verdict-why, verdict-reason-N, verdict-alt-N, verdict-hip,
 * verdict-what, verdict-log, verdict-hard, verdict-log-hard.
 */

@Composable
internal fun FreeChoiceCard(
    records: List<SessionRecord>, profile: Profile, today: LocalDate, restToday: Boolean,
    onLog: (ManualPrefill) -> Unit, onHipRoutine: (knee: Int?) -> Unit, onMore: () -> Unit = {},
) {
    var activity by remember { mutableStateOf<Activity?>(null) }
    var minutes by remember { mutableStateOf<Int?>(null) }
    var typed by remember { mutableStateOf("") }
    var feeling by remember { mutableStateOf(Feeling.GOOD) }
    var knee by remember { mutableStateOf<Int?>(null) }
    SectionCard(Modifier.testTag("free-choice")) {
        Text(if (restToday) "REST DAY, BUT IT'S YOUR CALL" else "TODAY", style = AppType.eyebrow, color = if (restToday) AppColors.info else AppColors.primary)
        Text("What do you want to do?", style = MaterialTheme.typography.titleLarge, color = AppColors.textPrimary)
        ChipFlow<Activity?>(Activity.entries, activity, { it?.label ?: "" }) { activity = it }
        Text("HOW LONG?", style = AppType.eyebrow, color = AppColors.textMuted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TIME_CHIPS.forEach { m ->
                DayPickChip("$m", "min", minutes == m && typed.isEmpty(), true, { minutes = m; typed = "" }, Modifier.weight(1f).testTag("free-minutes-$m"))
            }
        }
        OutlinedTextField(
            typed,
            { v -> typed = v.filter(Char::isDigit).take(3); minutes = typed.toIntOrNull()?.takeIf { it >= 5 }?.coerceAtMost(MAX_TYPED_MINUTES) },
            label = { Text("Or type minutes (for example 150)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("free-minutes-custom"),
        )
        Text("HOW DO YOU FEEL?", style = AppType.eyebrow, color = AppColors.textMuted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FEELINGS.forEach { (f, label) ->
                DayPickChip(label, null, feeling == f, true, { feeling = f }, Modifier.weight(1f).testTag("free-feeling-${f.name.lowercase()}"))
            }
        }
        Text("KNEE RIGHT NOW (0 = NO PAIN)", style = AppType.eyebrow, color = AppColors.textMuted)
        listOf(0..5, 6..10).forEach { range ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                range.forEach { k ->
                    DayPickChip("$k", null, knee == k, true, { knee = k }, Modifier.weight(1f).testTag("free-knee-$k"))
                }
                if (range.count() < 6) Spacer(Modifier.weight(1f))
            }
        }
        val lastKnee = remember(records) { records.filter { it.kneePain != null }.maxWithOrNull(compareBy({ it.date }, { it.id }))?.let { it.kneePain to it.date } }
        if (knee == null && lastKnee != null) {
            Muted("Last logged: ${lastKnee.first}/10 on ${lastKnee.second.format(DAY)}.", Modifier.testTag("free-knee-last"))
        }
        val a = activity
        val m = minutes
        val k = knee
        when {
            a == null -> Muted("Pick an activity, a time and your knee score, and the app checks it is safe today.")
            m == null && a != Activity.HIP -> Muted("How long have you got?")
            k == null -> Muted("How is the knee right now? It decides what is safe today.")
            else -> {
                val v = remember(a, m, feeling, k, records, profile, today) { Coach.check(a, m ?: 10, feeling, k, records, profile, today) }
                VerdictCard(v, onPick = { opt -> activity = opt.activity; minutes = opt.minutes; typed = "" }, onLog = onLog, onHipRoutine = { onHipRoutine(k) }, feeling = feeling, knee = k)
            }
        }
        SecondaryButton("Guided sessions and more", onClick = onMore, modifier = Modifier.fillMaxWidth().testTag("free-more"))
    }
}

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** What "Log it when done" pre-fills for a verdict; null when there is nothing to log (instead / rest, the hip routine). */
internal fun verdictPrefill(v: Verdict, feeling: Feeling, knee: Int, hard: Boolean = false): ManualPrefill? {
    if (v.status == CheckStatus.INSTEAD || v.status == CheckStatus.REST) return null
    return when (v.activity) {
        Activity.BIKE -> ManualPrefill(SessionType.BIKE, v.minutes, if (hard) v.hardCategory ?: v.category else v.category)
        Activity.STRENGTH -> ManualPrefill(SessionType.GYM, v.minutes, feeling = feeling, kneePain = knee, dayLabel = HOME_STRENGTH_LABEL, routine = v.routine?.letter)
        Activity.RUN -> ManualPrefill(SessionType.TREADMILL, v.minutes, runLabel = v.runLabel, runMinutes = v.runMinutes)
        Activity.WALK -> ManualPrefill(SessionType.HIKE, v.minutes)
        Activity.HIP -> null
    }
}

@Composable
private fun VerdictCard(
    v: Verdict, onPick: (com.calum.traininglog.core.CheckOption) -> Unit, onLog: (ManualPrefill) -> Unit, onHipRoutine: () -> Unit,
    feeling: Feeling, knee: Int,
) {
    val go = v.status == CheckStatus.GO
    val accent = when (v.status) {
        CheckStatus.GO -> AppColors.primary
        CheckStatus.SHORTER -> AppColors.info
        CheckStatus.INSTEAD, CheckStatus.REST -> AppColors.textMuted
    }
    Column(
        Modifier.fillMaxWidth().testTag("verdict").clip(AppShapes.medium).background(AppColors.surfaceRaised).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Pill(when (v.status) { CheckStatus.GO -> "GO"; CheckStatus.SHORTER -> "SHORTER"; CheckStatus.INSTEAD -> "NOT TODAY"; CheckStatus.REST -> "REST" }, color = accent)
        Text(v.headline, Modifier.testTag("verdict-headline"), style = MaterialTheme.typography.titleMedium, color = AppColors.textPrimary)
        // One plain sentence: what to do, or for a refusal why not and what fits. The evidence sits behind "Why?".
        Text(v.what, Modifier.testTag("verdict-what"), style = MaterialTheme.typography.bodyMedium, color = AppColors.textPrimary)
        // A strength routine is long: its exercises sit behind a toggle. Other steps are short, so they show.
        var showSteps by remember(v) { mutableStateOf(v.activity != Activity.STRENGTH) }
        var showWhy by remember(v) { mutableStateOf(false) }
        val stepsToggle = v.steps.isNotEmpty() && v.activity == Activity.STRENGTH
        val stepList = @Composable {
            v.steps.forEachIndexed { i, s ->
                Text(if (s.startsWith("  ")) "    • ${s.trim()}" else "• $s", Modifier.testTag("verdict-step-$i"), style = MaterialTheme.typography.bodyMedium, color = AppColors.textPrimary)
            }
        }
        // Short steps (and safety lines) show straight under what to do; a routine opens below its toggle.
        if (!stepsToggle && showSteps) stepList()
        if (stepsToggle || v.reasons.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            if (stepsToggle) Toggle(if (showSteps) "Hide the routine" else "See the routine", showSteps, Modifier.testTag("verdict-steps-toggle")) { showSteps = !showSteps }
            if (v.reasons.isNotEmpty()) Toggle(if (showWhy) "Hide why" else "Why?", showWhy, Modifier.testTag("verdict-why")) { showWhy = !showWhy }
        }
        if (stepsToggle && showSteps) stepList()
        // Safety lines never hide behind the routine toggle.
        if (stepsToggle && !showSteps) v.steps.filter { it.startsWith("Safety:") }.forEach { s ->
            Text("• $s", Modifier.testTag("verdict-safety"), style = MaterialTheme.typography.bodyMedium, color = AppColors.textPrimary)
        }
        if (showWhy) v.reasons.forEachIndexed { i, r ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Top) {
                Text(tagLabel(r.tag), style = MaterialTheme.typography.labelSmall, color = AppColors.info)
                Text(r.text, Modifier.weight(1f).testTag("verdict-reason-$i"), style = MaterialTheme.typography.bodySmall, color = AppColors.textMuted)
            }
        }
        if (v.alternatives.isNotEmpty()) {
            Text(if (go) "OR" else "INSTEAD, THESE FIT TODAY", style = AppType.eyebrow, color = AppColors.textMuted)
            v.alternatives.forEachIndexed { i, o ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(AppShapes.small).background(AppColors.surfaceHigh)
                        .clickable(role = Role.Button) { onPick(o) }.padding(horizontal = Spacing.md, vertical = Spacing.sm).testTag("verdict-alt-$i"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    Text("${o.title}, ${o.minutes} min", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = AppColors.textPrimary)
                    Text("›", style = MaterialTheme.typography.titleLarge, color = AppColors.textMuted)
                }
            }
        }
        if (v.activity == Activity.HIP && go) BigActionButton("Start the hip routine", onClick = onHipRoutine, modifier = Modifier.testTag("verdict-hip"))
        verdictPrefill(v, feeling, knee)?.let { pre -> BigActionButton("Log it when done", onClick = { onLog(pre) }, modifier = Modifier.testTag("verdict-log")) }
        if (v.hardCategory != null && v.hardWhat != null) verdictPrefill(v, feeling, knee, hard = true)?.let { pre ->
            Text("OPTIONAL: WANT IT HARDER?", style = AppType.eyebrow, color = AppColors.textMuted)
            Text(v.hardWhat.orEmpty(), Modifier.testTag("verdict-hard"), style = MaterialTheme.typography.bodyMedium, color = AppColors.textPrimary)
            SecondaryButton("Log the harder ride instead", onClick = { onLog(pre) }, modifier = Modifier.fillMaxWidth().testTag("verdict-log-hard"))
        }
    }
}

@Composable
private fun Toggle(label: String, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Text((if (open) "▾ " else "▸ ") + label, style = MaterialTheme.typography.labelLarge, color = AppColors.primary)
    }
}
