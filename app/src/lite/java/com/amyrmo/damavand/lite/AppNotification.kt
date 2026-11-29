package com.amyrmo.damavand.lite

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amyrmo.damavand.lite.ui.theme.LiteColors
import com.amyrmo.damavand.lite.ui.theme.Vazirmatn
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-app notification (1.0.6, PattNG P76, 4a17f084): a small pill
 * at the bottom of the screen, replacing Android Toasts.
 *
 * Toasts are system windows: they ignore the app theme, they stack
 * on top of each other, and on some devices they never show at all
 * (U-1 was a Toast crash). PattNG replaced its snackbar with this
 * queue, and its ToastExt rewrite migrated every toast*() call site
 * automatically. Damavand does the same by hand: [show] from
 * anywhere (Activity, ViewModel, composable), [AppNotificationHost]
 * renders one message at a time at the app root.
 *
 * Queue: replay 0, buffer 16, DROP_OLDEST — a burst never blocks
 * the caller and never floods the screen. Duration follows PattNG:
 * 1500 ms + 30 ms per character, clamped to 2000..5000 ms, with a
 * 250 ms gap between messages.
 */
object AppNotificationManager {

    private val _events = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun show(message: String) {
        _events.tryEmit(message)
    }

    fun durationFor(message: String): Long =
        (1500L + 30L * message.length).coerceIn(2000L, 5000L)
}

/**
 * The bridge composable, wired once at the app root (LiteRoot in
 * MainActivity): collects [AppNotificationManager.events] and shows
 * one pill at a time, bottom-center, above the bottom bar.
 */
@Composable
fun AppNotificationHost(modifier: Modifier = Modifier) {
    var current by remember { mutableStateOf<String?>(null) }
    // One collector serialises the queue: an emission that arrives
    // while a pill is showing waits in the SharedFlow buffer and is
    // picked up after the 250 ms gap.
    LaunchedEffect(Unit) {
        AppNotificationManager.events.collect { message ->
            current = message
            delay(AppNotificationManager.durationFor(message))
            current = null
            delay(250)
        }
    }
    val shown = current
    if (shown != null) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                // 80 dp clears the bottom bar + the navigation bar,
                // like PattNG's BOTTOM offset.
                .padding(bottom = 80.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Text(
                text = shown,
                fontSize = 13.sp,
                color = LiteColors.text,
                fontFamily = Vazirmatn,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .shadow(8.dp, RoundedCornerShape(12.dp))
                    .background(LiteColors.surface, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}
