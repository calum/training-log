package com.calum.traininglog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.calum.traininglog.core.BikeCategory
import com.calum.traininglog.core.Feeling
import com.calum.traininglog.core.RideLoad
import com.calum.traininglog.core.RUN_LABEL
import com.calum.traininglog.core.RUN_WALK_LABEL
import com.calum.traininglog.core.RideLog
import com.calum.traininglog.core.SessionType
import com.calum.traininglog.core.TreadmillStyle
import com.calum.traininglog.ui.BigActionButton
import com.calum.traininglog.ui.BigNumberStepper
import com.calum.traininglog.ui.SecondaryButton
import com.calum.traininglog.ui.SectionCard

// ---------------- Manual log ----------------

/** What the "What was it?" chips offer. The two run options are treadmill-type records labelled for the knee-gated run stage. */
private enum class Pick(val label: String, val type: SessionType, val run: String? = null) {
    WALK("Treadmill", SessionType.TREADMILL),
    RUN_WALK("Run-walk", SessionType.TREADMILL, RUN_WALK_LABEL),
    RUN("Run", SessionType.TREADMILL, RUN_LABEL),
    CORE("Core", SessionType.CORE),
    HIKE("Hike / walk", SessionType.HIKE),
    BIKE("Bike", SessionType.BIKE),
    GYM("Gym", SessionType.GYM),
}

private fun whenLabel(d: Int) = when (d) { 0 -> "Today"; 1 -> "Yesterday"; else -> "$d days ago" }

@Composable
fun ManualLogScreen(vm: AppViewModel) {
    val prefill = remember { vm.takeManualPrefill() }
    var pick by remember { mutableStateOf(Pick.entries.first { it.run == prefill?.runLabel && it.type == (prefill?.type ?: SessionType.TREADMILL) }) }
    val type = pick.type
    var runMinText by remember { mutableStateOf(prefill?.runMinutes?.toString() ?: "") }
    var kmText by remember { mutableStateOf("") }
    var runKnee by remember { mutableStateOf<Int?>(null) }
    var daysAgo by remember { mutableIntStateOf(0) }
    var minutes by remember { mutableIntStateOf(prefill?.minutes?.coerceIn(5, 300) ?: 30) }
    var style by remember { mutableStateOf(TreadmillStyle.STEADY) }
    var note by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(prefill?.category) }
    var avgText by remember { mutableStateOf("") }
    var npText by remember { mutableStateOf("") }
    var tssText by remember { mutableStateOf("") }
    val ftp = vm.data.collectAsState().value.profile.settings.ftpWatts
    fun ride() = RideLog(category, avgText.toIntOrNull(), npText.toIntOrNull(), tssText.toIntOrNull())
    Page {
        Title("Log a session")
        Muted("Already done it? Add it here without starting an activity.")
        SectionCard(title = "What was it?") {
            // Gym is only offered when it arrives pre-filled (a home or gym strength advice); gym sessions are otherwise logged live.
            ChipFlow(Pick.entries.filter { it != Pick.GYM || prefill?.type == SessionType.GYM }, pick, { it.label }) { pick = it }
        }
        SectionCard(title = "When?") {
            ChipFlow((0..2).toList(), daysAgo, ::whenLabel) { daysAgo = it }
            BigNumberStepper(
                value = daysAgo.toString(), unit = if (daysAgo == 1) "day ago" else "days ago",
                onMinus = { daysAgo = maxOf(0, daysAgo - 1) },
                onPlus = { daysAgo = minOf(14, daysAgo + 1) },
                label = "Or go further back (up to 14 days)",
            )
        }
        SectionCard(title = "How long?") {
            BigNumberStepper(
                value = minutes.toString(), unit = "min",
                onMinus = { minutes = maxOf(5, minutes - 5) },
                onPlus = { minutes = minOf(300, minutes + 5) },
            )
            ChipFlow(listOf(10, 15, 20, 30, 45, 60, 90, 120, 180), minutes, { "$it min" }) { minutes = it }
        }
        if (pick == Pick.RUN_WALK || pick == Pick.RUN) {
            SectionCard(title = if (pick == Pick.RUN_WALK) "Run-walk" else "Run") {
                val num = KeyboardOptions(keyboardType = KeyboardType.Number)
                if (pick == Pick.RUN_WALK) {
                    OutlinedTextField(runMinText, { runMinText = it.filter(Char::isDigit).take(3) }, label = { Text("Minutes spent running (not counting the walking)") },
                        keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("run-minutes"))
                }
                OutlinedTextField(kmText, { kmText = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, label = { Text("Distance in km (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth().testTag("run-km"))
                Muted("Knee after the run (0 to 10). Add it so this run counts towards your running stage; without a score it is logged but does not move the stage.")
                ChipFlow<Int?>((0..10).toList(), runKnee, { it.toString() }) { runKnee = if (runKnee == it) null else it }
            }
        }
        if (pick == Pick.WALK) {
            SectionCard(title = "Style") {
                ChipFlow(TreadmillStyle.entries, style, { it.label }) { style = it }
            }
        }
        if (type == SessionType.BIKE) {
            SectionCard(title = "Ride") {
                ChipFlow<BikeCategory?>(BikeCategory.entries, category, { it!!.label }) { category = if (category == it) null else it }
                val num = KeyboardOptions(keyboardType = KeyboardType.Number)
                OutlinedTextField(avgText, { avgText = it.filter(Char::isDigit).take(4) }, label = { Text("Average watts (optional)") },
                    keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ride-avg"))
                OutlinedTextField(npText, { npText = it.filter(Char::isDigit).take(4) }, label = { Text("Normalised power (optional)") },
                    keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ride-np"))
                OutlinedTextField(tssText, { tssText = it.filter(Char::isDigit).take(4) }, label = { Text("TSS (optional)") },
                    keyboardOptions = num, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("ride-tss"))
                val est = if (tssText.isBlank()) RideLoad.estimateTss(avgText.toIntOrNull(), ftp, minutes) else null
                if (est != null) Muted("Estimated TSS $est (estimate) from average watts and your FTP of $ftp W.")
                else if (tssText.isBlank() && avgText.isNotBlank() && ftp == null) Muted("Set your FTP in Settings, Bike, to get a load estimate from average watts.")
            }
        }
        OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
        BigActionButton("Add to log", onClick = {
            val home = prefill?.takeIf { it.dayLabel != null && type == it.type } // the home strength advice, still a GYM log
            vm.saveManual(
                type, daysAgo, minutes, style, note, if (type == SessionType.BIKE) ride() else null,
                feeling = home?.feeling ?: Feeling.GOOD, kneePain = if (pick.run != null) runKnee else home?.kneePain, dayLabel = home?.dayLabel,
                runLabel = pick.run, runMinutes = runMinText.toIntOrNull(), distanceKm = kmText.toDoubleOrNull(),
                homeRoutine = home?.routine,
            )
        })
        Muted("Live guided sessions, with each set tracked, are under Start (Guided sessions and more on Home).")
        SecondaryButton("Back", onClick = { vm.back() }, modifier = Modifier.fillMaxWidth())
    }
}
