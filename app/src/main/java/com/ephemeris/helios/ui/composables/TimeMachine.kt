package com.ephemeris.helios.ui.composables

import android.graphics.Bitmap
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedToggleButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.ephemeris.helios.R
import com.ephemeris.helios.ui.theme.ColorSchemeVariant
import com.ephemeris.helios.ui.theme.MaterialColors
import com.ephemeris.helios.ui.theme.rememberSeedColorScheme
import com.ephemeris.helios.utils.LightPhasePreferences
import com.ephemeris.helios.utils.LocalIs24HourFormat
import com.ephemeris.helios.utils.TimeMachineFilter
import com.ephemeris.helios.utils.calc.SolarEphemeris
import com.ephemeris.helios.utils.location.Coordinates
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TimeMachine(
    time: ZonedDateTime,
    coordinates: Coordinates?,  // Nullable in case location hasn't loaded yet
    isAutoUpdate: Boolean,
    onTimeChange: (ZonedDateTime) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onResetToNow: () -> Unit = { onAutoUpdateChange(true) },
    lightPhasePreferences: LightPhasePreferences = LightPhasePreferences(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val is24Hour = LocalIs24HourFormat.current
    val dayOfWeekFormatter = remember(locale) { DateTimeFormatter.ofPattern("EEE", locale) }
    val dateFormatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val timeFormatter = remember(is24Hour, locale) {
        DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale)
    }
    val hourTickFormatter = remember(is24Hour, locale) {
        DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale)
    }
    val dayTickFormatter = remember(is24Hour, locale) {
        DateTimeFormatter.ofPattern(if (is24Hour) "HH" else "h a", locale)
    }
    val monthTickFormatter = remember(locale) { DateTimeFormatter.ofPattern("MMM", locale) }
    val yearTickFormatter = remember(locale) { DateTimeFormatter.ofPattern("yyyy", locale) }
    val shortDateFormatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale) }

    val dayOfWeek = time.format(dayOfWeekFormatter)
    val datePart = time.format(dateFormatter)
    val timePart = time.format(timeFormatter)
    val dateString = "$dayOfWeek $datePart".replace(",", "").uppercase()
    val timeString = timePart.replace(",", "").uppercase()
    var selectedFilterType by remember { mutableStateOf<TimeMachineFilter>(TimeMachineFilter.Day) }

    // Picker states
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    // Track active fling animation so Reset / Tap / Drag / Filter switch cancels it immediately
    var flingJob by remember { mutableStateOf<Job?>(null) }

    val textMeasurer = rememberTextMeasurer(cacheSize = 96)
    val latestTime by rememberUpdatedState(time)

    val isDark = isSystemInDarkTheme()

    // Date Picker Dialog
    DatePicker(
        time = time,
        showDatePicker = showDatePicker,
        onShowDatePickerChange = { showDatePicker = it },
        onAutoUpdateChange = onAutoUpdateChange,
        onTimeChange = onTimeChange
    )

    // Time Picker Dialog
    TimePicker(
        time = time,
        showTimePicker = showTimePicker,
        onShowTimePickerChange = { showTimePicker = it },
        onAutoUpdateChange = onAutoUpdateChange,
        onTimeChange = onTimeChange,
        context = context
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Date / Time / H-D-Y header row
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .height(42.dp),
        ) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                TextButton(
                    onClick = {
                        flingJob?.cancel()
                        flingJob = null
                        showDatePicker = true
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = dateString,
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.5.sp,
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            TextButton(
                onClick = {
                    flingJob?.cancel()
                    flingJob = null
                    showTimePicker = true
                },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    text = timeString,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LiveOrResetControl(
                    isAutoUpdate = isAutoUpdate,
                    isDark = isDark,
                    color = MaterialTheme.colorScheme.primary,
                    onResetToNow = {
                        flingJob?.cancel()
                        flingJob = null
                        onResetToNow()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp),
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TimeMachineFilter.entries.forEachIndexed { index, filter ->
                        OutlinedToggleButton(
                            checked = filter == selectedFilterType,
                            onCheckedChange = {
                                flingJob?.cancel()
                                flingJob = null
                                selectedFilterType = filter
                            },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                TimeMachineFilter.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            border = ButtonDefaults.outlinedButtonBorder(),
                            colors = ToggleButtonDefaults.colors(
                                checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(28.dp),
                        ) {
                            Text(
                                text = stringResource(id = filter.label),
                                textAlign = TextAlign.Center,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }

        // Rounded TimeMachine slider with notched top/bottom center triangles whose angled
        // edges follow the outer border while their interior & base blend into the dock surface.
        val sliderBorderColor = MaterialTheme.colorScheme.outlineVariant

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .padding(bottom = 2.dp)
                .height(58.dp),
        ) {
            val sliderBackground = MaterialTheme.colorScheme.surfaceContainerHighest
            val primary = MaterialTheme.colorScheme.primary

            // Uniform label color across all H/D/Y slider modes with a dark glyph outline
            // drawn behind each character so labels stay sharp over bright yellow midday phases
            // while remaining clean over dark night/twilight phases. Ticks match sliderBorderColor.
            val tickScheme = rememberSeedColorScheme(
                seedColor = MaterialColors.Gray50,
                isDark = isDark,
                variant = ColorSchemeVariant.NEUTRAL,
                harmonizeWith = primary,
            )
            val tickLabelColor = if (isDark) tickScheme.onSurface else tickScheme.surfaceBright
            val labelOutlineColor = Color.Black.copy(alpha = 0.78f)
            val baseTickStyle = MaterialTheme.typography.labelSmall
            val labelStyle = remember(tickLabelColor, baseTickStyle) {
                baseTickStyle.copy(
                    color = tickLabelColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            val boldLabelStyle = remember(labelStyle) {
                labelStyle.copy(fontWeight = FontWeight.Bold)
            }

            val scope = rememberCoroutineScope()
            val haptic = LocalHapticFeedback.current
            val decay = rememberSplineBasedDecay<Float>()

            var canvasWidth by remember { mutableFloatStateOf(1f) }
            var timeAtDragStart by remember { mutableStateOf(latestTime) }
            var accumulatedDrag by remember { mutableFloatStateOf(0f) }
            val currentFilter by rememberUpdatedState(selectedFilterType)
            val yearRibbonCache = remember { YearRibbonCache() }
            val notchedBorderPath = remember { Path() }

            val draggableState = rememberDraggableState { dragAmount ->
                accumulatedDrag += dragAmount

                if (currentFilter == TimeMachineFilter.Day) {
                    // Continuous Drag (Day)
                    val pixelsPerMinute = canvasWidth / (24f * 60f)
                    val minutesToMove = (-accumulatedDrag / pixelsPerMinute).toInt()

                    if (minutesToMove != 0) {
                        val newTime = timeAtDragStart.plusMinutes(minutesToMove.toLong())
                        onTimeChange(newTime)

                        // Light haptic only when crossing into a new hour so we don't buzz constantly
                        if (newTime.hour != timeAtDragStart.hour) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }

                        timeAtDragStart = newTime
                        accumulatedDrag += (minutesToMove * pixelsPerMinute)
                    }
                } else {
                    // Discrete Drag (Hour / Year)
                    val pixelsPerStep = when (currentFilter) {
                        TimeMachineFilter.Hour -> canvasWidth / 60f
                        TimeMachineFilter.Year -> canvasWidth / 365f
                        else -> 1f
                    }

                    val stepsToMove = (-accumulatedDrag / pixelsPerStep).toInt()

                    if (stepsToMove != 0) {
                        val newTime = when (currentFilter) {
                            TimeMachineFilter.Hour -> timeAtDragStart.plusMinutes(stepsToMove.toLong())
                            TimeMachineFilter.Year -> timeAtDragStart.plusDays(stepsToMove.toLong())
                            else -> timeAtDragStart
                        }
                        onTimeChange(newTime)

                        // Light haptic on every distinct step
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                        timeAtDragStart = newTime
                        accumulatedDrag += (stepsToMove * pixelsPerStep)
                    }
                }
            }

            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .clipToBounds()
                    .onSizeChanged { canvasWidth = it.width.toFloat() } // Capture width for the drag math
                    // 1. Tap Gestures (Left/Right discrete stepping with Safety Buffer)
                    .pointerInput(selectedFilterType) {
                        detectTapGestures(
                            onTap = { offset ->
                                val center = size.width / 2f
                                // Calculate the physical width of the triangle dead zone
                                val triHeight = 8.dp.toPx()
                                val triBaseHalf = triHeight * 2f // Base is 4x height, so half is 2x

                                // Safety Buffer: If the tap is within the center indicator rectangle, do nothing
                                if (offset.x >= center - triBaseHalf && offset.x <= center + triBaseHalf) {
                                    return@detectTapGestures
                                }

                                flingJob?.cancel()
                                flingJob = null
                                onAutoUpdateChange(false)   // Pause live updating on interaction

                                // Check if the tap was on the left half or right half
                                val isLeftHalf = offset.x < center
                                val stepMultiplier = if (isLeftHalf) -1L else 1L

                                // Apply discrete 1-unit step snapped to whole minutes so ticks stay aligned
                                val baseTime = latestTime.truncatedTo(ChronoUnit.MINUTES)
                                val newTime = when (selectedFilterType) {
                                    TimeMachineFilter.Hour -> baseTime.plusMinutes(stepMultiplier)
                                    TimeMachineFilter.Day -> baseTime.plusHours(stepMultiplier)
                                    TimeMachineFilter.Year -> baseTime.plusDays(stepMultiplier)
                                }
                                onTimeChange(newTime)

                                // Haptic on successful tap
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        )
                    }
                    // 2. Draggable & Fling Gestures
                    .draggable(
                        state = draggableState,
                        orientation = Orientation.Horizontal,
                        onDragStarted = {
                            flingJob?.cancel()
                            flingJob = null
                            onAutoUpdateChange(false)
                            timeAtDragStart = latestTime.truncatedTo(ChronoUnit.MINUTES)
                            accumulatedDrag = 0f
                        },
                        onDragStopped = { velocity ->
                            // Physics-based fling deceleration (tracked so Reset cancels it instantly)
                            flingJob?.cancel()
                            flingJob = scope.launch {
                                draggableState.drag { // suspends until the decay animation finishes
                                    var lastValue = 0f
                                    AnimationState(initialValue = 0f, initialVelocity = velocity)
                                        .animateDecay(decay) {
                                            val delta = value - lastValue
                                            lastValue = value
                                            dragBy(delta) // Feeds the animation delta back into rememberDraggableState
                                        }
                                }
                            }
                        }
                    )
            ) {
                val w = size.width
                val h = size.height
                val center = w / 2f
                val strokePx = 1.dp.toPx()
                val halfStroke = strokePx / 2f
                val radiusPx = (16.dp.toPx() - halfStroke).coerceAtLeast(0f)
                val triHeight = 8.dp.toPx()
                val triBaseHalf = (triHeight * 2f).coerceAtMost((w / 2f - halfStroke - radiusPx).coerceAtLeast(0f))

                // Build a single continuous rounded-rect outline with top and bottom center V-notches.
                // Clipping the slider content to this path keeps the triangle interiors and horizontal
                // bases transparent so they blend seamlessly into the dock background.
                notchedBorderPath.reset()
                notchedBorderPath.apply {
                    moveTo(halfStroke + radiusPx, halfStroke)
                    lineTo(center - triBaseHalf, halfStroke)
                    lineTo(center, halfStroke + triHeight)
                    lineTo(center + triBaseHalf, halfStroke)
                    lineTo(w - halfStroke - radiusPx, halfStroke)
                    arcTo(
                        rect = Rect(
                            left = w - halfStroke - 2f * radiusPx,
                            top = halfStroke,
                            right = w - halfStroke,
                            bottom = halfStroke + 2f * radiusPx,
                        ),
                        startAngleDegrees = -90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    lineTo(w - halfStroke, h - halfStroke - radiusPx)
                    arcTo(
                        rect = Rect(
                            left = w - halfStroke - 2f * radiusPx,
                            top = h - halfStroke - 2f * radiusPx,
                            right = w - halfStroke,
                            bottom = h - halfStroke,
                        ),
                        startAngleDegrees = 0f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    lineTo(center + triBaseHalf, h - halfStroke)
                    lineTo(center, h - halfStroke - triHeight)
                    lineTo(center - triBaseHalf, h - halfStroke)
                    lineTo(halfStroke + radiusPx, h - halfStroke)
                    arcTo(
                        rect = Rect(
                            left = halfStroke,
                            top = h - halfStroke - 2f * radiusPx,
                            right = halfStroke + 2f * radiusPx,
                            bottom = h - halfStroke,
                        ),
                        startAngleDegrees = 90f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    lineTo(halfStroke, halfStroke + radiusPx)
                    arcTo(
                        rect = Rect(
                            left = halfStroke,
                            top = halfStroke,
                            right = halfStroke + 2f * radiusPx,
                            bottom = halfStroke + 2f * radiusPx,
                        ),
                        startAngleDegrees = 180f,
                        sweepAngleDegrees = 90f,
                        forceMoveTo = false,
                    )
                    close()
                }

                // 3. Determine the visible time range on the canvas
                val millisPerPixel = when (selectedFilterType) {
                    TimeMachineFilter.Hour -> Duration.ofHours(1).toMillis().toFloat() / w
                    TimeMachineFilter.Day -> Duration.ofHours(24).toMillis().toFloat() / w
                    TimeMachineFilter.Year -> Duration.ofDays(365).toMillis().toFloat() / w
                }

                // We can use the raw 'time' parameter here (not latestTime) so the UI redraws correctly
                // on recomposition when the ViewModel pushes the new state down
                val halfWidthMillis = (center * millisPerPixel).toLong()
                val startTime = time.minus(halfWidthMillis, ChronoUnit.MILLIS)
                val endTime = time.plus(halfWidthMillis, ChronoUnit.MILLIS)

                clipPath(notchedBorderPath) {
                    // Draw Background Gradient
                    if (coordinates != null) {
                        if (selectedFilterType == TimeMachineFilter.Year) {
                            // Centered 2D Daylight Ribbon: each vertical column is a compressed
                            // 24-hour solar profile (midnight at top & bottom, solar noon at center).
                            val startEpoch = startTime.toInstant().toEpochMilli()
                            val endEpoch = endTime.toInstant().toEpochMilli()
                            val stepMillis = YearRibbonCache.STEP_MILLIS
                            val anchorStartMillis = Math.floorDiv(startEpoch, stepMillis) * stepMillis
                            val anchorEndMillis = Math.floorDiv(endEpoch, stepMillis) * stepMillis + stepMillis
                            val cols = (((anchorEndMillis - anchorStartMillis) / stepMillis).toInt() + 1).coerceAtLeast(2)

                            val ribbonBitmap = yearRibbonCache.getOrBuild(
                                anchorStartMillis = anchorStartMillis,
                                cols = cols,
                                latitudeDeg = coordinates.latitude,
                                horizonAlt = coordinates.sunApparentHorizonAlt,
                                prefs = lightPhasePreferences,
                            )

                            val colWidthPx = stepMillis.toFloat() / millisPerPixel
                            val x0 = (anchorStartMillis - startEpoch).toFloat() / millisPerPixel
                            val dstLeft = x0 - colWidthPx * 0.5f
                            val dstWidthPx = ceil(cols * colWidthPx).toInt().coerceAtLeast(1)
                            val dstHeightPx = ceil(h).toInt().coerceAtLeast(1)

                            clipRect {
                                translate(left = dstLeft) {
                                    drawImage(
                                        image = ribbonBitmap,
                                        dstOffset = IntOffset.Zero,
                                        dstSize = IntSize(dstWidthPx, dstHeightPx),
                                        filterQuality = FilterQuality.Medium,
                                    )
                                }
                            }
                        } else {
                            // Determine the step size based on zoom level to ensure smooth gradients
                            // Hour mode: 2 min (~30 stops). Day mode: 15 min (~96 stops).
                            val stepMillis = when (selectedFilterType) {
                                TimeMachineFilter.Hour -> Duration.ofMinutes(2).toMillis()
                                else -> Duration.ofMinutes(15).toMillis()
                            }
                            val stops = mutableListOf<Pair<Float, Color>>()

                            // 1. Calculate a "rounded" absolute start time.
                            // This is the magic that stops the jitter. By snapping to an absolute interval,
                            // the color anchors are physically glued to the timeline and move with your finger.
                            val anchorStartMillis = (startTime.toInstant().toEpochMilli() / stepMillis) * stepMillis
                            var currentAnchor = Instant.ofEpochMilli(anchorStartMillis).atZone(time.zone)

                            // Expand bounds slightly to ensure the gradient paints past the visible edges
                            val stopTime = endTime.plus(stepMillis, ChronoUnit.MILLIS)

                            while (!currentAnchor.isAfter(stopTime)) {
                                // Calculate where this specific absolute time falls on the physical screen (0.0 to 1.0)
                                val offsetMillis = Duration.between(startTime, currentAnchor).toMillis()
                                val fraction = offsetMillis.toFloat() / (halfWidthMillis * 2)

                                // Calculate the exact solar altitude at this specific time anchor
                                val altitude = SolarEphemeris.calculatePosition(currentAnchor, coordinates).altitude
                                val color = SolarColorMap.getColorForAltitude(
                                    altitude = altitude,
                                    horizonAlt = coordinates.sunApparentHorizonAlt,
                                    prefs = lightPhasePreferences,
                                )

                                // Compose brushes require strictly ascending fractions
                                if (stops.isEmpty() || fraction > stops.last().first) {
                                    stops.add(fraction to color)
                                }

                                currentAnchor = currentAnchor.plus(stepMillis, ChronoUnit.MILLIS)
                            }

                            // Safety check: A gradient needs at least 2 stops to render without crashing
                            if (stops.size >= 2) {
                                drawRect(
                                    brush = Brush.horizontalGradient(colorStops = stops.toTypedArray()),
                                    size = size
                                )
                            }
                        }
                    } else {
                        // Fallback if coordinates aren't loaded yet
                        drawRect(color = sliderBackground, size = size)
                    }

                    // 4. Draw tick marks (matching slider border color) and uniform outlined labels
                    val minorTickLen = 4.dp.toPx()
                    val majorTickLen = 8.dp.toPx()
                    val labelOutlineStroke = Stroke(
                        width = 2.2.dp.toPx(),
                        join = StrokeJoin.Round,
                    )

                    fun drawOutlinedLabel(
                        text: String,
                        xCenter: Float,
                        top: Float? = null,
                        bold: Boolean = false,
                    ): Int {
                        val style = if (bold) boldLabelStyle else labelStyle
                        val textResult = textMeasurer.measure(text, style)
                        val y = top ?: ((h - textResult.size.height) / 2f)
                        val topLeft = Offset(xCenter - (textResult.size.width / 2f), y)
                        drawText(
                            textLayoutResult = textResult,
                            color = labelOutlineColor,
                            topLeft = topLeft,
                            drawStyle = labelOutlineStroke,
                        )
                        drawText(
                            textLayoutResult = textResult,
                            color = tickLabelColor,
                            topLeft = topLeft,
                            drawStyle = Fill,
                        )
                        return textResult.size.height
                    }

                    when (selectedFilterType) {
                        TimeMachineFilter.Hour -> {
                            var currentTick = startTime.truncatedTo(ChronoUnit.MINUTES)
                            while (!currentTick.isAfter(endTime)) {
                                val offsetMillis = Duration.between(time, currentTick).toMillis()
                                val x = center + (offsetMillis / millisPerPixel)
                                val isMajor = currentTick.minute % 10 == 0

                                // Draw Top and Bottom ticks inside the 1.dp border
                                val tickLen = if (isMajor) majorTickLen else minorTickLen
                                drawLine(
                                    sliderBorderColor,
                                    Offset(x, strokePx),
                                    Offset(x, strokePx + tickLen),
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawLine(
                                    sliderBorderColor,
                                    Offset(x, h - strokePx),
                                    Offset(x, h - strokePx - tickLen),
                                    strokeWidth = 1.dp.toPx()
                                )

                                if (isMajor) {
                                    val labelTop = strokePx + tickLen + 2.dp.toPx()
                                    val timeHeight = drawOutlinedLabel(
                                        text = currentTick.format(hourTickFormatter),
                                        xCenter = x,
                                        top = labelTop,
                                    )

                                    // Date on midnight
                                    if (currentTick.hour == 0 && currentTick.minute == 0) {
                                        drawOutlinedLabel(
                                            text = currentTick.format(shortDateFormatter),
                                            xCenter = x,
                                            top = labelTop + timeHeight,
                                        )
                                    }
                                }
                                currentTick = currentTick.plusMinutes(1)
                            }
                        }

                        TimeMachineFilter.Day -> {
                            var currentTick = startTime.truncatedTo(ChronoUnit.HOURS)
                            while (!currentTick.isAfter(endTime)) {
                                val offsetMillis = Duration.between(time, currentTick).toMillis()
                                val x = center + (offsetMillis / millisPerPixel)

                                drawLine(sliderBorderColor, Offset(x, strokePx), Offset(x, strokePx + majorTickLen), strokeWidth = 1.dp.toPx())
                                drawLine(sliderBorderColor, Offset(x, h - strokePx), Offset(x, h - strokePx - majorTickLen), strokeWidth = 1.dp.toPx())

                                val labelInterval = if (is24Hour) 2 else 3
                                if (currentTick.hour % labelInterval == 0) {
                                    drawOutlinedLabel(
                                        text = currentTick.format(dayTickFormatter),
                                        xCenter = x,
                                    )
                                }
                                currentTick = currentTick.plusHours(1)
                            }
                        }

                        TimeMachineFilter.Year -> {
                            val monthTop = strokePx + majorTickLen + 2.dp.toPx()
                            var currentTick = startTime.withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS)
                            while (!currentTick.isAfter(endTime)) {
                                val offsetMillis = Duration.between(time, currentTick).toMillis()
                                val x = center + (offsetMillis / millisPerPixel)

                                drawLine(
                                    sliderBorderColor,
                                    Offset(x, strokePx),
                                    Offset(x, strokePx + majorTickLen),
                                    strokeWidth = 1.dp.toPx()
                                )
                                drawLine(
                                    sliderBorderColor,
                                    Offset(x, h - strokePx),
                                    Offset(x, h - strokePx - majorTickLen),
                                    strokeWidth = 1.dp.toPx()
                                )

                                val monthHeight = drawOutlinedLabel(
                                    text = currentTick.format(monthTickFormatter).uppercase(),
                                    xCenter = x,
                                    top = monthTop,
                                )

                                if (currentTick.monthValue == 1) {
                                    drawOutlinedLabel(
                                        text = currentTick.format(yearTickFormatter),
                                        xCenter = x,
                                        top = monthTop + monthHeight,
                                        bold = true,
                                    )
                                }
                                currentTick = currentTick.plusMonths(1)
                            }
                        }
                    }
                }

                // 5. Stroke the continuous rounded border + notched triangle edges
                drawPath(
                    path = notchedBorderPath,
                    color = sliderBorderColor,
                    style = Stroke(width = strokePx, join = StrokeJoin.Miter),
                )
            }
        }
    }
}

/**
 * Occupies the flexible slot between the centered Time button and the H/D/Y toggle group.
 * - In real-time mode ([isAutoUpdate] == true): renders a pulsing live dot right next to the
 *   Time button (outside the button).
 * - In time-machine mode ([isAutoUpdate] == false): smoothly morphs and glides that indicator
 *   into a tonal circular Reset-to-Now button with border anchored at a fixed 12.dp to the left
 *   of H (so Time length changes like 9:59 AM -> 10:00 AM never cause horizontal wobble).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LiveOrResetControl(
    isAutoUpdate: Boolean,
    isDark: Boolean,
    color: Color,
    onResetToNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val morphProgress by animateFloatAsState(
        targetValue = if (isAutoUpdate) 0f else 1f,
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "liveToResetMorph",
    )
    val t = morphProgress.coerceIn(0f, 1f)

    Layout(
        modifier = modifier,
        content = {
            val slotSize = lerp(18.dp, 28.dp, t)
            Box(
                modifier = Modifier.size(slotSize),
                contentAlignment = Alignment.Center,
            ) {
                if (t < 0.98f) {
                    LivePulsingDot(
                        color = color,
                        isDark = isDark,
                        morphOutFraction = t,
                        isPulsing = isAutoUpdate,
                        modifier = Modifier.matchParentSize(),
                    )
                }

                if (t > 0.02f) {
                    val buttonAlpha = ((t - 0.1f) / 0.55f).coerceIn(0f, 1f)
                    val buttonScale = 0.35f + 0.65f * t
                    val iconRotation = -55f * (1f - t)
                    OutlinedIconButton(
                        onClick = {
                            if (!isAutoUpdate) {
                                onResetToNow()
                            }
                        },
                        modifier = Modifier
                            .requiredSize(28.dp)
                            .graphicsLayer {
                                scaleX = buttonScale
                                scaleY = buttonScale
                                alpha = buttonAlpha
                            },
                        colors = IconButtonDefaults.outlinedIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = color,
                        ),
                        border = IconButtonDefaults.outlinedIconButtonVibrantBorder(true),
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_history),
                            contentDescription = "Restore Auto Time Update",
                            tint = color,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer {
                                    rotationZ = iconRotation
                                },
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val placeable = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.maxWidth
        val height = constraints.maxHeight

        // Anchor Reset at a fixed distance from the H/D/Y group on the right so variable
        // Time widths (e.g. 9:59 AM vs 10:00 AM) never shift the Reset button horizontally.
        val resetGapFromHPx = 12.dp.roundToPx()
        val resetX = (width - placeable.width - resetGapFromHPx).coerceAtLeast(0)
        val x = (resetX * t).roundToInt()
        val y = (height - placeable.height) / 2

        layout(width, height) {
            placeable.placeRelative(x, y)
        }
    }
}

@Composable
private fun LivePulsingDot(
    color: Color,
    isDark: Boolean,
    morphOutFraction: Float,
    isPulsing: Boolean,
    modifier: Modifier = Modifier,
) {
    val dotVisibility = (1f - morphOutFraction * 1.9f).coerceIn(0f, 1f)
    val haloVisibility = (1f - morphOutFraction * 3.5f).coerceIn(0f, 1f)

    // Keep the infinite transition active only while live and read its State inside Canvas
    // so pulse frames only invalidate the draw phase (no recomposition of parent composables).
    val pulseFractionState = if (isPulsing) {
        val infiniteTransition = rememberInfiniteTransition(label = "liveDotPulse")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "livePulseProgress",
        )
    } else {
        null
    }

    Canvas(modifier = modifier) {
        val baseRadius = 3.75.dp.toPx()
        val maxHaloRadius = 8.5.dp.toPx()

        if (haloVisibility > 0f && pulseFractionState != null) {
            val p = pulseFractionState.value
            val haloRadius = baseRadius + (maxHaloRadius - baseRadius) * p
            // Quadratic ease-out fade keeps the halo luminous longer before softening out,
            // paired with a crisp outer pulse ring so dark mode reads just as clearly as light.
            val fade = (1f - p * p) * haloVisibility
            val fillAlpha = (if (isDark) 0.55f else 0.42f) * fade
            val ringAlpha = (if (isDark) 0.85f else 0.55f) * fade
            drawCircle(
                color = color.copy(alpha = fillAlpha),
                radius = haloRadius,
            )
            drawCircle(
                color = color.copy(alpha = ringAlpha),
                radius = haloRadius,
                style = Stroke(width = 1.25.dp.toPx()),
            )
        }

        if (dotVisibility > 0f) {
            val coreScale = 1f + 0.55f * morphOutFraction
            drawCircle(
                color = color.copy(alpha = dotVisibility),
                radius = baseRadius * coreScale,
            )
        }
    }
}

object SolarColorMap {
    // Atmospheric baseline constants
    private const val NIGHT = -18.0
    private const val ASTRO = -12.0
    private const val PEAK_ASTRO = (ASTRO + NIGHT) / 2
    private const val NAUTICAL = -6.0
    private const val PEAK_NAUTICAL = (NAUTICAL + ASTRO) / 2
    private const val BLUE_HOUR_LOWER = -6.50
    private const val BLUE_HOUR_UPPER = -3.50
    private const val PEAK_BLUE = (BLUE_HOUR_LOWER + BLUE_HOUR_UPPER) / 2
    private const val PINK_HOUR_LOWER = -3.50
    private const val PINK_HOUR_UPPER = -0.833
    private const val PEAK_PINK = (PINK_HOUR_LOWER + PINK_HOUR_UPPER) / 2
    private const val ALPENGLOW_LOWER = -2.50
    private const val ALPENGLOW_UPPER = 2.50
    private const val PEAK_ALPENGLOW = -1.00    // Indirect red light hitting peaks just before sunrise
//    private const val PEAK_ALPENGLOW = (ALPENGLOW_LOWER + ALPENGLOW_UPPER) / 2

    private const val SUNRISE_SET = -0.833
    private const val GOLDEN_HOUR_LOWER = -0.833
    private const val GOLDEN_HOUR_UPPER = 10.50
    private const val PEAK_GOLDEN = (GOLDEN_HOUR_LOWER + GOLDEN_HOUR_UPPER) / 2
    private const val DAYLIGHT = 10.50
    private const val MIDDAY = 90.0

    private const val LUT_SCALE = 10.0 // 0.1° resolution across -18°..+90°
    private const val LUT_SIZE = 1081

    private var cachedHorizonAlt: Double = Double.NaN
    private var cachedPrefs: LightPhasePreferences? = null
    private var cachedAlts: DoubleArray = DoubleArray(0)
    private var cachedColors: Array<Color> = emptyArray()
    private var cachedArgbLut: IntArray = IntArray(0)

    private fun ensureNodesCached(
        horizonAlt: Double,
        prefs: LightPhasePreferences = LightPhasePreferences(),
    ) {
        val effectivePrefs = prefs.copy(apparentHorizonAlt = horizonAlt)
        if (horizonAlt == cachedHorizonAlt && effectivePrefs == cachedPrefs && cachedAlts.isNotEmpty()) return

        val blueStart = effectivePrefs.blueHourRange.start
        val blueEnd = effectivePrefs.blueHourRange.endInclusive
        val pinkStart = effectivePrefs.pinkHourRange.start
        val pinkEnd = effectivePrefs.pinkHourRange.endInclusive
        val goldenStart = effectivePrefs.goldenHourRange.start
        val goldenEnd = effectivePrefs.goldenHourRange.endInclusive

        val nodes = ArrayList<Pair<Double, Color>>(9)
        nodes.add(NIGHT to MaterialColors.Gray900)
        nodes.add(ASTRO to MaterialColors.BlueGray900)
        nodes.add(PEAK_NAUTICAL to MaterialColors.BlueGray800)

        if (blueStart < blueEnd) {
            nodes.add((blueStart + blueEnd) / 2.0 to MaterialColors.Blue700)
        }

        if (pinkStart < pinkEnd) {
            nodes.add((pinkStart + pinkEnd) / 2.0 to MaterialColors.Pink500)
        } else {
            val alpenglowAlt = horizonAlt - 0.5
            if (nodes.isNotEmpty() && alpenglowAlt > nodes.last().first) {
                nodes.add(alpenglowAlt to MaterialColors.Pink500)
            }
        }

        nodes.add(horizonAlt to MaterialColors.Red700)

        if (goldenStart < goldenEnd) {
            nodes.add((goldenStart + goldenEnd) / 2.0 to MaterialColors.Amber700)
        }

        nodes.add(goldenEnd to MaterialColors.Yellow700)
        nodes.add(MIDDAY to MaterialColors.Yellow400)
        nodes.sortBy { it.first }

        cachedAlts = DoubleArray(nodes.size) { nodes[it].first }
        cachedColors = Array(nodes.size) { nodes[it].second }
        cachedHorizonAlt = horizonAlt
        cachedPrefs = effectivePrefs
        cachedArgbLut = IntArray(LUT_SIZE) { i ->
            val alt = NIGHT + (i / LUT_SCALE)
            sampleColorFromCachedNodes(alt).toArgb()
        }
    }

    private fun sampleColorFromCachedNodes(altitude: Double): Color {
        val alt = altitude.coerceIn(NIGHT, MIDDAY)
        val alts = cachedAlts
        val colors = cachedColors

        for (i in 0 until alts.size - 1) {
            val lowerAlt = alts[i]
            val upperAlt = alts[i + 1]
            if (alt in lowerAlt..upperAlt) {
                return calculateLerp(alt, lowerAlt, upperAlt, colors[i], colors[i + 1])
            }
        }

        if (alt <= alts[0]) return colors[0]
        return colors[colors.lastIndex]
    }

    fun getColorForAltitude(
        altitude: Double,
        horizonAlt: Double,
        prefs: LightPhasePreferences = LightPhasePreferences(),
    ): Color {
        ensureNodesCached(horizonAlt, prefs)
        return sampleColorFromCachedNodes(altitude)
    }

    fun getArgbLut(
        horizonAlt: Double,
        prefs: LightPhasePreferences = LightPhasePreferences(),
    ): IntArray {
        ensureNodesCached(horizonAlt, prefs)
        return cachedArgbLut
    }

    fun lookupArgb(lut: IntArray, altitudeDeg: Double): Int {
        val idx = ((altitudeDeg - NIGHT) * LUT_SCALE + 0.5).toInt().coerceIn(0, LUT_SIZE - 1)
        return lut[idx]
    }

    private fun calculateLerp(
        currentAlt: Double,
        lowerAlt: Double,
        upperAlt: Double,
        lowerColor: Color,
        upperColor: Color
    ): Color {
        // Prevent Division by Zero if bounds are exactly identical
        if (upperAlt <= lowerAlt) return upperColor
        val fraction = ((currentAlt - lowerAlt) / (upperAlt - lowerAlt)).toFloat().coerceIn(0f, 1f)
        return lerp(lowerColor, upperColor, fraction)
    }
}

/**
 * Caches the 2D Year Daylight Ribbon bitmap (3-day columns × 65 symmetric diurnal rows).
 * Recomputes only when the 3-day anchor shifts or observer latitude/horizon changes,
 * letting smooth day-by-day scrubbing glide at 0ms recompute cost on 2 of every 3 days.
 */
private class YearRibbonCache {
    private var cachedAnchorStartMillis: Long = Long.MIN_VALUE
    private var cachedCols: Int = 0
    private var cachedLat: Double = Double.NaN
    private var cachedHorizonAlt: Double = Double.NaN
    private var cachedPrefs: LightPhasePreferences? = null
    private var pixels: IntArray = IntArray(0)
    private var cachedImage: ImageBitmap? = null

    fun getOrBuild(
        anchorStartMillis: Long,
        cols: Int,
        latitudeDeg: Double,
        horizonAlt: Double,
        prefs: LightPhasePreferences = LightPhasePreferences(),
    ): ImageBitmap {
        val existing = cachedImage
        if (existing != null &&
            anchorStartMillis == cachedAnchorStartMillis &&
            cols == cachedCols &&
            latitudeDeg == cachedLat &&
            horizonAlt == cachedHorizonAlt &&
            prefs == cachedPrefs
        ) {
            return existing
        }

        val totalPixels = cols * ROWS
        if (pixels.size != totalPixels) {
            pixels = IntArray(totalPixels)
        }

        val latRad = Math.toRadians(latitudeDeg)
        val sinLat = sin(latRad)
        val cosLat = cos(latRad)
        val lut = SolarColorMap.getArgbLut(horizonAlt, prefs)

        for (col in 0 until cols) {
            val colMillis = anchorStartMillis + col * STEP_MILLIS
            val decRad = SolarEphemeris.calculateSolarDeclinationRad(colMillis)
            val sinLatSinDec = sinLat * sin(decRad)
            val cosLatCosDec = cosLat * cos(decRad)

            for (r in 0..HALF_ROWS) {
                val sinAlt = (sinLatSinDec + cosLatCosDec * COS_H[r]).coerceIn(-1.0, 1.0)
                val altDeg = Math.toDegrees(asin(sinAlt))
                val argb = SolarColorMap.lookupArgb(lut, altDeg)
                pixels[(HALF_ROWS - r) * cols + col] = argb
                if (r > 0) {
                    pixels[(HALF_ROWS + r) * cols + col] = argb
                }
            }
        }

        val image = Bitmap.createBitmap(pixels, cols, ROWS, Bitmap.Config.ARGB_8888).asImageBitmap()
        cachedAnchorStartMillis = anchorStartMillis
        cachedCols = cols
        cachedLat = latitudeDeg
        cachedHorizonAlt = horizonAlt
        cachedPrefs = prefs
        cachedImage = image
        return image
    }

    companion object {
        const val STEP_MILLIS: Long = 3L * 86_400_000L // 3 days per column (~124 columns/year)
        private const val HALF_ROWS = 32
        private const val ROWS = HALF_ROWS * 2 + 1 // 65 rows: midnight (top) → noon (center) → midnight (bottom)
        private val COS_H = DoubleArray(HALF_ROWS + 1) { r -> cos(PI * r / HALF_ROWS) }
    }
}