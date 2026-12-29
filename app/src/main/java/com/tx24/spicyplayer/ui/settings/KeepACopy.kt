package com.tx24.spicyplayer.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The row for something settings backups don't have: a copy of it as a file, and such a file
 * brought back. [read] and [restore] run off the main thread.
 */
@Composable
internal fun KeepACopyRow(
    description: String,
    fileName: String,
    /** Nothing to copy yet when false. */
    hasContent: Boolean,
    read: () -> String,
    /** Takes a file's text; false when it isn't one of these copies. */
    restore: (String) -> Boolean,
    /** Said about such a file. */
    refused: String,
    onRestored: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(read().toByteArray()) } != null }.getOrDefault(false)
            }
            say(if (done) "Copy saved" else "Couldn't save the copy")
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching { restore(context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }.orEmpty()) }.getOrDefault(false)
            }
            say(if (done) "Brought back" else refused)
            if (done) onRestored()
        }
    }
    SettingRow(label = "Keep a copy", description = description, icon = Icons.Rounded.SaveAlt, stacked = true) {
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            SpicyButton("Save a copy", enabled = hasContent, onClick = { runCatching { export.launch(fileName) } })
            // Some file managers label .json as plain text or as nothing in particular.
            SpicyButton("Bring one back", onClick = { runCatching { import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } })
        }
    }
}
