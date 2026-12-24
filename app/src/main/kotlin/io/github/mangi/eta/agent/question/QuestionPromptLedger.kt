package io.github.mangi.eta.agent.question

import android.content.Context

/**
 * 已提交方案卡的本地账本。
 *
 * 按 promptId 记录用户已作答的方案卡，使历史回放、重进应用、归档恢复后卡片保持只读，
 * 避免同一张卡被重复点选而插入多条重复消息。纯本地运行期派生状态，
 * 使用独立 SharedPreferences 文件，与会话存档完全隔离。
 */
internal object QuestionPromptLedger {
    private const val FILE = "question_prompt_ledger"
    private const val KEY_ANSWERED = "answered_prompt_ids"
    private const val MAX_ENTRIES = 300

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun markAnswered(context: Context, promptId: String) {
        if (promptId.isBlank()) return
        runCatching {
            val store = prefs(context)
            val current = store.getStringSet(KEY_ANSWERED, emptySet()).orEmpty()
            if (promptId in current) return
            val next = LinkedHashSet(current)
            next.add(promptId)
            val trimmed = if (next.size > MAX_ENTRIES) {
                next.toList().takeLast(MAX_ENTRIES).toCollection(LinkedHashSet())
            } else next
            store.edit().putStringSet(KEY_ANSWERED, trimmed).apply()
        }
    }

    fun isAnswered(context: Context, promptId: String): Boolean {
        if (promptId.isBlank()) return false
        return runCatching {
            prefs(context).getStringSet(KEY_ANSWERED, emptySet()).orEmpty().contains(promptId)
        }.getOrDefault(false)
    }
}
