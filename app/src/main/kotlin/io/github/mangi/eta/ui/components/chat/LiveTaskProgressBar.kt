package io.github.mangi.eta.ui.components.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.tasklist.TaskListItemSnapshot
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusSuccess
import io.github.mangi.eta.ui.components.rememberSteppedPhase
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.MultiSelect
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 底部固定的实时任务进度条（由模型调用 `update_task_list` 驱动）。
 *
 * 交互保持克制：默认折叠成一行摘要，点一下向上展开完整清单，再点收起。
 * 折叠态把「做到第几步 / 当前在做什么」压进一行，展开态才占用纵向空间。
 */
@Composable
internal fun LiveTaskProgressBar(
    snapshot: TaskListSnapshot,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(snapshot.title) { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val fraction = taskListProgressFraction(snapshot)
    val progressColor = if (snapshot.allCompleted) StatusSuccess else colors.primary
    val shape = RoundedCornerShape(22.dp)
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "live_task_arrow",
    )

    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.surfaceContainer, shape)
            .border(
                width = 0.5.dp,
                color = colors.outline.copy(alpha = 0.20f),
                shape = shape,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.MultiSelect),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = progressColor,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = summaryText(snapshot),
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.sp),
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(10.dp))
            TaskProgressBar(
                fraction = fraction,
                color = progressColor,
                isDark = isDark,
                playing = snapshot.currentRunningItem != null,
                indeterminate = snapshot.estimated,
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                painter = rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward),
                contentDescription = stringResource(
                    if (expanded) R.string.task_list_collapse else R.string.task_list_expand,
                ),
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = if (expanded) 90f else -90f },
                tint = colors.onSurfaceVariantActions,
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = ExpandDownEnter,
            exit = CollapseUpExit,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .height(0.5.dp)
                        .background(colors.dividerLine),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    snapshot.items.forEach { item ->
                        key(item.id) {
                            TaskListItemRow(item = item, isDark = isDark)
                        }
                    }
                }
            }
        }
    }
}

/** 两处任务清单共用的进度比例：完成数 / 总数，空清单按 0 处理。 */
internal fun taskListProgressFraction(snapshot: TaskListSnapshot): Float {
    val total = snapshot.totalCount
    return if (total > 0) {
        (snapshot.completedCount.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
}

@Composable
private fun summaryText(snapshot: TaskListSnapshot): String {
    val running = snapshot.currentRunningItem
    val completed = snapshot.completedCount
    val total = snapshot.totalCount
    if (snapshot.estimated) {
        return if (running != null) {
            stringResource(R.string.task_list_progress_steps_running, completed, running.title)
        } else {
            stringResource(R.string.task_list_progress_steps, completed)
        }
    }
    return when {
        running != null -> stringResource(
            R.string.task_list_progress_running,
            completed,
            total,
            running.title,
        )
        snapshot.allCompleted -> stringResource(
            R.string.task_list_progress_completed,
            completed,
            total,
        )
        else -> stringResource(
            R.string.task_list_progress_paused,
            completed,
            total,
            snapshot.title ?: snapshot.items.firstOrNull()?.title.orEmpty(),
        )
    }
}

/**
 * 任务进度条：4dp 胶囊轨道 + 完成比例填充；运行中按需叠加一道扫过的高光，
 * 静止 / 完成时不订阅动画时钟。宽度 44dp，不承载读数。
 */
@Composable
internal fun TaskProgressBar(
    fraction: Float,
    color: Color,
    isDark: Boolean,
    playing: Boolean,
    indeterminate: Boolean = false,
) {
    val track = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.10f)
    val shape = CircleShape
    if (indeterminate) {
        // 总步数未知（工具流兜底清单）：一条滑块在轨道里循环滑动，不表达固定比例。
        val phase = rememberSteppedPhase(1_300)
        Canvas(
            modifier = Modifier
                .width(44.dp)
                .height(4.dp)
                .clip(shape)
                .background(track, shape),
        ) {
            val p = phase.value ?: 0.5f
            val barWidth = size.width * 0.42f
            drawRoundRect(
                color = color,
                topLeft = Offset((size.width - barWidth) * p, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
            )
        }
        return
    }
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "task_progress_fraction",
    )
    val phase = rememberSteppedPhase(1_600)
    Box(
        modifier = Modifier
            .width(44.dp)
            .height(4.dp)
            .clip(shape)
            .background(track, shape),
    ) {
        if (animatedFraction > 0f) {
            val shimmerModifier = if (playing) {
                Modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        val p = phase.value ?: return@drawWithContent
                        val band = maxOf(size.width * 0.5f, 12.dp.toPx())
                        val center = -band + (size.width + band * 2f) * p
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent),
                                startX = center - band,
                                endX = center + band,
                            ),
                            blendMode = BlendMode.SrcAtop,
                        )
                    }
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedFraction)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(color, shape)
                    .then(shimmerModifier),
            )
        }
    }
}

/**
 * 单个任务步骤行：底部实时进度条与「工作过程」归档行共用，保证两处视觉完全一致。
 * 四种状态各用一套自绘标记，圆环 / 双环的线宽与直径需要精确控制。
 */
@Composable
internal fun TaskListItemRow(
    item: TaskListItemSnapshot,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = MiuixTheme.colorScheme.primary
    val errorColor = StatusError
    val secondaryInk = if (isDark) Color(0xFF9A9AA6) else Color(0xFF6E6E80)
    val normalInk = if (isDark) Color(0xFFF2F2F2) else Color(0xFF0D0D0D)
    val pendingRing = if (isDark) {
        Color.White.copy(alpha = 0.30f)
    } else {
        Color.Black.copy(alpha = 0.26f)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .padding(top = 1.5.dp)
                .size(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            TaskStatusMark(
                status = item.status,
                accent = primary,
                errorColor = errorColor,
                pendingRing = pendingRing,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    fontWeight = if (item.status == TaskListItemStatus.IN_PROGRESS) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Normal
                    },
                ),
                color = when (item.status) {
                    TaskListItemStatus.PENDING -> secondaryInk
                    TaskListItemStatus.FAILED -> errorColor
                    else -> normalInk
                },
            )
            if (!item.detail.isNullOrBlank()) {
                Text(
                    text = item.detail,
                    style = MiuixTheme.textStyles.footnote2.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                    ),
                    color = secondaryInk,
                )
            }
        }
    }
}

@Composable
private fun TaskStatusMark(
    status: TaskListItemStatus,
    accent: Color,
    errorColor: Color,
    pendingRing: Color,
) {
    when (status) {
        TaskListItemStatus.COMPLETED -> Canvas(modifier = Modifier.size(14.dp)) {
            drawCircle(color = StatusSuccess, radius = size.minDimension / 2f)
            val w = size.width
            val h = size.height
            val stroke = size.minDimension * 0.16f
            drawLine(
                color = Color.White,
                start = Offset(w * 0.26f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.70f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color.White,
                start = Offset(w * 0.44f, h * 0.70f),
                end = Offset(w * 0.75f, h * 0.32f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }

        TaskListItemStatus.IN_PROGRESS -> Canvas(modifier = Modifier.size(14.dp)) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = accent.copy(alpha = 0.24f), radius = radius, center = center)
            drawCircle(color = accent.copy(alpha = 0.55f), radius = radius * 0.58f, center = center)
            drawCircle(color = accent, radius = radius * 0.30f, center = center)
        }

        TaskListItemStatus.PENDING -> Canvas(modifier = Modifier.size(14.dp)) {
            val inset = 1.5f
            drawCircle(
                color = pendingRing,
                radius = size.minDimension / 2f - inset,
                center = Offset(size.width / 2f, size.height / 2f),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }

        TaskListItemStatus.FAILED -> Canvas(modifier = Modifier.size(14.dp)) {
            drawCircle(color = errorColor, radius = size.minDimension / 2f)
            val w = size.width
            val h = size.height
            val stroke = size.minDimension * 0.16f
            drawLine(
                color = Color.White,
                start = Offset(w * 0.5f, h * 0.24f),
                end = Offset(w * 0.5f, h * 0.56f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = Color.White,
                radius = size.minDimension * 0.085f,
                center = Offset(w * 0.5f, h * 0.74f),
            )
        }
    }
}

/**
 * 「工作过程」时间线里已归档的任务清单：折叠时一行摘要「任务清单 · 3/5」，
 * 展开后复用共享的 [TaskListItemRow]。
 */
@Composable
internal fun ArchivedTaskListWorkRow(
    snapshot: TaskListSnapshot,
    running: Boolean,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(snapshot.title) { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val fraction = taskListProgressFraction(snapshot)
    val progressColor = if (snapshot.allCompleted) StatusSuccess else colors.primary
    val summary = buildString {
        append(
            stringResource(
                R.string.task_list_archived_summary,
                snapshot.completedCount,
                snapshot.totalCount,
            ),
        )
        val title = snapshot.title
        if (!title.isNullOrBlank()) {
            append(" · ")
            append(title)
        }
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = WorkRowHeight)
                .clip(RoundedCornerShape(8.dp))
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = summary,
                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.5.sp),
                color = colors.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            TaskProgressBar(
                fraction = fraction,
                color = progressColor,
                isDark = isDark,
                playing = running,
            )
            ExpandChevron(
                expanded = expanded,
                contentDescription = stringResource(
                    if (expanded) R.string.task_list_collapse else R.string.task_list_expand,
                ),
                modifier = Modifier.padding(start = 4.dp, end = 4.dp),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = ExpandDownEnter,
            exit = CollapseUpExit,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                snapshot.items.forEach { item ->
                    key(item.id) {
                        TaskListItemRow(item = item, isDark = isDark)
                    }
                }
            }
        }
    }
}
