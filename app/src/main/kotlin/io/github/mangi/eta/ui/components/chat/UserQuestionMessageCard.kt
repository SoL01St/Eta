package io.github.mangi.eta.ui.components.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.question.QuestionPromptLedger
import io.github.mangi.eta.agent.question.UserQuestionAnswerDraft
import io.github.mangi.eta.agent.question.UserQuestionPromptSpec
import io.github.mangi.eta.agent.question.formatUserQuestionAnswers
import io.github.mangi.eta.agent.question.optionLetterForIndex
import io.github.mangi.eta.ui.model.ToolActivityMessageUi
import io.github.mangi.eta.ui.model.ToolActivityStatusUi
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 方案选项卡：完全由 4.0.2 的 Miuix 主题色驱动，单一卡片层级、单一强调色。
 *
 * 承载 `ask_user_question` 的完整负载 [UserQuestionPromptSpec]：
 * 多题分页、单选/多选、推荐标记、自动追加「其他（自定义填写）」、已作答只读摘要。
 * 数据来自 `ToolActivityMessageUi.command`，与生图卡片共用通道，历史回放自动恢复。
 */
@Composable
internal fun UserQuestionMessageCard(
    message: ToolActivityMessageUi,
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = remember(message.command) { UserQuestionPromptSpec.decode(message.command) }
    val context = LocalContext.current
    var answered by remember(spec?.promptId) {
        mutableStateOf(spec?.let { QuestionPromptLedger.isAnswered(context, it.promptId) } ?: false)
    }
    val colors = MiuixTheme.colorScheme
    val primary = colors.primary
    val secondary = colors.onSurfaceVariantSummary
    val cardShape = RoundedCornerShape(16.dp)

    if (spec == null) {
        if (message.status == ToolActivityStatusUi.Running) {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .clip(cardShape)
                    .background(colors.surfaceContainer, cardShape)
                    .border(0.5.dp, colors.outline.copy(alpha = 0.35f), cardShape)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    text = "正在准备方案…",
                    style = MiuixTheme.textStyles.body2,
                    color = secondary,
                )
            }
        }
        return
    }

    val answers = remember(spec.promptId) {
        mutableStateMapOf<String, UserQuestionAnswerDraft>()
    }
    var activeIndex by remember(spec.promptId) { mutableIntStateOf(0) }
    val safePage = activeIndex.coerceIn(0, spec.questions.lastIndex)
    val currentQuestion = spec.questions[safePage]
    val draft = answers[currentQuestion.id] ?: UserQuestionAnswerDraft()
    val hasNext = activeIndex < spec.questions.lastIndex
    val allComplete = spec.questions.all { q -> (answers[q.id] ?: UserQuestionAnswerDraft()).isComplete() }
    val canAdvanceOrSubmit = if (hasNext) draft.isComplete() else allComplete
    val failed = message.status == ToolActivityStatusUi.Failed

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .clip(cardShape)
            .background(colors.surfaceContainer, cardShape)
            .border(0.5.dp, colors.outline.copy(alpha = 0.35f), cardShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 眉标 + 题目进度；主标题只出现一次，不再重复显示「可多选」
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val eyebrow = spec.title.ifBlank { "请选择方案" }
            Text(
                text = eyebrow,
                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                color = secondary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (spec.questions.size > 1) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surfaceContainerHigh, RoundedCornerShape(8.dp))
                        .clickable(enabled = activeIndex > 0) { activeIndex -= 1 }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "${activeIndex + 1} / ${spec.questions.size}",
                        style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Medium),
                        color = secondary,
                    )
                }
            }
        }

        if (answered) {
            Text(
                text = "已作答 · 可在下方对话中继续补充",
                style = MiuixTheme.textStyles.footnote1,
                color = secondary,
            )
        } else if (failed) {
            Text(
                text = "方案卡生成失败，可直接文字回复你的选择。",
                style = MiuixTheme.textStyles.body2,
                color = secondary,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = currentQuestion.question,
                    style = MiuixTheme.textStyles.body1.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.onSurface,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                currentQuestion.options.forEachIndexed { idx, option ->
                    val selected = idx in draft.selectedIndices
                    QuestionOptionRow(
                        letter = optionLetterForIndex(idx),
                        label = option.label,
                        description = option.description,
                        recommended = option.recommended,
                        selected = selected,
                        multiSelect = currentQuestion.multiSelect,
                        onClick = {
                            val next = if (currentQuestion.multiSelect) {
                                draft.selectedIndices.toMutableSet().also {
                                    if (selected) it.remove(idx) else it.add(idx)
                                }
                            } else {
                                if (selected) emptySet() else setOf(idx)
                            }
                            answers[currentQuestion.id] = draft.copy(
                                selectedIndices = next,
                                otherSelected = false,
                            )
                        },
                    )
                }
                // 自动追加「其他」自定义项
                QuestionOptionRow(
                    letter = optionLetterForIndex(currentQuestion.options.size),
                    label = "其他（自定义填写）",
                    description = "",
                    recommended = false,
                    selected = draft.otherSelected,
                    multiSelect = currentQuestion.multiSelect,
                    onClick = {
                        answers[currentQuestion.id] = draft.copy(
                            selectedIndices = if (currentQuestion.multiSelect) draft.selectedIndices else emptySet(),
                            otherSelected = !draft.otherSelected,
                        )
                    },
                )
            }

            if (draft.otherSelected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceContainerHigh, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (draft.otherText.isEmpty()) {
                        Text(
                            text = "输入你的自定义方案…",
                            style = MiuixTheme.textStyles.body2,
                            color = secondary,
                        )
                    }
                    BasicTextField(
                        value = draft.otherText,
                        onValueChange = { text ->
                            answers[currentQuestion.id] = draft.copy(otherText = text.take(300))
                        },
                        textStyle = MiuixTheme.textStyles.body2.copy(color = colors.onSurface),
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 3,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeIndex > 0) {
                    Box(
                        modifier = Modifier
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceContainerHigh, CircleShape)
                            .clickable { activeIndex -= 1 }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "上一题",
                            style = MiuixTheme.textStyles.body2.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = colors.onSurface,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(
                            if (canAdvanceOrSubmit) primary else colors.surfaceContainerHigh,
                            CircleShape,
                        )
                        .clickable(enabled = canAdvanceOrSubmit) {
                            if (hasNext) {
                                activeIndex += 1
                            } else {
                                val reply = formatUserQuestionAnswers(spec, answers)
                                answered = true
                                QuestionPromptLedger.markAnswered(context, spec.promptId)
                                onSubmit(reply.messageToAgent)
                            }
                        }
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (hasNext) "下一题" else "确认选择",
                        style = MiuixTheme.textStyles.body2.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = if (canAdvanceOrSubmit) colors.onPrimary else secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuestionOptionRow(
    letter: String,
    label: String,
    description: String,
    recommended: Boolean,
    selected: Boolean,
    multiSelect: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val primary = colors.primary
    val secondary = colors.onSurfaceVariantSummary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) primary.copy(alpha = 0.10f) else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧 2.5dp 主题色竖条：选中才出现，未选透明占位避免跳动
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(if (description.isNotBlank()) 38.dp else 22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) primary else Color.Transparent),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = letter,
                    style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
                    color = if (selected) primary else secondary,
                )
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.body2.copy(
                        fontSize = 14.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (recommended) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(primary.copy(alpha = 0.10f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "推荐",
                            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                            color = primary,
                        )
                    }
                }
                // 右侧圆形勾选指示器，主题色实心 + 对勾
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .then(
                            if (selected) {
                                Modifier.background(primary, CircleShape)
                            } else {
                                Modifier.border(1.dp, colors.outline.copy(alpha = 0.45f), CircleShape)
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Canvas(modifier = Modifier.size(11.dp)) {
                            drawPath(
                                path = Path().apply {
                                    moveTo(1.dp.toPx(), 5.5.dp.toPx())
                                    lineTo(4.dp.toPx(), 8.5.dp.toPx())
                                    lineTo(10.dp.toPx(), 2.dp.toPx())
                                },
                                color = colors.onPrimary,
                                style = Stroke(
                                    width = 1.8.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                ),
                            )
                        }
                    } else if (!multiSelect) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(colors.outline.copy(alpha = 0.35f)),
                        )
                    }
                }
            }
            if (description.isNotBlank()) {
                Text(
                    text = description,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                    color = secondary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
