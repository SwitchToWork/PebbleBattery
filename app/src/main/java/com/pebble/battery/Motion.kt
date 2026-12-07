package com.pebble.battery

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

/** Press feedback: a springy squeeze to 93% and back. Replaces plain clickable on pills, tiles and chips. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bouncy(enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val smooth = LocalSmooth.current
    val scale by animateFloatAsState(if (pressed && smooth) 0.93f else 1f, spring(dampingRatio = 0.5f, stiffness = 520f), label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(interactionSource = src, indication = null, enabled = enabled, onLongClick = onLongClick, onClick = onClick)
}

/** Entrance: fades in and rises 24px, each item a little after the previous one. */
fun Modifier.staggerIn(index: Int, step: Long = 45L): Modifier = composed {
    var shown by remember { mutableStateOf(false) }
    val smooth = LocalSmooth.current
    LaunchedEffect(Unit) { if (smooth) delay(index * step); shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(if (smooth) 380 else 0), label = "stagger")
    this.graphicsLayer { alpha = a; translationY = (1f - a) * 24f }
}
