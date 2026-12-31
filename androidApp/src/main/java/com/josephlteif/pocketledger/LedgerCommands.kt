package com.josephlteif.pocketledger

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.speech.tts.TextToSpeech

internal const val LEDGER_COMMAND = "com.josephlteif.pocketledger.COMMAND"

internal fun MainActivity.installLedgerShortcuts() {
    val manager = getSystemService(ShortcutManager::class.java) ?: return
    val commands = listOf("Add expense", "Add income", "Search", "Budgets").take(manager.maxShortcutCountPerActivity)
    if (manager.isRateLimitingActive || manager.dynamicShortcuts.map { it.id }.toSet() == commands.toSet()) return
    manager.setDynamicShortcuts(commands.map { command ->
        ShortcutInfo.Builder(this, command).setShortLabel(command)
            .setIntent(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(LEDGER_COMMAND, command))
            .build()
    })
}

@Composable
internal fun VoiceCommandDialog(show: Boolean, dismiss: () -> Unit, onCommand: (String) -> Unit) {
    var query by remember(show) { mutableStateOf("") }
    var unavailable by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onCommand)
        }
    }
    if (show) AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Ask Pocket Ledger") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(query, { query = it }, label = { Text("Question or command") })
                Text("Try “spending last month”, “cash balance”, “budget summary”, “upcoming”, “add expense 12” or “open loans”.")
                Text(if (unavailable) "No speech recognizer is installed." else "Your speech service may process audio online.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = query.isNotBlank(), onClick = { onCommand(query); dismiss() }) { Text("Ask") }
            if (!unavailable) TextButton(onClick = {
                try {
                    launcher.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
                    dismiss()
                } catch (_: ActivityNotFoundException) { unavailable = true }
            }) { Text("Speak") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Close") } },
    )
}

@Composable
internal fun QueryResultDialog(result: LedgerAnswer, hidden: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(false) }
    var speech by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context, hidden) {
        val engine = if (hidden) null else TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }
        speech = engine
        onDispose { engine?.shutdown() }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (hidden) "Balances hidden" else result.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hidden) Text("Show balances on Home to view financial answers.") else {
                    Text(result.details)
                    if (result.budget) BudgetSummarySuggestion(result.details)
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("Done") } },
        dismissButton = {
            if (!hidden && ready && speech?.voice?.isNetworkConnectionRequired == false) {
                TextButton(onClick = {
                    speech?.speak("${result.title}. ${result.details}".take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "ledger")
                }) { Text("Read aloud") }
            }
        },
    )
}
