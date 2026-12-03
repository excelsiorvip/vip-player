package com.vipplayer.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.vipplayer.app.data.Panel

/** Offers from the reseller's admin panel. */
@Composable
fun OffersScreen() {
    LaunchedEffect(Unit) { Panel.ensureFresh() }
    val offers = Panel.status?.offers.orEmpty()
    Column(Modifier.fillMaxSize()) {
        TopBar("Offers")
        if (offers.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Outlined.CardGiftcard, null, tint = VipColors.Accent, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("No offers right now. Check back soon.", color = VipColors.TextDim, textAlign = TextAlign.Center)
                }
            }
            return
        }
        val first = remember { FocusRequester() }
        AutoFocus(first)
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            itemsIndexed(offers, key = { _, o -> o.id }) { i, o ->
                // Focusable so a TV remote can scroll through long offers.
                FocusBox(
                    onClick = {},
                    focusRequester = if (i == 0) first else null,
                    background = VipColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    padding = PaddingValues(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (o.image.isNotBlank()) {
                            AsyncImage(
                                model = o.image,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(220.dp).height(124.dp).clip(RoundedCornerShape(10.dp)),
                            )
                            Spacer(Modifier.width(18.dp))
                        } else {
                            Icon(Icons.Outlined.CardGiftcard, null, tint = VipColors.Accent, modifier = Modifier.size(40.dp))
                            Spacer(Modifier.width(16.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(o.title, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            if (o.body.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(o.body, color = VipColors.TextDim)
                            }
                            if (o.link.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(o.link, color = VipColors.Accent, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
