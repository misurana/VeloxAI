package com.velox.ai.ui.settings

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.velox.ai.voice.OwnerVoice
import com.velox.ai.voice.SpeakerScore
import kotlinx.coroutines.*

private val phrases = listOf(
    "Hey Jaanu, what time is it?",
    "Jaanu, aaj mausam kaisa hai?",
    "Remind me to call home this evening.",
    "Jaanu, mere liye ek alarm lagao.",
    "Good morning Jaanu, what’s on my calendar?",
    "Jaanu, please read my messages."
)

@Composable
internal fun OwnerSetup(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val samples = remember { mutableStateListOf<FloatArray>() }
    var registered by remember { mutableStateOf(OwnerVoice.registered(context)) }
    var authorized by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var complete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(0f) }
    var deleting by remember { mutableStateOf(false) }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        authorized = it
        if (!it) message = "Allow microphone access to record a sample."
    }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) {
            if (deleting) {
                runCatching { OwnerVoice.forget(context) }
                    .onSuccess { registered = false; message = "Profile removed. Voice commands are locked." }
                    .onFailure { message = "Could not remove profile." }
            } else mic.launch(Manifest.permission.RECORD_AUDIO)
        } else message = "Device verification cancelled."
    }
    fun authenticate(remove: Boolean) {
        deleting = remove
        val lock = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val intent = lock.createConfirmDeviceCredentialIntent("Jaanu", if (remove) "Remove voice profile" else "Register owner voice")
        if (intent == null) message = "Set up a phone screen lock first."
        else unlock.launch(intent)
    }
    Dialog(onDismissRequest = { if (!working) onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
                Text("J A A N U", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(when {
                    complete -> "Voice profile saved"
                    !authorized -> if (registered) "Manage your voice" else "Teach me your voice"
                    samples.size == 5 -> "Check your voice"
                    else -> "Sample ${samples.size + 1} of 5"
                }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                if (complete) {
                    Text("Add your key in Settings → Gemini API, then turn on the microphone. Use a full phrase for each command.")
                    Button(onClick = onClose) { Text("Open Jaanu") }
                } else if (!authorized) {
                    Text("Record five phrases in a quiet room, then test one more. Only an encrypted voice profile is saved. Audio that passes the check goes to Gemini. Similar voices or recordings may pass.", textAlign = TextAlign.Center)
                    Button(onClick = { authenticate(false) }) { Text(if (registered) "Replace profile" else "Set up my voice") }
                    if (registered) TextButton(onClick = { authenticate(true) }) { Text("Remove profile") }
                } else {
                    Text("Tap Record, then say the phrase naturally. You have four seconds.", textAlign = TextAlign.Center)
                    Text(phrases[samples.size], style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    LinearProgressIndicator(progress = progress, modifier = Modifier.fillMaxWidth())
                    Button(enabled = !working, onClick = {
                        working = true
                        progress = 0f
                        message = ""
                        scope.launch {
                            try {
                                val v = OwnerVoice.sample(context) { progress = it }
                                ensureActive()
                                if (samples.isNotEmpty() && !SpeakerScore.matches(samples.first(), v)) {
                                    message = "That sample didn’t match. Try the phrase again."
                                } else if (samples.size < 5) {
                                    samples.add(v)
                                    progress = 0f
                                } else {
                                    val profile = SpeakerScore.centroid(samples)
                                    if (SpeakerScore.matches(profile, v)) {
                                        OwnerVoice.save(context, profile)
                                        complete = true
                                    } else message = "Try the test again in a quieter place."
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (_: IllegalArgumentException) { message = "Speak clearly for at least two seconds and retry." }
                            catch (_: LinkageError) { message = "Speaker model unavailable on this device. Voice stays locked." }
                            catch (_: Exception) { message = "Could not verify. Check microphone access and retry." }
                            finally { working = false }
                        }
                    }) { Text(if (!working) "Record" else if (progress < 1f) "Listening…" else "Checking…") }
                    if (!working && samples.isNotEmpty()) TextButton(onClick = { samples.clear(); message = ""; progress = 0f }) { Text("Start over") }
                }
                if (message.isNotEmpty()) Text(message, textAlign = TextAlign.Center)
                if (!complete && !working) TextButton(onClick = onClose) {
                    Text(if (registered) "Cancel" else "Continue with text only")
                }
            }
        }
    }
}
