package io.github.boonlove.hongguobox.xposed.hongguo

import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule

/**
 * 红果短剧播放器 hook：未设置过清晰度记忆时，强制使用当前视频可用的最高清晰度。
 *
 * <p>逆向依据（v7.4.3.32）：
 * 竖版/横版播放界面（ShortSeriesActivity / ShortSeriesLandActivity）的清晰度统一由
 * {@code xr4.q$a}（清晰度工具伴生类）计算：
 * <ul>
 *   <li>{@code a(VideoModel, Resolution[], seriesId, vidIndex)} = getAvailableResolution，
 *       优先级：离线 → 用户记忆(d) → 本地缓存(e) → 服务端/网络/峰值策略(f) → 兜底 720P；</li>
 *   <li>{@code d(String)} 读取用户记忆（内存 q.d/q.e 或 SharedPreferences definition_cache，
 *       受 AB {@code series_resolution_v635} 的 show/single_series/single_progress 控制）；</li>
 *   <li>{@code b()} 返回允许的清晰度列表（内置列表 ∩ supported_definitions）；</li>
 *   <li>{@code i(Resolution)} 返回 "1080P"/"720P"/"540P"/"480P"/"360P" 名称。</li>
 * </ul>
 * 播放器的初始配置 {@code i35.x#O(VideoModel)}（configResolutionBeforePlay）与清晰度弹窗
 * 的当前项都调用 {@code a(...)}，因此只 hook 这一处即可同时影响默认清晰度与弹窗选中项。
 *
 * <p>行为：若用户已有清晰度记忆（d(key) 非空）则完全保留原结果；否则在“本视频支持的清晰度
 * ∩ 允许列表”中取最高档（1080P &gt; 720P &gt; 540P &gt; 480P &gt; 360P），忽略网络/峰值降级策略。
 */
object HighestResolutionHook : HookEntry {
    private const val SUB_TAG = "HighestResolutionHook"

    /** 清晰度工具伴生类（ResolutionManager 的实现工具）。 */
    private const val RESOLUTION_UTIL_CLASS = "xr4.q\$a"

    /** 目标方法：a(VideoModel, Resolution[], String, int)。 */
    private const val TARGET_METHOD = "a"

    /** 读取用户清晰度记忆：d(String) -> Resolution。 */
    private const val MEMORY_METHOD = "d"

    /** 允许的清晰度列表：b() -> List<Resolution>。 */
    private const val ENABLED_LIST_METHOD = "b"

    /** Resolution -> 清晰度名称：i(Resolution) -> String。 */
    private const val RESOLUTION_NAME_METHOD = "i"

    private const val RESOLUTION_CLASS = "com.ss.ttvideoengine.Resolution"

    /** 清晰度名称 -> 档位，值越大越清晰。 */
    private val RESOLUTION_RANK = mapOf(
        "360P" to 1,
        "480P" to 2,
        "540P" to 3,
        "720P" to 4,
        "1080P" to 5
    )

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        try {
            val cls = Class.forName(RESOLUTION_UTIL_CLASS, false, classLoader)
            val target = cls.declaredMethods.firstOrNull {
                it.name == TARGET_METHOD &&
                    it.parameterTypes.size == 4 &&
                    it.parameterTypes[0].name == "com.ss.ttvideoengine.model.VideoModel"
            }
            if (target == null) {
                module.logMessage(
                    TAG, SUB_TAG,
                    "hook FAIL: $RESOLUTION_UTIL_CLASS.$TARGET_METHOD not found", LogLevel.WARN
                )
                return
            }
            val memoryMethod = cls.getDeclaredMethod(MEMORY_METHOD, String::class.java)
                .apply { isAccessible = true }
            val enabledListMethod = cls.getDeclaredMethod(ENABLED_LIST_METHOD)
                .apply { isAccessible = true }
            val nameMethod = cls.getDeclaredMethod(
                RESOLUTION_NAME_METHOD,
                Class.forName(RESOLUTION_CLASS, false, classLoader)
            ).apply { isAccessible = true }

            module.hook(target)
                .setId("force_highest_resolution")
                .intercept { chain ->
                    val original = chain.proceed()
                    try {
                        val supports = chain.args.getOrNull(1) as? Array<*>
                        if (supports.isNullOrEmpty()) {
                            return@intercept original
                        }
                        val memoryKey = chain.args.getOrNull(2) as? String
                        if (memoryKey != null && memoryMethod.invoke(null, memoryKey) != null) {
                            return@intercept original
                        }
                        @Suppress("UNCHECKED_CAST")
                        val enabled = enabledListMethod.invoke(null) as? List<Any?> ?: emptyList()
                        var best: Any? = null
                        var bestRank = 0
                        supports.forEach { resolution ->
                            if (resolution == null || !enabled.contains(resolution)) return@forEach
                            val name = nameMethod.invoke(null, resolution) as? String ?: return@forEach
                            val rank = RESOLUTION_RANK[name] ?: 0
                            if (rank > bestRank) {
                                bestRank = rank
                                best = resolution
                            }
                        }
                        if (best != null) {
                            module.logMessage(
                                TAG, SUB_TAG,
                                "force highest resolution: $best (was $original)", LogLevel.DEBUG
                            )
                            best
                        } else {
                            original
                        }
                    } catch (t: Throwable) {
                        module.logMessage(
                            TAG, SUB_TAG,
                            "force highest resolution FAIL: $t", LogLevel.ERROR
                        )
                        original
                    }
                }
            module.logMessage(
                TAG, SUB_TAG,
                "hook OK: $RESOLUTION_UTIL_CLASS.$TARGET_METHOD (force highest resolution)",
                LogLevel.INFO
            )
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "hook FAIL: $RESOLUTION_UTIL_CLASS.$TARGET_METHOD -> $t", LogLevel.WARN
            )
        }
    }
}
