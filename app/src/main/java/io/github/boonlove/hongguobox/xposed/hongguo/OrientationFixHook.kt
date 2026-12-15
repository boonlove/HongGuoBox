package io.github.boonlove.hongguobox.xposed.hongguo

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Bundle
import io.github.boonlove.hongguobox.BuildConfig
import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule

/**
 * 红果要翻转（HONGGUO Flip）—— 修复红果免费短剧（com.phoenix.read）横屏播放
 * 锁定单一横屏方向、无法随设备左右翻转的问题。
 *
 * <p>迁移自 {@code io.github.dunxuan.hongguoorientationfix.ModuleMain}，
 * 只把模块入口形式换成本项目的 [HookEntry]（安装时机与包名分发由 ModuleMain 负责），
 * 旋转修复的 hook 逻辑与注释保持原样。
 *
 * <h2>根因（真机三组对照实验，2026-12-02，Redmi Note 12 Turbo / Android 15）</h2>
 *
 * <p>红果横屏页 [android.app.Activity] 的 manifest 声明是
 * {@code android:screenOrientation="userLandscape"}（{@code 11}）。系统
 * {@code USER_ROTATION_LOCKED}（自动旋转关闭）时，<b>{@code USER_*} 家族
 * 受旋转锁限制、不启用传感器</b>，所以画面永远停在进入时的那一侧。
 *
 * <p>三组实测（均在锁定态、{@code accelerometer_rotation=0}）：
 *
 * <table>
 *   <tr><th>方向值</th><th>能否左右翻</th></tr>
 *   <tr><td>{@code 11} USER_LANDSCAPE（红果原生）</td><td>❌ 不转</td></tr>
 *   <tr><td>{@code 6} SENSOR_LANDSCAPE</td><td>✅ 能转</td></tr>
 *   <tr><td>{@code 0}/{@code 8} 固定方向</td><td>✅ 能转</td></tr>
 * </table>
 *
 * <p>关键：{@code SENSOR_*} 家族<b>不受</b>旋转锁限制。抖音
 * {@code LandscapeFeedActivity} 正是靠 manifest 的 {@code sensorLandscape(6)}
 * 在锁定态下正常翻转（实测 {@code mRotation} 1↔3 而开关关闭）。
 *
 * <h2>修复</h2>
 *
 * <p>只需一件事：<b>把横屏页的方向从 {@code 11} 改成 {@code 6}</b>，
 * 旋转判定与执行全部交给系统——与抖音同一条路径，因此旋转动画、
 * 手感完全一致，且没有 App 层注入带来的额外延迟。
 *
 * <ol>
 *   <li>{@code onCreate} 主动下发一次 {@code SENSOR_LANDSCAPE(6)}，
 *       覆盖 manifest 推导出来的 {@code 11}；</li>
 *   <li>hook {@code Activity.setRequestedOrientation}，横屏页后续任何
 *       {@code 0}/{@code 8}/{@code 11} 请求一律改写回 {@code 6}，
 *       防止播放器 SDK 把方向钉死在某一侧；</li>
 *   <li>非横屏页的固定横屏请求 {@code 0}/{@code 8} 改写为 {@code 6}，
 *       避免其它页面被锁死在单一方向。</li>
 * </ol>
 *
 * <p>零副作用：不注册传感器、不修改任何系统设置、不影响其他 App。
 */
object OrientationFixHook : HookEntry {

    private const val SUB_TAG = "OrientationFixHook"

    private const val LAND_ACTIVITY =
        "com.dragon.read.component.shortvideo.impl.fullscreen.ShortSeriesLandActivity"

    /**
     * 诊断开关：开启后日志附带调用栈。正式版保持 {@code false}——
     * 每次方向请求都打栈，日志噪音很大。
     */
    private const val DEBUG = false

    @Volatile
    private var frameworkHooked = false

    @Volatile
    private var landHooked = false

    private lateinit var module: XposedModule

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        this.module = module
        // 框架类 hook 不依赖 App ClassLoader，先装
        installFrameworkHook()
        installLandHooks(classLoader)
    }

    // ------------------------------------------------------------------
    // Hook 安装
    // ------------------------------------------------------------------

    /**
     * 拦截 {@code Activity.setRequestedOrientation}，把方向归一到
     * {@code SENSOR_LANDSCAPE(6)}：
     *
     * - 横屏页的 {@code 0}/{@code 8}/{@code 11} → {@code 6}：
     *   必须保持 sensor，否则被钉死在单一侧就翻不动了；
     * - 非横屏页的固定横屏 {@code 0}/{@code 8} → {@code 6}：
     *   避免其它页面锁死在某个方向。
     *
     * <p>{@code 6} 本身在锁定态下可正常旋转（见类注释的三组实测），
     * 所以归一之后旋转完全由系统接管。
     */
    @Synchronized
    private fun installFrameworkHook() {
        if (frameworkHooked) {
            return
        }
        try {
            val target = Activity::class.java.getDeclaredMethod(
                "setRequestedOrientation",
                Int::class.javaPrimitiveType
            )
            try {
                module.deoptimize(target)
            } catch (_: Throwable) {
            }
            module.hook(target).intercept { chain ->
                val raw = chain.getArg(0)
                val v = if (raw is Int) raw else -999
                val who = name(chain.thisObject)
                val isLand = who.endsWith(".fullscreen.ShortSeriesLandActivity")

                val rewrite = if (isLand) {
                    // 横屏页：任何非 sensor 的横屏请求都拉回 6
                    v == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
                        v == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE ||
                        v == ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
                } else {
                    // 其它页面：固定横屏改 sensor，避免锁死单一侧
                    v == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE ||
                        v == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                }

                if (rewrite) {
                    module.logMessage(
                        TAG,
                        SUB_TAG,
                        "setRequestedOrientation($v) @$who" +
                            (if (isLand) " [land]" else "") +
                            " -> SENSOR_LANDSCAPE(6)" + withStack(),
                        LogLevel.DEBUG
                    )
                    return@intercept chain.proceed(
                        arrayOf<Any>(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                    )
                }
                module.logMessage(
                    TAG,
                    SUB_TAG,
                    "setRequestedOrientation($v) @$who" +
                        (if (isLand) " [land passthrough]" else "") + withStack(),
                    LogLevel.DEBUG
                )
                chain.proceed()
            }
            frameworkHooked = true
            module.logMessage(
                TAG, SUB_TAG,
                "framework hook OK: Activity.setRequestedOrientation", LogLevel.INFO
            )
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "framework hook FAIL: $t", LogLevel.WARN
            )
        }
    }

    /**
     * 横屏页 onCreate：主动下发一次 {@code 6}。
     *
     * <p>manifest 的 {@code userLandscape(11)} 是系统在创建 Activity 时直接
     * 套用的，<b>不经过</b> {@code setRequestedOrientation}，所以上面的 hook
     * 拦不到它——必须在 onCreate 里显式覆盖一次，否则方向停在 11、锁定态下不转。
     */
    @Synchronized
    private fun installLandHooks(appLoader: ClassLoader?) {
        if (landHooked || appLoader == null) {
            return
        }
        try {
            val land = Class.forName(LAND_ACTIVITY, false, appLoader)
            val onCreate = land.getDeclaredMethod("onCreate", Bundle::class.java)
            module.hook(onCreate).intercept { chain ->
                val r = chain.proceed()
                val a = chain.thisObject
                if (a is Activity) {
                    try {
                        val before = a.requestedOrientation
                        a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        module.logMessage(
                            TAG,
                            SUB_TAG,
                            "land onCreate: $before -> SENSOR_LANDSCAPE(6) @ " +
                                a.javaClass.simpleName,
                            LogLevel.DEBUG
                        )
                    } catch (t: Throwable) {
                        module.logMessage(TAG, SUB_TAG, "land onCreate set(6) FAIL: $t", LogLevel.ERROR)
                    }
                }
                r
            }
            module.logMessage(TAG, SUB_TAG, "land hook OK: onCreate", LogLevel.INFO)

            landHooked = true
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "land hook FAIL: $t", LogLevel.WARN)
        }
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private fun name(o: Any?): String = o?.javaClass?.name ?: "null"

    /** [DEBUG] 关闭时返回空串，日志保持单行干净；开启时返回 {@code " | <栈>"}。 */
    private fun withStack(): String {
        if (!DEBUG) {
            return ""
        }
        val s = stack()
        return if (s.isEmpty()) "" else " | $s"
    }

    /**
     * 取调用栈（跳过本模块与 libxposed 框架帧）。
     *
     * <p>两处坑：
     * - 深度只给 5 帧会正好停在 {@code AbsActivity.finish}，抓不到真正的调用者；
     * - 本模块经 R8 混淆后包名被剥掉（类变成 {@code a}/{@code l2}/{@code n}），
     *   按包名前缀跳过失效，hook 框架帧 {@code intercept}/{@code proceed}
     *   会白白吃掉预算 —— 所以按方法名跳过。
     */
    private fun stack(): String {
        return try {
            val st = Throwable().stackTrace
            val sb = StringBuilder()
            var n = 0
            var i = 1
            while (i < st.size && n < 25) {
                val cn = st[i].className
                val mn = st[i].methodName
                if (cn.startsWith("io.github.libxposed") ||
                    cn.startsWith(BuildConfig.APPLICATION_ID) ||
                    "intercept" == mn ||
                    "proceed" == mn
                ) {
                    i++
                    continue
                }
                val dot = cn.lastIndexOf('.')
                val shortName = if (dot >= 0) cn.substring(dot + 1) else cn
                sb.append(shortName).append('.').append(mn)
                    .append(':').append(st[i].lineNumber).append(" <- ")
                n++
                i++
            }
            sb.toString()
        } catch (t: Throwable) {
            "(stack err $t)"
        }
    }
}
