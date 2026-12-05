package com.vipplayer.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay

/**
 * A tile that works the same with touch and with a TV remote / D-pad:
 * it highlights when focused, OK/Enter clicks, Menu (or long press) runs
 * [onLongClick].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    shape: Shape = RoundedCornerShape(12.dp),
    background: Color = Color.Transparent,
    padding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    /** Posters and tiles: grow a little and lift when focused. */
    zoom: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (zoom && focused) 1.06f else 1f,
        androidx.compose.animation.core.tween(120),
        label = "focusScale",
    )
    val currentOnFocused by rememberUpdatedState(onFocused)
    // The highlight fades in and out instead of jumping (short, so holding a key stays snappy).
    val bg by androidx.compose.animation.animateColorAsState(
        when {
            focused -> VipColors.Accent
            selected -> VipColors.AccentSoft
            else -> background
        },
        androidx.compose.animation.core.tween(90),
        label = "focusColor",
    )
    val focusBrush = if (focused && VipColors.Accent2 != VipColors.Accent) {
        Brush.horizontalGradient(listOf(VipColors.Accent, VipColors.Accent2))
    } else {
        null
    }
    var m = modifier
    if (zoom) {
        m = m.zIndex(if (focused) 1f else 0f).graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }
    if (focusRequester != null) m = m.focusRequester(focusRequester)
    Box(
        m.clip(shape)
            .then(if (focusBrush != null) Modifier.background(focusBrush) else Modifier.background(bg))
            .onPreviewKeyEvent { e ->
                if (onLongClick != null && e.type == KeyEventType.KeyUp && e.key == Key.Menu) {
                    onLongClick()
                    true
                } else {
                    false
                }
            }
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    if (it.isFocused) currentOnFocused?.invoke()
                }
            }
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(padding),
    ) {
        val boxScope = this
        CompositionLocalProvider(LocalContentColor provides if (focused) VipColors.OnAccent else VipColors.Text) {
            boxScope.content(focused)
        }
    }
}

/** Gives focus to [requester] once it is on screen (needed on TV). */
@Composable
fun AutoFocus(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) {
        repeat(20) {
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
}

/** Channel logo with a lettered fallback; images are cached by Coil. */
@Composable
fun Logo(url: String, name: String, size: Dp, modifier: Modifier = Modifier) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(
        modifier.size(size).clip(RoundedCornerShape(8.dp)).background(VipColors.SurfaceHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                name.firstOrNull()?.uppercase() ?: "?",
                color = VipColors.TextDim,
                fontWeight = FontWeight.Bold,
            )
        }
        if (url.startsWith("http")) {
            val px = with(LocalDensity.current) { size.roundToPx() }
            val ctx = LocalContext.current
            val request = remember(url, px) {
                ImageRequest.Builder(ctx).data(url).size(px).crossfade(false).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { loaded = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Goes one screen back; null on the first screen. Provided by MainActivity. */
val LocalBack = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Small gold-outlined "Back" pill. Shows nothing when there is no screen to go back to. */
@Composable
fun BackChip(modifier: Modifier = Modifier) {
    val back = LocalBack.current ?: return
    val pill = RoundedCornerShape(50)
    FocusBox(
        onClick = back,
        shape = pill,
        padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        modifier = modifier.border(1.dp, Brush.horizontalGradient(MetalGold.map { it.copy(alpha = 0.6f) }), pill),
    ) { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, Modifier.size(18.dp), tint = if (focused) VipColors.OnAccent else VipColors.Accent)
            Spacer(Modifier.width(6.dp))
            Text("Back", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (focused) VipColors.OnAccent else VipColors.Text)
        }
    }
}

@Composable
fun TopBar(title: String, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (LocalBack.current != null) {
            BackChip()
            Spacer(Modifier.width(14.dp))
        }
        Text(
            title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = VipColors.Accent)
    }
}

/** Text field that lets the D-pad move on to the next/previous control. */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val fm = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) {
                false
            } else {
                when (e.key) {
                    Key.DirectionDown -> fm.moveFocus(FocusDirection.Down)
                    Key.DirectionUp -> fm.moveFocus(FocusDirection.Up)
                    else -> false
                }
            }
        },
        label = { Text(label) },
        singleLine = true,
        leadingIcon = leadingIcon,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onNext = { fm.moveFocus(FocusDirection.Down) }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = VipColors.Accent,
            unfocusedBorderColor = VipColors.SurfaceHigh,
            focusedLabelColor = VipColors.Accent,
            cursorColor = VipColors.Accent,
        ),
    )
}


/**
 * Scrolling for D-pad focus: keeps the focused row away from the edges (so the
 * next rows are visible) and scrolls with a short, fast animation instead of
 * the slow default, which lags when a remote key is held down.
 */
@OptIn(ExperimentalFoundationApi::class)
val TvScrollSpec = object : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 90, easing = LinearEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val leading = containerSize * 0.3f
        val trailing = containerSize * 0.7f
        return when {
            size >= containerSize -> offset
            offset < leading -> offset - leading
            offset + size > trailing -> offset + size - trailing
            else -> 0f
        }.let { d ->
            // Never scroll past what is needed to show the item fully.
            if (offset - d < 0f) offset else if (offset + size - d > containerSize) offset + size - containerSize else d
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvScrolling(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvScrollSpec, content = content)
}


/** Thin progress bar for a started movie/episode, or a check mark once watched. */
@Composable
fun ProgressMark(progress: com.vipplayer.app.data.Progress?, modifier: Modifier = Modifier) {
    if (progress == null) return
    if (progress.watched) {
        Box(modifier.fillMaxWidth().padding(4.dp), contentAlignment = Alignment.BottomEnd) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.CheckCircle,
                "Watched",
                tint = VipColors.Accent,
                modifier = Modifier.size(20.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
            )
        }
    } else if (progress.position > 0) {
        androidx.compose.material3.LinearProgressIndicator(
            progress = { progress.fraction },
            color = VipColors.Accent,
            trackColor = Color.Black.copy(alpha = 0.5f),
            modifier = modifier.fillMaxWidth().height(4.dp),
        )
    }
}
