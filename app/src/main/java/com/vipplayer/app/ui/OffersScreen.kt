package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Offers from the VIP team. The content source is not decided yet, so it shows none. */
@Composable
fun OffersScreen() {
    Column(Modifier.fillMaxSize()) {
        TopBar("Offers")
        Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.CardGiftcard, null, tint = VipColors.Accent, modifier = Modifier.size(64.dp))
                Spacer(Modifier.height(14.dp))
                Text("No offers right now. Check back soon.", color = VipColors.TextDim, textAlign = TextAlign.Center)
            }
        }
    }
}
