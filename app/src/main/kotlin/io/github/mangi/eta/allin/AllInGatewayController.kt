package io.github.mangi.eta.allin

import android.content.Context
import android.content.Intent
import com.gaeul.allin.GatewayService
import com.gaeul.allin.KeepAliveScheduler
import io.github.mangi.eta.core.AndroidAgentLogger

/**
 * EtaX 内嵌 All-in 网关的总开关与生命周期控制。
 *
 * 总开关默认关闭，存放于独立 prefs；同时同步上游 `magpie_prefs` 的 `gateway_enabled`：
 * - 开启：写入上游 enabled=true，调度 KeepAlive 并拉起前台 GatewayService（前台保活通知）；
 * - 关闭：写入上游 enabled=false（打开原生面板时不会自动自启），取消 KeepAlive 并停止 GatewayService。
 * 面板本身随时可打开，不受总开关开关状态影响。
 */
object AllInGatewayController {
    private const val PREFS_NAME = "etax_allin_gateway"
    private const val KEY_ENABLED = "enabled"
    private const val ALLIN_PREFS_NAME = "magpie_prefs"
    private const val ALLIN_KEY_ENABLED = "gateway_enabled"
    private const val ALLIN_KEY_EMBEDDED = "etax_embedded"
    private const val ALLIN_KEY_HOST_ACTIVE = "etax_host_active"
    private const val ALLIN_KEY_HOST_HEARTBEAT = "etax_host_heartbeat"

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun isRunning(): Boolean = runCatching { GatewayService.isRunning() }.getOrDefault(false)

    fun setEnabled(context: Context, enabled: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
        applyGatewaySwitch(app, enabled)
    }

    private fun applyGatewaySwitch(app: Context, enabled: Boolean) {
        writeAllinGatewayEnabled(app, enabled)
        writeHostState(app, active = enabled)
        if (enabled) startGatewayNow(app) else stopGatewayNow(app)
    }

    private fun writeAllinGatewayEnabled(app: Context, enabled: Boolean) {
        runCatching {
            app.getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(ALLIN_KEY_ENABLED, enabled)
                .putBoolean(ALLIN_KEY_EMBEDDED, true)
                .apply()
        }.onFailure {
            AndroidAgentLogger.warn("AllIn gateway pref sync failed: ${it.message}")
        }
    }

    private fun startGatewayNow(app: Context) {
        runCatching { KeepAliveScheduler.schedule(app) }
            .onFailure { AndroidAgentLogger.warn("AllIn keepalive schedule failed: ${it.message}") }

        val accepted = runCatching { GatewayService.requestHealthCheck(app, "eta_switch") }
            .getOrDefault(false)
        if (accepted) return

        // 兜底直接 startForegroundService（例如进程冷启动 Application 尚未就绪时）
        try {
            val intent = Intent(app, GatewayService::class.java)
                .putExtra(GatewayService.EXTRA_MANUAL_START, true)
            app.startForegroundService(intent)
        } catch (t: Throwable) {
            AndroidAgentLogger.warn("AllIn startForegroundService failed: ${t.message}")
        }
    }

    private fun stopGatewayNow(app: Context) {
        runCatching { KeepAliveScheduler.cancel(app) }
        runCatching { app.stopService(Intent(app, GatewayService::class.java)) }
    }

    /** EtaApp.onCreate（仅主进程）调用：开关开启时随 EtaX 拉起，关闭时不启动。 */
    fun onAppCreate(context: Context) {
        val app = context.applicationContext
        writeHostState(app, active = true)
        if (isEnabled(app)) {
            applyGatewaySwitch(app, true)
        } else {
            // 确保关闭状态下进入 All-in 面板也不会因上游默认 true 而自启
            writeAllinGatewayEnabled(app, false)
            stopGatewayNow(app)
        }
    }

    /** MainActivity.onCreate 前台兜底：若 Application.onCreate 因后台 FGS 限制被拦截，进入前台后补齐。 */
    fun ensureRunningFromForeground(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app) || isRunning()) return
        writeAllinGatewayEnabled(app, true)
        startGatewayNow(app)
    }

    private fun writeHostState(app: Context, active: Boolean) {
        app.getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(ALLIN_KEY_EMBEDDED, true)
            .putBoolean(ALLIN_KEY_HOST_ACTIVE, active)
            .putLong(ALLIN_KEY_HOST_HEARTBEAT, if (active) System.currentTimeMillis() else 0L)
            .apply()
    }

    /** EtaX 主 Activity 可见期间每 5 秒刷新一次宿主心跳。 */
    fun heartbeat(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        app.getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(ALLIN_KEY_EMBEDDED, true)
            .putBoolean(ALLIN_KEY_HOST_ACTIVE, true)
            .putLong(ALLIN_KEY_HOST_HEARTBEAT, System.currentTimeMillis())
            .apply()
    }

    /** EtaX 主任务真正销毁时调用；仅停止内嵌网关，不影响 All-in 面板数据。 */
    fun onEtaHostDestroyed(context: Context) {
        val app = context.applicationContext
        writeHostState(app, active = false)
        stopGatewayNow(app)
    }

    /** 打开 All-in 原生面板；面板始终可进，总开关关闭时不会自动拉起网关。 */
    fun openPanel(context: Context) {
        // 保留当前 Activity context，确保面板跟随 EtaX 所在的物理/虚拟显示屏打开。
        // 只有调用方不是 Activity 时才补 NEW_TASK。
        val intent = Intent(context, com.gaeul.allin.MainActivity::class.java)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
