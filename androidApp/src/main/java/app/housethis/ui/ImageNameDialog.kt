package app.housethis.ui

import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.text.input.ImeAction

/** Default shows as grey placeholder: OK keeps it, typing replaces it. Dismissing also keeps the default. */
@Composable
fun ImageNameDialog(defaultName: String, onConfirm: (String) -> Unit) {
    var text by remember(defaultName) { mutableStateOf("") }
    val confirm = { onConfirm(text.trim().ifEmpty { defaultName }) }
    AlertDialog(
        onDismissRequest = { onConfirm(defaultName) },
        title = { Text("Image Name") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(defaultName) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { confirm() }),
            )
        },
        confirmButton = { TextButton(onClick = confirm) { Text("OK") } },
    )
}
