package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Asks for a 4-digit PIN. [onPin] returns an error message, or null when accepted. */
@Composable
fun PinDialog(title: String, onDismiss: () -> Unit, onPin: (String) -> String?) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    fun submit() {
        if (pin.length < 4) {
            error = "Enter 4 digits"
            return
        }
        error = onPin(pin)
        if (error != null) pin = ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VipColors.Surface,
        confirmButton = {},
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                TvTextField(
                    pin,
                    { v -> pin = v.filter { it.isDigit() }.take(4); if (pin.length == 4) submit() },
                    "PIN",
                    modifier = Modifier.focusRequester(focus),
                    password = true,
                    keyboardType = KeyboardType.NumberPassword,
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Color(0xFFFF8A80))
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusBox(onClick = { submit() }, background = VipColors.SurfaceHigh, padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
                        Text("OK", fontWeight = FontWeight.Bold)
                    }
                    FocusBox(onClick = onDismiss, padding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) { Text("Cancel") }
                }
            }
        },
    )
}
