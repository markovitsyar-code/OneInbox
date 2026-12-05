package com.oneinbox.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneinbox.app.data.PhoneCloud
import com.oneinbox.app.ui.MainViewModel
import com.oneinbox.app.ui.fmtTime
import com.oneinbox.app.ui.theme.LocalPalette
import kotlinx.coroutines.launch

/**
 * "Sync with your PC": the same done, snoozed, rated and labeled messages (and WhatsApp messages) on the phone
 * and in One Inbox for Windows, through a hidden One Inbox space in the user's Google Drive.
 */
@Composable
fun PhoneSyncSettings(vm: MainViewModel) {
    val p = LocalPalette.current
    val cloud = vm.c.cloud
    val st by cloud.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var ask by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf("") }
    var pass2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var changing by remember { mutableStateOf(false) }

    fun turnOn() {
        scope.launch {
            runCatching { cloud.turnOn(pass) }
                .onSuccess { r -> ask = false; vm.say(r?.error ?: "Sync is on") }
                .onFailure { e -> if (e !is PhoneCloud.NeedsConsent) error = e.message ?: "Couldn't turn sync on" }
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (cloud.consentResult(res.data)) turnOn() else error = "Google Drive access wasn't allowed"
    }
    fun start() {
        error = null
        when {
            pass.length < 8 -> error = "Use a passphrase of at least 8 characters"
            pass != pass2 -> error = "The two passphrases are different"
            else -> scope.launch {
                runCatching { cloud.turnOn(pass) }
                    .onSuccess { r -> ask = false; vm.say(r?.error ?: "Sync is on") }
                    .onFailure { e ->
                        if (e is PhoneCloud.NeedsConsent) consent.launch(IntentSenderRequest.Builder(e.intent).build())
                        else error = e.message ?: "Couldn't turn sync on"
                    }
            }
        }
    }

    Column(Modifier.padding(vertical = 6.dp)) {
        TextButton(onClick = {
            scope.launch {
                val (c, l) = com.oneinbox.app.cloud.ListRecovery.recover(vm.c.repo)
                vm.say(if (c + l == 0) "Nothing missing to restore" else "Restored $c categories and $l labels")
            }
        }) { Text("Restore categories & labels") }
        if (!st.on) {
            Text("See the same done, snoozed, rated and labeled messages — and WhatsApp messages — here and in One Inbox for Windows. " +
                "Uses a hidden One Inbox space in your Google Drive, encrypted with a passphrase.", color = p.muted, fontSize = 13.sp)
            Button(onClick = { ask = true }, Modifier.padding(top = 8.dp)) { Text("Turn on sync") }
        } else {
            Text("On · ${st.account}", color = p.text, fontWeight = FontWeight.SemiBold)
            Text(when {
                st.running -> "Syncing…"
                st.error != null -> st.error!!
                st.lastRun > 0 -> "Last synced ${fmtTime(st.lastRun)}" + if (st.devices.isNotEmpty()) " · with ${st.devices.joinToString()}" else " · no PC yet"
                else -> "Waiting for the first sync"
            }, color = if (st.error != null) p.important else p.muted, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        runCatching { cloud.run() }.onFailure { e ->
                            if (e is PhoneCloud.NeedsConsent) consent.launch(IntentSenderRequest.Builder(e.intent).build())
                        }
                    }
                }) { Text("Sync now") }
                OutlinedButton(onClick = { changing = true }) { Text("Passphrase") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { scope.launch { cloud.turnOff(false); vm.say("Sync turned off") } }) { Text("Turn off") }
                TextButton(onClick = { scope.launch { cloud.turnOff(true); vm.say("Sync off — synced data removed") } }) { Text("Turn off and remove data") }
            }
        }
    }

    if (ask || changing) AlertDialog(
        onDismissRequest = { ask = false; changing = false },
        title = { Text(if (changing) "New sync passphrase" else "Sync with your PC") },
        text = {
            Column {
                Text(if (changing) "Use the same new passphrase in One Inbox for Windows." else
                    "Choose a passphrase and use the same one on the PC. Then pick the Google account to keep the sync data in.", fontSize = 13.sp)
                OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text("Passphrase") }, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(pass2, { pass2 = it }, Modifier.fillMaxWidth().padding(top = 4.dp), singleLine = true,
                    label = { Text("Passphrase again") }, visualTransformation = PasswordVisualTransformation())
                error?.let { Text(it, color = p.important, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (changing) {
                    if (pass.length < 8 || pass != pass2) error = "At least 8 characters, typed the same twice"
                    else scope.launch { cloud.changePassphrase(pass); changing = false; vm.say("Passphrase changed — change it on the PC too") }
                } else start()
            }) { Text(if (changing) "Save" else "Continue") }
        },
        dismissButton = { TextButton(onClick = { ask = false; changing = false }) { Text("Cancel") } },
    )
}
