package com.ephemeris.helios.ui.composables

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ephemeris.helios.data.ExposureTimerBarState
import com.ephemeris.helios.ui.theme.CardShape
import com.ephemeris.helios.ui.theme.GoogleSansFlexRounded
import com.ephemeris.helios.utils.calc.ExposureEngine
import kotlin.math.roundToInt

/**
 * Compact floating timer bar rendered directly above [TimeMachine] inside [HeliosBottomDock]
 * across all app screens whenever an exposure (Vitamin D / Sunbathing) session is active.
 */
@Composable
fun ExposureTimerBar(
    state: ExposureTimerBarState,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val timerRuntime = state.timerRuntime
    val vitaminDSession = state.vitaminDSession
    val activeSchedule = timerRuntime.activeSchedule
    val isSunbathingActive = state.isSunbathingActive
    val isRunning = state.isRunning
    val synthesizedRounded = vitaminDSession.synthesizedIu.roundToInt()
    val goalIu = state.vitaminDGoalIu
    val goalReached = vitaminDSession.hasStarted && synthesizedRounded >= goalIu

    val progressFraction = if (isSunbathingActive && activeSchedule != null) {
        if (timerRuntime.isCompleted) {
            1f
        } else {
            val activeIdx = timerRuntime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)
            val duration = activeSchedule.segments[activeIdx].durationSeconds
            if (duration > 0) {
                (1f - timerRuntime.remainingSeconds.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
        }
    } else {
        (vitaminDSession.synthesizedIu / goalIu.coerceAtLeast(1).toDouble()).toFloat().coerceIn(0f, 1f)
    }

    val activeSeg = if (isSunbathingActive && activeSchedule != null && !timerRuntime.isCompleted) {
        activeSchedule.segments[timerRuntime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)]
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
        ),
        tonalElevation = 0.dp,
        shadowElevation = 6.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Compact status column
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    if (isSunbathingActive && activeSchedule != null) {
                        val positionCount = activeSchedule.segments.count { !it.isBreak }
                        if (timerRuntime.isCompleted) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = "All $positionCount positions done",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = "${ExposureEngine.formatIu(synthesizedRounded)} / ${ExposureEngine.formatIu(goalIu)} · ${ExposureEngine.formatTimerClock(vitaminDSession.elapsedSeconds)}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            val activeIdx = timerRuntime.activeSegmentIndex.coerceIn(0, activeSchedule.segments.lastIndex)
                            val seg = activeSchedule.segments[activeIdx]
                            val nextExposurePos = activeSchedule.segments
                                .drop(activeIdx + 1)
                                .firstOrNull { !it.isBreak && it.position != null }
                                ?.position
                            val stepTitle = if (seg.isBreak) {
                                "${activeIdx + 1}/${activeSchedule.segments.size} Shade Break"
                            } else {
                                "${activeIdx + 1}/${activeSchedule.segments.size} ${seg.position!!.shortLabelFor(state.alignment)}"
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = ExposureEngine.formatTimerClock(timerRuntime.remainingSeconds),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = GoogleSansFlexRounded,
                                        fontWeight = FontWeight.Black,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    text = stepTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (seg.isBreak) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val subText = buildString {
                                append(ExposureEngine.formatIu(synthesizedRounded))
                                append(" / ")
                                append(ExposureEngine.formatIu(goalIu))
                                if (!isRunning) {
                                    append(" · Paused")
                                } else if (seg.isBreak && nextExposurePos != null) {
                                    append(" · Next: ")
                                    append(nextExposurePos.shortLabelFor(state.alignment))
                                }
                            }
                            Text(
                                text = subText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = ExposureEngine.formatTimerClock(vitaminDSession.elapsedSeconds),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Black,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Text(
                                text = ExposureEngine.formatIu(synthesizedRounded),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = GoogleSansFlexRounded,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                            )
                        }
                        val subText = buildString {
                            append(if (goalReached) "Daily goal reached" else "of ${ExposureEngine.formatIu(goalIu)}")
                            if (!isRunning) append(" · Paused")
                        }
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = GoogleSansFlexRounded,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (goalReached) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Compact action buttons
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = onTogglePlayPause,
                        shape = CircleShape,
                        colors = if (isRunning) {
                            IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        } else {
                            IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        },
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = when {
                                isRunning -> "Pause exposure"
                                isSunbathingActive && timerRuntime.isCompleted -> "Restart exposure"
                                else -> "Resume exposure"
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (isSunbathingActive && activeSchedule != null && !timerRuntime.isCompleted && activeSchedule.segments.size > 1) {
                        FilledTonalIconButton(
                            onClick = onSkipNext,
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Skip to next position",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    FilledTonalIconButton(
                        onClick = onReset,
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "Reset exposure timer",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Hairline progress indicator flush at bottom edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(
                            if (activeSeg?.isBreak == true) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        ),
                )
            }
        }
    }
}
