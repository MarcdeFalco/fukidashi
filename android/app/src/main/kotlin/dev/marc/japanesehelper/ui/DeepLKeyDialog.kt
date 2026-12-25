package dev.marc.japanesehelper.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.marc.japanesehelper.DeepL
import dev.marc.japanesehelper.R

/** Saisie de la clé DeepL ; une clé déjà enregistrée n'est jamais réaffichée. */
@Composable
fun DeepLKeyDialog(deepL: DeepL, onSaved: () -> Unit = {}, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.deepl_key)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.deepl_key_help))
                if (deepL.hasSavedKey) Text(stringResource(R.string.deepl_key_present))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.deepl_key)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = key.isNotBlank(),
                onClick = {
                    deepL.saveKey(key)
                    onDismiss()
                    onSaved()
                },
            ) { Text(stringResource(R.string.deepl_key_save)) }
        },
        dismissButton = {
            Row {
                if (deepL.hasSavedKey) {
                    TextButton(onClick = {
                        deepL.saveKey("")
                        onDismiss()
                    }) { Text(stringResource(R.string.deepl_key_delete)) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.words_cancel)) }
            }
        },
    )
}
