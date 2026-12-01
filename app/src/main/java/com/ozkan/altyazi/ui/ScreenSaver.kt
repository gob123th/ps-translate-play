package com.ozkan.altyazi.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ozkan.altyazi.R
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * PSTranslatePlay: battery saver. The phone's AMOLED screen goes black at the lowest brightness
 * while the stream, OCR, translation and the TV keep running (the app stays in the foreground, so
 * MIUI doesn't stop it the way it would after locking the screen). Tap anywhere to wake.
 *
 * Only a dim hint and the latest line are drawn; they move every 30 s so nothing burns in.
 */
@Composable
fun ScreenSaver(latest: String?, onWake: () -> Unit) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity) {
        val window = activity?.window
        val before = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window?.attributes?.apply { screenBrightness = 0.01f }
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = before }
        }
    }
    BackHandler(onBack = onWake)

    var fx by remember { mutableFloatStateOf(0.5f) }
    var fy by remember { mutableFloatStateOf(0.5f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            fx = Random.nextFloat()
            fy = Random.nextFloat()
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onWake)
    ) {
        val boxW = 260.dp
        val x = (maxWidth - boxW).coerceAtLeast(0.dp) * fx
        val y = (maxHeight - 90.dp).coerceAtLeast(0.dp) * fy
        Column(Modifier.offset(x, y).widthIn(max = boxW)) {
            Text(
                stringResource(R.string.saver_hint),
                color = Color(0xFF3A3F4A),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            if (!latest.isNullOrBlank()) {
                Text(latest, color = Color(0xFF4A5060), fontSize = 15.sp, maxLines = 2, textAlign = TextAlign.Center)
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
