package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.manga.enhancer.EnhancementCandidate
import com.example.manga.enhancer.EnhancementJobPhase
import com.example.manga.formatBytes
import com.example.ui.theme.EnhancerPurple
import com.example.ui.theme.EnhancerPurpleLight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private data class DecodedPreviewPair(
    val before: ImageBitmap?,
    val after: ImageBitmap?,
    val beforeDims: String = "",
    val afterDims: String = "",
    val error: String? = null,
)

/**
 * Interactive real Before/After comparison dialog displaying the actual original page 1
 * vs the actual enhanced output page 1 with draggable split divider and pinch-to-zoom.
 */
@Composable
fun MangaEnhancementPreviewDialog(
    candidate: EnhancementCandidate,
    onDismiss: () -> Unit,
    onRequestReplace: (() -> Unit)? = null,
    onKeepOriginal: (() -> Unit)? = null,
) {
    var splitFraction by remember(candidate.candidateId) { mutableFloatStateOf(0.5f) }
    var zoomScale by remember(candidate.candidateId) { mutableFloatStateOf(1f) }
    var panOffset by remember(candidate.candidateId) { mutableStateOf(Offset.Zero) }

    val previewPair by produceState<DecodedPreviewPair?>(
        initialValue = null,
        key1 = candidate.previewOriginalPath,
        key2 = candidate.previewEnhancedPath,
    ) {
        value = withContext(Dispatchers.IO) {
            try {
                val beforeFile = candidate.previewOriginalPath.takeIf { it.isNotBlank() }?.let(::File)
                val afterFile = candidate.previewEnhancedPath.takeIf { it.isNotBlank() }?.let(::File)
                if (beforeFile == null || !beforeFile.exists() || afterFile == null || !afterFile.exists()) {
                    DecodedPreviewPair(null, null, error = "Preview files unavailable on disk.")
                } else {
                    val beforeBmp = decodeSampledPreview(beforeFile, 1600)
                    val afterBmp = decodeSampledPreview(afterFile, 1600)
                    val beforeBounds = readBoundsLabel(beforeFile)
                    val afterBounds = readBoundsLabel(afterFile)
                    DecodedPreviewPair(
                        before = beforeBmp,
                        after = afterBmp,
                        beforeDims = beforeBounds,
                        afterDims = afterBounds,
                        error = if (beforeBmp == null || afterBmp == null) "Could not decode preview image." else null,
                    )
                }
            } catch (e: Throwable) {
                DecodedPreviewPair(null, null, error = e.message ?: "Preview load error.")
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, EnhancerPurple.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .testTag("enhancer_preview_dialog"),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.enhancer_preview_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${candidate.fileName} • ${candidate.engineId.shortLabel} ${candidate.scale}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
                            zoomScale = (zoomScale - 0.5f).coerceIn(1f, 4f)
                            if (zoomScale <= 1.05f) panOffset = Offset.Zero
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("enhancer_preview_zoom_out"),
                    ) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out")
                    }
                    IconButton(
                        onClick = { zoomScale = (zoomScale + 0.5f).coerceIn(1f, 4f) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("enhancer_preview_zoom_in"),
                    ) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in")
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("enhancer_preview_close"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                    }
                }

                // Real Interactive Before/After Image Viewport
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF0A0F14))
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextZoom = (zoomScale * zoom).coerceIn(1f, 4f)
                                zoomScale = nextZoom
                                panOffset = if (nextZoom > 1.02f) {
                                    Offset(
                                        x = (panOffset.x + pan.x).coerceIn(-600f * nextZoom, 600f * nextZoom),
                                        y = (panOffset.y + pan.y).coerceIn(-600f * nextZoom, 600f * nextZoom),
                                    )
                                } else {
                                    Offset.Zero
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val pair = previewPair
                    when {
                        pair == null -> CircularProgressIndicator(color = EnhancerPurple)
                        pair.error != null -> Text(
                            text = pair.error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp),
                        )
                        pair.before != null && pair.after != null -> {
                            val density = LocalDensity.current
                            val boxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

                            // Bottom layer: AFTER (enhanced)
                            Image(
                                bitmap = pair.after,
                                contentDescription = stringResource(R.string.enhancer_preview_after),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = zoomScale,
                                        scaleY = zoomScale,
                                        translationX = panOffset.x,
                                        translationY = panOffset.y,
                                    ),
                            )
                            // Top clipped layer: BEFORE (original)
                            Image(
                                bitmap = pair.before,
                                contentDescription = stringResource(R.string.enhancer_preview_before),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .drawWithContent {
                                        clipRect(right = size.width * splitFraction) {
                                            this@drawWithContent.drawContent()
                                        }
                                    }
                                    .graphicsLayer(
                                        scaleX = zoomScale,
                                        scaleY = zoomScale,
                                        translationX = panOffset.x,
                                        translationY = panOffset.y,
                                    ),
                            )

                            // Labels
                            Surface(
                                color = Color.Black.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = "${stringResource(R.string.enhancer_preview_before)} ${pair.beforeDims}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Surface(
                                color = EnhancerPurple.copy(alpha = 0.85f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = "${stringResource(R.string.enhancer_preview_after)} ${pair.afterDims}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }

                            // Draggable Split Divider Handle
                            val handleXPx = (boxWidthPx * splitFraction).roundToInt()
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .offset { IntOffset(x = handleXPx - with(density) { 24.dp.roundToPx() }, y = 0) }
                                    .width(48.dp)
                                    .fillMaxHeight()
                                    .pointerInput(boxWidthPx) {
                                        detectHorizontalDragGestures { change, dragAmount ->
                                            change.consume()
                                            splitFraction = (splitFraction + dragAmount / boxWidthPx).coerceIn(0.05f, 0.95f)
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .fillMaxHeight()
                                        .background(EnhancerPurpleLight),
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = EnhancerPurple,
                                    border = BorderStroke(2.dp, Color.White),
                                    modifier = Modifier.size(34.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                                            contentDescription = "Drag split divider",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Slider + File Size Comparison + Approval Buttons
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Slider(
                        value = splitFraction,
                        onValueChange = { splitFraction = it.coerceIn(0.05f, 0.95f) },
                        colors = SliderDefaults.colors(
                            thumbColor = EnhancerPurple,
                            activeTrackColor = EnhancerPurple,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("enhancer_preview_split_slider"),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Original: ${formatBytes(candidate.originalSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Zoom: ${"%.1f".format(zoomScale)}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = EnhancerPurpleLight,
                        )
                        Text(
                            text = "Enhanced: ${formatBytes(candidate.outputSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (candidate.phase == EnhancementJobPhase.AWAITING_APPROVAL &&
                        onRequestReplace != null && onKeepOriginal != null
                    ) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = onKeepOriginal,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("enhancer_preview_keep_original"),
                            ) {
                                Text(stringResource(R.string.enhancer_keep_original))
                            }
                            Button(
                                onClick = onRequestReplace,
                                colors = ButtonDefaults.buttonColors(containerColor = EnhancerPurple),
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("enhancer_preview_replace_original"),
                            ) {
                                Text(
                                    text = stringResource(R.string.enhancer_replace_original),
                                    color = Color.White,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun decodeSampledPreview(file: File, maxDimPx: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return null
    var sample = 1
    while (w / sample > maxDimPx || h / sample > maxDimPx) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    return BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
}

private fun readBoundsLabel(file: File): String {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    return if (bounds.outWidth > 0 && bounds.outHeight > 0) "${bounds.outWidth}×${bounds.outHeight}" else ""
}
