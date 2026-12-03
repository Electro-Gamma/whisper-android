package com.whispercppdemo.ui.library

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.whispercppdemo.data.DictEntry
import com.whispercppdemo.overlay.DictationProfile
import com.whispercppdemo.ui.main.LIVE_LANGUAGES
import com.whispercppdemo.ui.main.Panel
import com.whispercppdemo.ui.main.Pill
import com.whispercppdemo.ui.main.SectionTitle
import com.whispercppdemo.ui.theme.Amber
import com.whispercppdemo.ui.theme.Emerald

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun DictationTab(library: LibraryViewModel) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val personalization = library.personalization
    val micPermission = rememberPermissionState(Manifest.permission.RECORD_AUDIO)
    LaunchedEffect(Unit) { library.refreshOverlayState() }

    var newWord by remember { mutableStateOf("") }
    var newSounds by remember { mutableStateOf("") }
    var newTrigger by remember { mutableStateOf("") }
    var newText by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<DictEntry?>(null) }
    var editText by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NoticeBanner(library)

        // ---------------------------------------------------------------- floating microphone
        val canRun = micPermission.status.isGranted && library.overlayPermission
        Panel {
            SectionTitle("Floating microphone")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "A small mic button that floats on top of any app and any keyboard (Samsung, Gboard, ...). " +
                    "Your keyboard is not changed. Tap the mic, speak, tap Done: the text is typed into the field you are using. " +
                    "Hold the mic and slide onto a row to choose the language or to translate to English. " +
                    "It runs on this phone with your model, dictionary and snippets.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(if (micPermission.status.isGranted) "Microphone ok" else "Microphone needed", if (micPermission.status.isGranted) Emerald else Amber)
                Pill(if (library.overlayPermission) "Over apps ok" else "Over apps needed", if (library.overlayPermission) Emerald else Amber)
                Pill(if (library.accessibilityOn) "Typing ok" else "Typing needed", if (library.accessibilityOn) Emerald else Amber)
            }
            Spacer(modifier = Modifier.height(10.dp))
            if (!micPermission.status.isGranted) {
                Button(onClick = { micPermission.launchPermissionRequest() }) { Text("1. Allow microphone") }
                Spacer(modifier = Modifier.height(6.dp))
            }
            if (!library.overlayPermission) {
                Button(onClick = { context.startActivity(library.overlayPermissionIntent()) }) { Text("2. Allow display over other apps") }
                Spacer(modifier = Modifier.height(6.dp))
            }
            if (!library.accessibilityOn) {
                Button(onClick = { context.startActivity(library.accessibilitySettingsIntent()) }) { Text("3. Turn on text insertion") }
                Text(
                    text = "In the list that opens, choose \"Whisper Live text insertion\" and turn it on. It only types the dictated " +
                        "text into the field you are using; it does not read or store anything. If Android says \"Restricted setting\", " +
                        "open App info, tap the three dots and choose \"Allow restricted settings\", then try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                TextButton(onClick = { context.startActivity(library.appInfoIntent()) }) { Text("Open App info") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Show the floating mic",
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = library.overlayEnabled && canRun,
                    onCheckedChange = { library.setOverlay(it) },
                    enabled = canRun
                )
            }
            if (library.overlayEnabled && canRun && !library.accessibilityOn) {
                Text(
                    text = "Without text insertion the dictated text is copied instead: paste it into the field.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        Panel {
            SectionTitle("Floating mic menu")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Languages listed when you hold the mic (up to ${DictationProfile.MAX_LANGUAGES}). A plain tap uses the row you picked last. " +
                    "Use a multilingual model (no \".en\") to switch languages.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(6.dp))
            val full = library.overlayLanguages.size >= DictationProfile.MAX_LANGUAGES
            LIVE_LANGUAGES.forEach { (code, name) ->
                val checked = code in library.overlayLanguages
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { library.setOverlayLanguage(code, it) },
                        enabled = checked || !full
                    )
                    Text(text = name, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Row: translate to English", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                    Text(
                        text = "Speak any language, get English text. Whisper translates on the phone; English is the only target it supports.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Switch(checked = library.overlayTranslateRow, onCheckedChange = { library.updateOverlayTranslateRow(it) })
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Polish the text", style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                    Text(
                        text = "Removes um/uh, fixes spacing, capitals and the final full stop. \"Use raw\" in the result bar undoes it. " +
                            "The \"Quick note\" row never polishes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }
                Switch(checked = library.overlayPolish, onCheckedChange = { library.updateOverlayPolish(it) })
            }
        }

        // ---------------------------------------------------------------- dictionary
        Panel {
            SectionTitle("Dictionary")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Names, jargon and product terms. Whisper is given these words as a hint (starred ones first). " +
                    "\"Sounds like\" lists spellings the model tends to write instead; they are replaced by your word everywhere.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = newWord,
                onValueChange = { newWord = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Word or name") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = newSounds,
                onValueChange = { newSounds = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Sounds like (optional, comma separated)") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    library.addWord(newWord, newSounds, false)
                    newWord = ""
                    newSounds = ""
                },
                enabled = newWord.isNotBlank()
            ) { Text("Add to dictionary") }

            if (personalization.dictionary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
            }
            personalization.dictionary.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(text = entry.word, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                            if (entry.learned) {
                                Pill("Learned", scheme.secondary)
                            }
                        }
                        if (entry.soundsLike.isNotEmpty()) {
                            Text(
                                text = "sounds like: " + entry.soundsLike.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = { library.setStarred(entry.id, !entry.starred) }) {
                        Text(if (entry.starred) "Starred" else "Star")
                    }
                    TextButton(onClick = {
                        editing = entry
                        editText = entry.soundsLike.joinToString(", ")
                    }) { Text("Edit") }
                    TextButton(onClick = { library.deleteWord(entry.id) }) { Text("Delete", color = scheme.error) }
                }
            }
        }

        // ---------------------------------------------------------------- snippets
        Panel {
            SectionTitle("Snippets and replacements")
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Say a trigger phrase and the saved text is inserted instead (for example \"my email\"). " +
                    "Type \\n for a new line, so \"new line\" can start a new line while you dictate.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = newTrigger,
                onValueChange = { newTrigger = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("When I say") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedTextField(
                value = newText,
                onValueChange = { newText = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Insert this text") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    library.addReplacement(newTrigger, newText)
                    newTrigger = ""
                    newText = ""
                },
                enabled = newTrigger.isNotBlank() && newText.isNotEmpty()
            ) { Text("Add snippet") }

            personalization.replacements.forEach { rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = rule.trigger, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                        Text(
                            text = rule.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                    Switch(checked = rule.enabled, onCheckedChange = { library.setReplacementEnabled(rule.id, it) })
                    TextButton(onClick = { library.deleteReplacement(rule.id) }) { Text("Delete", color = scheme.error) }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }

    editing?.let { entry ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Sounds like: " + entry.word) },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    label = { Text("Spellings, comma separated") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    library.setSoundsLike(entry.id, editText)
                    editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}
