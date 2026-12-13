package com.ytgrab.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Minutes a sleep timer can be set to (0 = off). */
val SLEEP_CHOICES = listOf(0, 5, 10, 15, 30, 45, 60, 90, 120)

fun sleepLabel(min: Int): String = when {
    min == 0 -> "Off"
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60} h"
    else -> "${min / 60} h ${min % 60} min"
}

/** Time left on the sleep timer: 4:05 or 1:02:30. */
fun fmtLeft(ms: Long): String {
    val s = (ms + 999) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Menu of sleep-timer lengths; picking one starts the timer, "Off" cancels it. */
@Composable
fun SleepMenu(expanded: Boolean, onDismiss: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        SLEEP_CHOICES.forEach { m ->
            DropdownMenuItem(
                text = { Text(if (m == 0) "Off (cancel timer)" else "Stop after ${sleepLabel(m)}") },
                onClick = {
                    Playback.setSleep(m)
                    onDismiss()
                },
            )
        }
    }
}

/** Loop and sleep timer, for both video and audio. */
@Composable
fun LoopSleepRow() {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val loopText = if (Playback.loop) "🔁  Loop: On" else "🔁  Loop: Off"
        if (Playback.loop) {
            Button(onClick = { Playback.changeLoop(false) }, modifier = Modifier.weight(1f).height(44.dp)) { Text(loopText, maxLines = 1) }
        } else {
            OutlinedButton(onClick = { Playback.changeLoop(true) }, modifier = Modifier.weight(1f).height(44.dp)) { Text(loopText, maxLines = 1) }
        }
        Box(Modifier.weight(1f)) {
            val timerOn = Playback.sleepEndsAt > 0L
            val sleepText = if (timerOn) "😴  ${fmtLeft(Playback.sleepLeftMs)}" else "😴  Sleep: Off"
            if (timerOn) {
                Button(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().height(44.dp)) { Text(sleepText, maxLines = 1) }
            } else {
                OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().height(44.dp)) { Text(sleepText, maxLines = 1) }
            }
            SleepMenu(menu) { menu = false }
        }
    }
}
