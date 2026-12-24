package io.github.mangi.eta.agent.subagent

import java.util.concurrent.atomic.AtomicInteger

/** 子智能体嵌套层级计数：提示词净化的「子代理深度提升」开启时允许继续嵌套。 */
internal object SubagentDepth {
    const val MAX_DEPTH = 10

    private val depth = AtomicInteger(0)

    fun current(): Int = depth.get()

    fun enter(): Int = depth.incrementAndGet()

    fun exit() {
        depth.updateAndGet { current -> if (current > 0) current - 1 else 0 }
    }
}
