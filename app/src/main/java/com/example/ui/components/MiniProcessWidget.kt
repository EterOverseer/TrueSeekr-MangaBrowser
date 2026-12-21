package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.browser.MiniProcessWidgetState
import com.example.browser.ProcessWidgetDisplayMode

private val ProcessSuccessColor = Color(0xFF7EE2A8)
private val ProcessWarningColor = Color(0xFFFFCA61)
private val ProcessErrorColor = Color(0xFFFF8A93)
private val LauncherIconBgColor = Color(0xFFFEFEFE)

/**
 * Integrated Mini Process Widget rendered directly inside its Bottom Navigation cell.
 * Strictly stays inside its allocated slot, never widens the navigation bar, and never
 * merges unrelated jobs into a misleading progress percentage.
 */
@Composable
fun MiniProcessWidget(
    state: MiniProcessWidgetState,
    displayMode: ProcessWidgetDisplayMode = ProcessWidgetDisplayMode.STANDARD,
    animationsEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    val containerColor = when (state) {
        MiniProcessWidgetState.Idle -> Color.Transparent
        is MiniProcessWidgetState.Running -> accent.copy(alpha = 0.14f)
        is MiniProcessWidgetState.Completed -> ProcessSuccessColor.copy(alpha = 0.14f)
        is MiniProcessWidgetState.Warning -> if (state.isError) {
            ProcessErrorColor.copy(alpha = 0.14f)
        } else {
            ProcessWarningColor.copy(alpha = 0.14f)
        }
    }
    val borderStroke = when (state) {
        MiniProcessWidgetState.Idle -> null
        is MiniProcessWidgetState.Running -> BorderStroke(0.8.dp, accent.copy(alpha = 0.42f))
        is MiniProcessWidgetState.Completed -> BorderStroke(0.8.dp, ProcessSuccessColor.copy(alpha = 0.45f))
        is MiniProcessWidgetState.Warning -> BorderStroke(
            0.8.dp,
            (if (state.isError) ProcessErrorColor else ProcessWarningColor).copy(alpha = 0.45f),
        )
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = borderStroke,
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .padding(
                horizontal = 2.dp,
                vertical = if (displayMode == ProcessWidgetDisplayMode.EXPANDED) 1.dp else 2.dp,
            )
            .testTag("mini_process_widget_${displayMode.id}"),
    ) {
        when (displayMode) {
            ProcessWidgetDisplayMode.COMPACT -> CompactMiniWidgetContent(
                state = state,
                animationsEnabled = animationsEnabled,
            )
            ProcessWidgetDisplayMode.STANDARD -> StandardMiniWidgetContent(
                state = state,
                animationsEnabled = animationsEnabled,
            )
            ProcessWidgetDisplayMode.EXPANDED -> ExpandedMiniWidgetContent(
                state = state,
                animationsEnabled = animationsEnabled,
            )
        }
    }
}

@Composable
private fun CompactMiniWidgetContent(
    state: MiniProcessWidgetState,
    animationsEnabled: Boolean,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp, vertical = 5.dp),
    ) {
        when (state) {
            MiniProcessWidgetState.Idle -> Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(21.dp)
                    .testTag("pc_widget_state_idle"),
            )

            is MiniProcessWidgetState.Running -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.testTag("pc_widget_state_running"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (state.progressPercent != null) {
                        CircularProgressIndicator(
                            progress = { (state.progressPercent.coerceIn(0, 100)) / 100f },
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            strokeCap = StrokeCap.Round,
                        )
                    } else if (animationsEnabled) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(18.dp)
                                .testTag("pc_widget_indeterminate"),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                            strokeCap = StrokeCap.Round,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    if (state.activeCount > 1) {
                        MiniCountBadge(
                            count = state.activeCount,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 7.dp, y = (-5).dp),
                        )
                    }
                }
                if (state.progressPercent != null) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "${state.progressPercent}%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.testTag("pc_widget_percent"),
                    )
                }
            }

            is MiniProcessWidgetState.Completed -> Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = ProcessSuccessColor,
                modifier = Modifier
                    .size(20.dp)
                    .testTag("pc_widget_state_completed"),
            )

            is MiniProcessWidgetState.Warning -> {
                val color = if (state.isError) ProcessErrorColor else ProcessWarningColor
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier
                            .size(20.dp)
                            .testTag(if (state.isError) "pc_widget_state_error" else "pc_widget_state_warning"),
                    )
                    MiniDot(
                        color = color,
                        tag = if (state.isError) "pc_nav_badge_error" else "pc_nav_badge_warning",
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-2).dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StandardMiniWidgetContent(
    state: MiniProcessWidgetState,
    animationsEnabled: Boolean,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
    ) {
        when (state) {
            MiniProcessWidgetState.Idle -> Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(21.dp)
                    .testTag("pc_widget_state_idle"),
            )

            is MiniProcessWidgetState.Running -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_widget_state_running"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        if (state.activeCount > 1) {
                            MiniCountBadge(
                                count = state.activeCount,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 6.dp, y = (-5).dp),
                            )
                        }
                    }
                    if (state.progressPercent != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "${state.progressPercent}%",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                            modifier = Modifier.testTag("pc_widget_percent"),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                MiniProgressBar(
                    progressPercent = state.progressPercent,
                    animationsEnabled = animationsEnabled,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                )
            }

            is MiniProcessWidgetState.Completed -> {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = ProcessSuccessColor,
                    modifier = Modifier
                        .size(16.dp)
                        .testTag("pc_widget_state_completed"),
                )
                Spacer(modifier = Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { 1f },
                    color = ProcessSuccessColor,
                    trackColor = ProcessSuccessColor.copy(alpha = 0.2f),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 3.dp)
                        .height(3.dp),
                )
            }

            is MiniProcessWidgetState.Warning -> {
                val color = if (state.isError) ProcessErrorColor else ProcessWarningColor
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (state.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier
                            .size(17.dp)
                            .testTag(if (state.isError) "pc_widget_state_error" else "pc_widget_state_warning"),
                    )
                    MiniDot(
                        color = color,
                        tag = if (state.isError) "pc_nav_badge_error" else "pc_nav_badge_warning",
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-2).dp),
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(color.copy(alpha = 0.65f)),
                )
            }
        }
    }
}

@Composable
private fun ExpandedMiniWidgetContent(
    state: MiniProcessWidgetState,
    animationsEnabled: Boolean,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 3.dp, vertical = 2.dp),
    ) {
        when (state) {
            MiniProcessWidgetState.Idle -> {
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag("pc_widget_state_idle"),
                )
                Text(
                    text = stringResource(R.string.nav_action_process_center).substringBefore(" "),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            is MiniProcessWidgetState.Running -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_widget_state_running"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(11.dp),
                        )
                        if (state.activeCount > 1) {
                            MiniCountBadge(
                                count = state.activeCount,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 5.dp, y = (-4).dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = state.jobName,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pc_widget_job_name"),
                    )
                }
                Spacer(modifier = Modifier.height(1.5.dp))
                MiniProgressBar(
                    progressPercent = state.progressPercent,
                    animationsEnabled = animationsEnabled,
                    modifier = Modifier.fillMaxWidth(),
                )
                val footerText = buildString {
                    if (state.progressPercent != null) {
                        append("${state.progressPercent}%")
                    }
                    if (state.totalItems > 0) {
                        if (isNotEmpty()) append(" ")
                        append("${state.completedItems}/${state.totalItems}")
                    }
                }
                if (footerText.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(1.dp))
                    Text(
                        text = footerText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 7.5.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("pc_widget_expanded_meta"),
                    )
                }
            }

            is MiniProcessWidgetState.Completed -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pc_widget_state_completed"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = ProcessSuccessColor,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = "Done",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = ProcessSuccessColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                LinearProgressIndicator(
                    progress = { 1f },
                    color = ProcessSuccessColor,
                    trackColor = ProcessSuccessColor.copy(alpha = 0.2f),
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                )
            }

            is MiniProcessWidgetState.Warning -> {
                val color = if (state.isError) ProcessErrorColor else ProcessWarningColor
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(if (state.isError) "pc_widget_state_error" else "pc_widget_state_warning"),
                ) {
                    Icon(
                        imageVector = if (state.isError) Icons.Rounded.ErrorOutline else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = color,
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = if (state.isError) "Err" else "Warn",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(color.copy(alpha = 0.65f)),
                )
            }
        }
    }
}

@Composable
private fun MiniProgressBar(
    progressPercent: Int?,
    animationsEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    if (progressPercent != null) {
        LinearProgressIndicator(
            progress = { (progressPercent.coerceIn(0, 100)) / 100f },
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
            strokeCap = StrokeCap.Round,
            modifier = modifier
                .height(3.dp)
                .testTag("pc_widget_progress_bar"),
        )
    } else if (animationsEnabled) {
        LinearProgressIndicator(
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
            strokeCap = StrokeCap.Round,
            modifier = modifier
                .height(3.dp)
                .testTag("pc_widget_indeterminate"),
        )
    } else {
        Box(
            modifier = modifier
                .height(3.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                .testTag("pc_widget_indeterminate"),
        )
    }
}

@Composable
private fun MiniCountBadge(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val badgeText = if (count > 9) "9+" else count.toString()
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.background),
        modifier = modifier.testTag("pc_nav_badge_count"),
    ) {
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 7.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 8.sp,
            ),
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 0.5.dp),
        )
    }
}

@Composable
private fun MiniDot(
    color: Color,
    tag: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(7.dp)
            .background(MaterialTheme.colorScheme.background, CircleShape)
            .padding(1.dp)
            .background(color, CircleShape)
            .testTag(tag),
    )
}

/**
 * Renders the ACTUAL TrueSeekr Browser application icon resource (`R.drawable.trueseekr`
 * over its adaptive icon background `#FEFEFE`) for Bottom Navigation position 6 (Overflow Menu).
 */
@Composable
fun TrueSeekrAppIconNavBadge(
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = Color.Black,
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
        modifier = modifier
            .size(size)
            .testTag("trueseekr_app_icon_badge"),
    ) {
        Image(
            painter = painterResource(id = R.drawable.trueseekr),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(6.dp)),
        )
    }
}

@Composable
fun miniProcessWidgetSemanticsSuffix(state: MiniProcessWidgetState): String = when (state) {
    MiniProcessWidgetState.Idle -> ", ${stringResource(R.string.pc_widget_status_idle)}"
    is MiniProcessWidgetState.Running -> {
        val core = if (state.progressPercent != null) {
            stringResource(R.string.pc_widget_status_running, state.jobName, state.progressPercent)
        } else {
            stringResource(R.string.pc_widget_status_indeterminate, state.jobName)
        }
        val extra = if (state.activeCount > 1) {
            ", ${stringResource(R.string.pc_badge_active_multi, state.activeCount)}"
        } else {
            ""
        }
        ", $core$extra"
    }
    is MiniProcessWidgetState.Completed ->
        ", ${stringResource(R.string.pc_widget_status_completed, state.jobName)}"
    is MiniProcessWidgetState.Warning ->
        ", ${stringResource(if (state.isError) R.string.pc_widget_status_error else R.string.pc_widget_status_warning)}"
}
