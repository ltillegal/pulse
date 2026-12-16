package com.ludens.pulse.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ludens.pulse.R
import com.ludens.pulse.data.UpdateCenter
import kotlinx.coroutines.launch

/// A one-tap prompt shown after the automatic update check finds a newer build.
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by UpdateCenter.state.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }

    LaunchedEffect(state) {
        val current = state
        if (current is UpdateCenter.State.Failed && attempted) {
            attempted = false
            val message = if (current.message == "download") R.string.download_failed else R.string.update_failed
            Toast.makeText(context, context.getString(message), Toast.LENGTH_LONG).show()
        }
    }

    val available = state as? UpdateCenter.State.Available ?: return
    if (dismissed) return
    val info = available.info

    AlertDialog(
        onDismissRequest = { dismissed = true },
        title = { Text(stringResource(R.string.update_available, info.versionName)) },
        text = {
            Column {
                if (info.notes.isNotBlank()) {
                    Text(info.notes)
                    Spacer(Modifier.height(8.dp))
                }
                Text(stringResource(R.string.update_dialog_hint))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (!UpdateCenter.canInstall(context)) {
                    UpdateCenter.requestInstallPermission(context)
                    Toast.makeText(context, context.getString(R.string.install_permission), Toast.LENGTH_LONG).show()
                } else {
                    dismissed = true
                    attempted = true
                    scope.launch {
                        Toast.makeText(context, context.getString(R.string.downloading), Toast.LENGTH_SHORT).show()
                        UpdateCenter.downloadAndInstall(context, info)
                    }
                }
            }) { Text(stringResource(R.string.update_button)) }
        },
        dismissButton = {
            TextButton(onClick = { dismissed = true }) { Text(stringResource(R.string.update_later)) }
        }
    )
}
