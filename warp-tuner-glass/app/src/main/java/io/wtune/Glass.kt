package io.wtune

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** 0 = off (the default), 1 = subtle, 2 = full. */
fun glassLevel() = int("glass", 0)

/** Frosted glass over [capture], or a plain Material surface when glass is off. */
@Composable
fun Modifier.glass(capture: BackdropCapture, shape: Shape): Modifier {
    val c = MaterialTheme.colorScheme
    val level = glassLevel()
    return if (level == 0) clip(shape).background(c.surfaceVariant)
    else frostedGlass(
        capture, shape,
        tint = c.surfaceVariant.copy(alpha = if (level == 1) 0.66f else 0.4f),
        fallback = c.surfaceVariant,
        blur = if (level == 1) 20.dp else 9.dp
    )
}

/** Expressive button: the pill squares off with a spring while pressed. */
@Composable
fun SpringButton(text: String, enabled: Boolean, click: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val corner by animateIntAsState(if (pressed) 22 else 50, spring(0.5f, 600f), label = "press")
    Button(click, Modifier.fillMaxWidth().height(56.dp), enabled, RoundedCornerShape(corner), interactionSource = source) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
