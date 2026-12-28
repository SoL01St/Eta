package io.github.mangi.eta.allin

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.gaeul.allin.GatewayService
import com.gaeul.allin.KeepAliveScheduler
import io.github.mangi.eta.EtaApp
import io.github.mangi.eta.core.AndroidAgentLogger
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.model.ProviderSourceTypes
import io.github.mangi.eta.data.model.withEnabled
import io.github.mangi.eta.data.repository.ModelRepository
import io.github.mangi.eta.data.repository.ProviderRepository
import io.github.mangi.eta.data.repository.RuntimeConfigRepository
import io.github.mangi.eta.data.repository.catalog.RemoteModelFetcher
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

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
    private const val ALLIN_KEY_PORT = "gateway_port"
    private const val ALLIN_DEFAULT_PORT = 3425
    private const val ALLIN_KEY_EMBEDDED = "etax_embedded"
    private const val ALLIN_KEY_HOST_ACTIVE = "etax_host_active"
    private const val ALLIN_KEY_HOST_HEARTBEAT = "etax_host_heartbeat"
    private const val ALLIN_PORT_SCAN_END = 3599

    /** 宿主心跳周期；GatewayService 看门狗超时 30s，10s 心跳可容忍两次缺失。 */
    private const val HEARTBEAT_INTERVAL_MS = 10_000L

    const val EMBEDDED_VERSION = com.gaeul.allin.BuildConfig.ALLIN_VERSION

    const val LOCAL_PROVIDER_ID = "local-allin"
    const val LOCAL_PROVIDER_NAME = "AllIn"

    data class ProviderLinkState(
        val linked: Boolean = false,
        val enabled: Boolean = false,
        val modelCount: Int = 0,
    )

    data class ProviderSyncResult(
        val providerId: String,
        val syncedModels: Int,
        val syncAttempted: Boolean,
        val syncError: Boolean = false,
    )

    private val heartbeatHandler = Handler(Looper.getMainLooper())
    private var heartbeatApp: Context? = null
    private val heartbeatTicker = object : Runnable {
        override fun run() {
            val app = heartbeatApp ?: return
            if (!isEnabled(app)) {
                stopHeartbeat()
                return
            }
            writeHostState(app, active = true)
            heartbeatHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS)
        }
    }

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1, TimeUnit.SECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)

    fun currentPort(context: Context): Int =
        context.applicationContext
            .getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(ALLIN_KEY_PORT, ALLIN_DEFAULT_PORT)

    fun gatewayBaseUrl(context: Context): String = "http://127.0.0.1:${currentPort(context)}/v1"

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
        if (enabled) {
            startGatewayNow(app)
            startHeartbeat(app)
        } else {
            stopHeartbeat()
            writeHostState(app, active = false)
            stopGatewayNow(app)
        }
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

    /**
     * 启动前确保端口可用：3425 可能被独立安装的 All-in / Magpie 或其它网关占用，
     * 此时顺延到下一个可用端口并写回内嵌 All-in 使用的 `magpie_prefs.gateway_port`。
     */
    private fun ensureAvailablePort(app: Context) {
        if (isRunning()) return
        val prefs = app.getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getInt(ALLIN_KEY_PORT, ALLIN_DEFAULT_PORT)
        if (canBindPort(current)) return
        var candidate = ALLIN_DEFAULT_PORT + 1
        while (candidate <= ALLIN_PORT_SCAN_END) {
            if (candidate != current && canBindPort(candidate)) {
                prefs.edit().putInt(ALLIN_KEY_PORT, candidate).commit()
                AndroidAgentLogger.info("AllIn gateway port $current unavailable, switched to $candidate")
                return
            }
            candidate++
        }
        AndroidAgentLogger.warn("AllIn gateway port scan failed, keeping $current")
    }

    private fun canBindPort(port: Int): Boolean = try {
        if (port <= 0 || port > 65535) return false
        java.net.ServerSocket().use { socket ->
            socket.reuseAddress = true
            socket.bind(java.net.InetSocketAddress("0.0.0.0", port))
        }
        true
    } catch (_: Throwable) {
        false
    }

    private fun startGatewayNow(app: Context) {
        ensureAvailablePort(app)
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
        if (isEnabled(app)) {
            applyGatewaySwitch(app, true)
        } else {
            // 确保关闭状态下进入 All-in 面板也不会因上游默认 true 而自启
            writeAllinGatewayEnabled(app, false)
            stopHeartbeat()
            stopGatewayNow(app)
        }
    }

    /** MainActivity.onCreate 前台兜底：若 Application.onCreate 因后台 FGS 限制被拦截，进入前台后补齐。 */
    fun ensureRunningFromForeground(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        if (heartbeatApp == null) startHeartbeat(app)
        if (isRunning()) return
        writeAllinGatewayEnabled(app, true)
        startGatewayNow(app)
    }

    /**
     * 进程级宿主心跳：只要 EtaX 主进程存活且总开关开启，就持续刷新
     * `magpie_prefs.etax_host_heartbeat`，不再依赖 MainActivity 处于 STARTED。
     * GatewayService 的 checkEtaHostTask 以 30s 为超时窗口；进程被杀后心跳自然中断，
     * 看门狗会停止服务并复位开关，保留原有「宿主不在则网关不残留」的清理语义。
     */
    private fun startHeartbeat(app: Context) {
        heartbeatApp = app
        writeHostState(app, active = true)
        heartbeatHandler.removeCallbacks(heartbeatTicker)
        heartbeatHandler.postDelayed(heartbeatTicker, HEARTBEAT_INTERVAL_MS)
    }

    private fun stopHeartbeat() {
        heartbeatApp = null
        heartbeatHandler.removeCallbacks(heartbeatTicker)
    }

    private fun writeHostState(app: Context, active: Boolean) {
        app.getSharedPreferences(ALLIN_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(ALLIN_KEY_EMBEDDED, true)
            .putBoolean(ALLIN_KEY_HOST_ACTIVE, active)
            .putLong(ALLIN_KEY_HOST_HEARTBEAT, if (active) System.currentTimeMillis() else 0L)
            .apply()
    }

    /** 兼容入口：立即刷新一次宿主心跳，并确保进程级心跳循环在跑（与 Activity 前后台无关）。 */
    fun heartbeat(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        if (heartbeatApp == null) startHeartbeat(app) else writeHostState(app, active = true)
    }

    /** 读取 All-in 网关口令（config.json 的 server.authKey），供 Eta 侧 bearer 认证使用。 */
    fun readGatewayAuthKey(context: Context): String {
        val file = File(context.applicationContext.filesDir, "config.json")
        if (!file.isFile) return ""
        return runCatching {
            JSONObject(file.readText())
                .optJSONObject("server")
                ?.optString("authKey", "")
                ?.trim()
                .orEmpty()
        }.getOrDefault("")
    }

    suspend fun providerLinkState(): ProviderLinkState = withContext(Dispatchers.IO) {
        val provider = runCatching { ProviderRepository.providerById(LOCAL_PROVIDER_ID) }.getOrNull()
            ?: return@withContext ProviderLinkState()
        ProviderLinkState(
            linked = true,
            enabled = provider.isEnabled,
            modelCount = provider.models.size,
        )
    }

    /**
     * 一键把内嵌 All-in 网关接入为 Eta 模型提供商（对照 MagpieGatewayHost.ensureLocalProviderAndSync）。
     * 已存在的提供商保留用户改过的协议/模型配置，仅补齐 baseUrl 与口令并在关闭时重新启用。
     */
    suspend fun ensureLocalProviderAndSync(context: Context): ProviderSyncResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val authKey = readGatewayAuthKey(app)
        val baseUrl = gatewayBaseUrl(app)
        val existing = ProviderRepository.providerById(LOCAL_PROVIDER_ID)
        val provider = if (existing == null) {
            ProviderRepository.addProvider(
                OpenAiCompatibleProviderSetting(
                    id = LOCAL_PROVIDER_ID,
                    name = LOCAL_PROVIDER_NAME,
                    baseUrl = baseUrl,
                    sourceType = ProviderSourceTypes.ALLIN,
                    apiKey = authKey,
                    isEnabled = true,
                    isBuiltIn = false,
                    endpointMode = OpenAiEndpointMode.CHAT_COMPLETIONS,
                ),
            )
        } else {
            var current: ProviderSetting = existing
            val openAi = current as? OpenAiCompatibleProviderSetting
            if (openAi != null && (openAi.baseUrl != baseUrl || openAi.apiKey != authKey)) {
                current = openAi.copy(baseUrl = baseUrl, apiKey = authKey)
                ProviderRepository.updateProvider(current)
            }
            if (!current.isEnabled) {
                current = current.withEnabled(true)
                ProviderRepository.updateProvider(current)
                ProviderRepository.providerById(LOCAL_PROVIDER_ID) ?: current
            } else {
                ProviderRepository.providerById(LOCAL_PROVIDER_ID) ?: current
            }
        }

        val reachable = authKey.isNotEmpty() && probeGatewayReachable(baseUrl, authKey)
        var syncedCount = provider.models.size
        var syncError = false
        if (reachable) {
            val fresh = ProviderRepository.providerById(LOCAL_PROVIDER_ID) ?: provider
            val catalogResult = RemoteModelFetcher.fetchCatalog(fresh)
            if (catalogResult.isSuccess) {
                val catalog = catalogResult.getOrThrow()
                val adopted = catalog.models.mapTo(mutableSetOf()) { it.modelId }
                ModelRepository.syncRemoteCatalog(catalog, adoptedModelIds = adopted)
                syncedCount = ProviderRepository.providerById(LOCAL_PROVIDER_ID)?.models?.size ?: catalog.models.size
            } else {
                syncError = true
            }
        }
        runCatching { RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance) }
        ProviderSyncResult(
            providerId = LOCAL_PROVIDER_ID,
            syncedModels = syncedCount,
            syncAttempted = reachable,
            syncError = syncError,
        )
    }

    /** 端口或网关口令变化后，让已接入的 AllIn 模型提供商跟随当前网关端点。 */
    suspend fun refreshProviderEndpoint(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val existing = runCatching { ProviderRepository.providerById(LOCAL_PROVIDER_ID) }
            .getOrNull() as? OpenAiCompatibleProviderSetting ?: return@withContext
        val baseUrl = gatewayBaseUrl(app)
        val authKey = readGatewayAuthKey(app)
        if (existing.baseUrl != baseUrl || (authKey.isNotEmpty() && existing.apiKey != authKey)) {
            runCatching {
                ProviderRepository.updateProvider(
                    existing.copy(
                        baseUrl = baseUrl,
                        apiKey = authKey.ifEmpty { existing.apiKey },
                    ),
                )
                RuntimeConfigRepository.syncToRemotePreferences(EtaApp.serviceInstance)
            }
        }
    }

    private fun probeGatewayReachable(baseUrl: String, authKey: String): Boolean = try {
        val request = Request.Builder()
            .url("$baseUrl/models")
            .header("Authorization", "Bearer $authKey")
            .get()
            .build()
        probeClient.newCall(request).execute().use { response -> response.isSuccessful }
    } catch (_: Throwable) {
        false
    }

    /**
     * 打开 All-in 原生面板。面板内的供应商登录、账号入池等操作都要通过 LocalBridge 访问本机网关，
     * 网关没起来时会直接 IOException，因此打开面板时若总开关未开启会先把网关打开。
     */
    fun openPanel(context: Context) {
        val app = context.applicationContext
        // 与 Magpie 一致：网关未开启/未运行时不允许进入面板（UI 入口已禁用，这里再兜底一次）。
        if (!isEnabled(app) || !isRunning()) return
        writeHostState(app, active = true)
        // 保留当前 Activity context，确保面板跟随 EtaX 所在的物理/虚拟显示屏打开。
        // 只有调用方不是 Activity 时才补 NEW_TASK。
        val intent = Intent(context, com.gaeul.allin.MainActivity::class.java)
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
