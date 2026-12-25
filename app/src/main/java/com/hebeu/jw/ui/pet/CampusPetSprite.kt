// SPDX-License-Identifier: GPL-3.0-only
package com.hebeu.jw.ui.pet

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hebeu.jw.ui.kit.campusReduceMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.min

private const val FRAME_SIZE = 192
private const val COLUMNS = 8
private const val FRAME_MS = 83L
private const val PRIVATE_DIR = "hue-private-pet"

internal enum class PetClip(val filename: String, val frames: Int) {
    IDLE("idle", 117), IDLE2("idle2", 32), TAP("tap", 76),
    GREET("greet", 49), GROOM("groom", 34), HAPPY("happy", 60);

    val durationMillis: Long get() = frames * FRAME_MS
    fun sourceOffset(frame: Int): IntOffset {
        val index = frame.coerceIn(0, frames - 1)
        return IntOffset(index % COLUMNS * FRAME_SIZE, index / COLUMNS * FRAME_SIZE)
    }
}

internal fun privatePetClip(motion: CampusPetMotion, actionId: Int): PetClip = when (motion) {
    CampusPetMotion.IDLE -> PetClip.IDLE
    CampusPetMotion.PET -> if ((actionId / 2) % 2 == 0) PetClip.TAP else PetClip.GROOM
    CampusPetMotion.GREET -> PetClip.GREET
    CampusPetMotion.THINK -> PetClip.IDLE2
    CampusPetMotion.HAPPY -> PetClip.HAPPY
}

private data class SpriteFrame(val image: ImageBitmap, val offset: IntOffset = IntOffset.Zero)

private suspend fun readSprite(context: Context, name: String, clip: PetClip?): ImageBitmap? =
    withContext(Dispatchers.IO) {
        val file = "$PRIVATE_DIR/$name-${clip?.filename ?: "still"}.webp"
        runCatching {
            val bitmap = context.assets.open(file).use { BitmapFactory.decodeStream(it) } ?: return@runCatching null
            val expectedWidth = FRAME_SIZE * if (clip == null) 1 else COLUMNS
            val expectedHeight = FRAME_SIZE * if (clip == null) 1 else (clip.frames + COLUMNS - 1) / COLUMNS
            if (bitmap.width != expectedWidth || bitmap.height != expectedHeight) {
                bitmap.recycle()
                return@runCatching null
            }
            bitmap.asImageBitmap()
        }.getOrNull()
    }

/**
 * Generic native frame-atlas playback. No Live2D SDK, runtime, WebView or model data is needed.
 * Content is an optional private demo asset pack; normally the open renderer is used instead.
 */
@Composable
internal fun CampusPetSprite(
    kind: CampusPetKind,
    motion: CampusPetMotion,
    actionId: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reduce = campusReduceMotion()
    val name = if (kind == CampusPetKind.BEAR) "hijiki" else "tororo"
    var still by remember(name) { mutableStateOf<ImageBitmap?>(null) }
    var current by remember(name) { mutableStateOf<SpriteFrame?>(null) }
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(name, context) {
        still = readSprite(context, name, null)
        if (still == null) {
            // The pack is validated at build time; a missing/invalid still nevertheless degrades
            // to the established bundled static image rather than crashing the app.
            still = withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open("kurocat-pet/fallback-${kind.name.lowercase(java.util.Locale.ROOT)}.png")
                        .use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                }.getOrNull()
            }
        }
    }
    LaunchedEffect(name, motion, actionId, reduce, visible, lifecycle) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (reduce) {
                current = null
                // Keep a still pose rather than decoding/running an animation under reduced motion.
                return@repeatOnLifecycle
            }
            var clip = privatePetClip(motion, actionId)
            while (true) {
                val atlas = readSprite(context, name, clip)
                if (atlas == null) {
                    current = null
                    break
                }
                for (frame in 0 until clip.frames) {
                    current = SpriteFrame(atlas, clip.sourceOffset(frame))
                    delay(FRAME_MS)
                }
                clip = if (clip == PetClip.IDLE) PetClip.IDLE2 else PetClip.IDLE
            }
        }
    }
    Canvas(modifier.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow()
        visible = bounds.width > 0f && bounds.height > 0f
    }) {
        val frame = if (reduce) null else current
        val bitmap = frame?.image ?: still ?: return@Canvas
        val sourceSize = if (frame != null) IntSize(FRAME_SIZE, FRAME_SIZE) else IntSize(bitmap.width, bitmap.height)
        val side = min(size.width, size.height).toInt().coerceAtLeast(1)
        drawImage(
            image = bitmap,
            srcOffset = frame?.offset ?: IntOffset.Zero,
            srcSize = sourceSize,
            dstOffset = IntOffset(((size.width - side) / 2).toInt(), ((size.height - side) / 2).toInt()),
            dstSize = IntSize(side, side),
        )
    }
}
