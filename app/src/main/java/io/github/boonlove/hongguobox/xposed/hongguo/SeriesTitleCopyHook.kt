package io.github.boonlove.hongguobox.xposed.hongguo

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Toast
import io.github.boonlove.hongguobox.xposed.HookEntry
import io.github.boonlove.hongguobox.xposed.LogLevel
import io.github.boonlove.hongguobox.xposed.TAG
import io.github.boonlove.hongguobox.xposed.logMessage
import io.github.libxposed.api.XposedModule
import java.util.WeakHashMap
import kotlin.math.sqrt

/**
 * 红果短剧详情页 hook：点按剧名文本复制剧名。
 *
 * <p>实现全部基于 MT 反编译得到的混淆映射，只 hook 红果自己的具体方法，
 * 不拦截 App 原生逻辑、不改变任何原有行为：
 * <ol>
 *   <li><b>宿主触摸</b>：承载「剧名 + 全xx集」信息面板的是 KMP 全屏 Compose 容器
 *       {@code com.dragon.read.component.shortvideo.impl.seriesdetail.kmp.z3}
 *       （{@code BaseKmpSeriesDetailFragment#c} 的字段类型，内部 addView 了 {@code ComposeView}），
 *       该容器重写了 {@code dispatchTouchEvent(MotionEvent)}，hook 它做点按判定；</li>
 *   <li><b>剧名取值</b>：hook 详情页状态构建方法
 *       {@code com.dragon.read.component.shortvideo.impl.seriesdetail.kmp.g0#p(VideoDetailModel,int,q3) -> b4}
 *       （日志名 {@code AndroidSeriesDetailStateAdapter}），其入参
 *       {@code VideoDetailModel#getEpisodesTitle()} 就是信息面板展示的剧名，
 *       因此不再依赖「全xx集」文本启发式来猜剧名；</li>
 *   <li><b>命中判定</b>：读宿主内 {@code AndroidComposeView} 的语义树，取剧名节点在根坐标系的矩形，
 *       只有点按落在该矩形内才复制，其余区域不复制。</li>
 * </ol>
 *
 * <p>相关混淆映射（v7.4.3.32）：
 * {@code AndroidComposeView.getSemanticsOwner() -> ...semantics.w}，
 * 根节点 {@code w.a() -> ...semantics.t}，子节点 {@code t.i(ZZZ)}，配置 {@code t.j() -> ...semantics.n}，
 * 属性键 {@code ...semantics.z}（其 name 在字段 {@code a}），
 * 节点在根坐标系的矩形 {@code t.g() -> ...geometry.Rect}（字段 a/b/c/d = left/top/right/bottom）。
 */
object SeriesTitleCopyHook : HookEntry {
    private const val SUB_TAG = "SeriesTitleCopyHook"

    // ------------------------------------------------------------------
    // 混淆映射（MT 反编译 v7.4.3.32 / 红果国际版 7.4.3.32）
    // ------------------------------------------------------------------

    /** 承载详情页信息面板的宿主容器（重写了 dispatchTouchEvent）。 */
    private const val HOST_VIEW_CLASS =
        "com.dragon.read.component.shortvideo.impl.seriesdetail.kmp.z3"

    /** 宿主的点按入口方法。 */
    private const val HOST_TOUCH_METHOD = "dispatchTouchEvent"

    /** 详情页状态构建类（AndroidSeriesDetailStateAdapter）。 */
    private const val STATE_ADAPTER_CLASS =
        "com.dragon.read.component.shortvideo.impl.seriesdetail.kmp.g0"

    /** 详情页状态构建方法：p(VideoDetailModel, int, q3) -> b4。 */
    private const val STATE_BUILD_METHOD = "p"

    /** 状态构建方法的入参个数，用于按映射定位重载。 */
    private const val STATE_BUILD_ARG_COUNT = 3

    /** 剧名 getter（继承自 BaseVideoDetailModel#episodesTitle）。 */
    private const val TITLE_GETTER = "getEpisodesTitle"

    private const val HOOK_ID_TOUCH = "series_title_host_touch"

    private const val HOOK_ID_TITLE = "series_title_state_build"

    /** 点按判定阈值：按下到抬起的最大时长。 */
    private const val TAP_MAX_MS = 300L

    /** 剧集数文本：已完结「全110集」/ 连载中「更新至xxx集 · …」。 */
    private val EPISODE_REGEX = Regex("(全|更新至)\\s*\\d+\\s*集")

    /** 最近一次详情页状态构建时取到的剧名（来自 App 自己的状态构建方法）。 */
    @Volatile
    private var latestTitle: String? = null

    /** 每个宿主容器的触摸按下状态。 */
    private val touchStates = WeakHashMap<View, TouchState>()

    private class TouchState {
        var downTime = 0L
        var downX = 0f
        var downY = 0f
        var triggered = false
    }

    override fun install(module: XposedModule, classLoader: ClassLoader) {
        module.logMessage(TAG, SUB_TAG, "SeriesTitleCopyHook install", LogLevel.INFO)
        hookHostTouch(module, classLoader)
        hookTitleProvider(module, classLoader)
    }

    // ------------------------------------------------------------------
    // Hook 1：宿主容器的触摸入口（长按判定）
    // ------------------------------------------------------------------

    private fun hookHostTouch(module: XposedModule, classLoader: ClassLoader) {
        try {
            val cls = Class.forName(HOST_VIEW_CLASS, false, classLoader)
            val m = cls.getDeclaredMethod(HOST_TOUCH_METHOD, MotionEvent::class.java)
            module.hook(m)
                .setId(HOOK_ID_TOUCH)
                .intercept { chain ->
                    val view = chain.thisObject as? View
                    val event = chain.getArg(0) as? MotionEvent
                    // 在 proceed 前取出需要的字段，避免事件被回收
                    val action = event?.actionMasked ?: -1
                    val rawX = event?.rawX ?: 0f
                    val rawY = event?.rawY ?: 0f
                    val now = SystemClock.uptimeMillis()
                    val result = chain.proceed()
                    if (view != null && event != null) {
                        handleTouch(module, view, action, rawX, rawY, now)
                    }
                    result
                }
            module.logMessage(TAG, SUB_TAG, "hook OK: ${cls.name}.$HOST_TOUCH_METHOD", LogLevel.INFO)
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "hook FAIL: $HOST_VIEW_CLASS.$HOST_TOUCH_METHOD -> $t", LogLevel.WARN
            )
        }
    }

    // ------------------------------------------------------------------
    // Hook 2：详情页状态构建（取剧名）
    // ------------------------------------------------------------------

    private fun hookTitleProvider(module: XposedModule, classLoader: ClassLoader) {
        try {
            val cls = Class.forName(STATE_ADAPTER_CLASS, false, classLoader)
            val m = cls.declaredMethods.firstOrNull {
                it.name == STATE_BUILD_METHOD &&
                    it.parameterTypes.size == STATE_BUILD_ARG_COUNT
            }
            if (m == null) {
                module.logMessage(
                    TAG, SUB_TAG,
                    "hook FAIL: $STATE_BUILD_METHOD not found in ${cls.name}", LogLevel.WARN
                )
                return
            }
            module.hook(m)
                .setId(HOOK_ID_TITLE)
                .intercept { chain ->
                    val model = chain.getArg(0)
                    val result = chain.proceed()
                    captureTitle(module, model)
                    result
                }
            module.logMessage(TAG, SUB_TAG, "hook OK: ${cls.name}.$STATE_BUILD_METHOD", LogLevel.INFO)
        } catch (t: Throwable) {
            module.logMessage(
                TAG, SUB_TAG,
                "hook FAIL: $STATE_ADAPTER_CLASS.$STATE_BUILD_METHOD -> $t", LogLevel.WARN
            )
        }
    }

    /** 从状态构建方法的入参 VideoDetailModel 上取剧名。 */
    private fun captureTitle(module: XposedModule, model: Any?) {
        if (model == null) return
        val title = try {
            (model.javaClass.getMethod(TITLE_GETTER).invoke(model) as? String)?.trim()
        } catch (_: Throwable) {
            null
        }
        if (title.isNullOrBlank()) return
        if (title != latestTitle) {
            latestTitle = title
            module.logMessage(TAG, SUB_TAG, "title from state: $title", LogLevel.DEBUG)
        }
    }

    // ------------------------------------------------------------------
    // 点按判定
    // ------------------------------------------------------------------

    private fun handleTouch(
        module: XposedModule,
        view: View,
        action: Int,
        rawX: Float,
        rawY: Float,
        now: Long
    ) {
        val state = synchronized(touchStates) {
            touchStates.getOrPut(view) { TouchState() }
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                state.downTime = now
                state.downX = rawX
                state.downY = rawY
                state.triggered = false
            }

            MotionEvent.ACTION_UP -> {
                val duration = now - state.downTime
                val dx = rawX - state.downX
                val dy = rawY - state.downY
                val dist = sqrt(dx * dx + dy * dy)
                val slop = ViewConfiguration.get(view.context).scaledTouchSlop.toFloat()
                val tap = duration <= TAP_MAX_MS && dist <= slop
                if (tap) {
                    module.logMessage(
                        TAG, SUB_TAG,
                        "UP dur=$duration dist=${dist.toInt()} slop=${slop.toInt()} " +
                            "view=${view.javaClass.name}",
                        LogLevel.DEBUG
                    )
                }
                if (!state.triggered && tap) {
                    state.triggered = true
                    tryCopyTitle(module, view, state.downX, state.downY)
                }
            }

            MotionEvent.ACTION_CANCEL -> state.triggered = false
        }
    }

    // ------------------------------------------------------------------
    // 复制剧名
    // ------------------------------------------------------------------

    private fun tryCopyTitle(module: XposedModule, hostView: View, downX: Float, downY: Float) {
        val composeView = findComposeHost(hostView)
        if (composeView == null) {
            module.logMessage(TAG, SUB_TAG, "tap: compose host not found", LogLevel.DEBUG)
            return
        }
        val nodes = collectSemantics(module, composeView) ?: return

        val captured = latestTitle
        val titleNode = locateTitleNode(nodes, captured)
        if (titleNode == null) {
            module.logMessage(TAG, SUB_TAG, "tap: title node not found", LogLevel.DEBUG)
            return
        }

        val rect = nodeBoundsInRoot(titleNode.node)
        val loc = IntArray(2)
        composeView.getLocationOnScreen(loc)
        val localX = downX - loc[0]
        val localY = downY - loc[1]
        val pad = 4f * composeView.resources.displayMetrics.density

        if (rect == null || rect[2] <= rect[0] || rect[3] <= rect[1]) {
            module.logMessage(TAG, SUB_TAG, "tap: title rect unknown, skip copy", LogLevel.DEBUG)
            return
        }
        val inside = localX >= rect[0] - pad && localX <= rect[2] + pad &&
            localY >= rect[1] - pad && localY <= rect[3] + pad
        module.logMessage(
            TAG, SUB_TAG,
            "tap at (${localX.toInt()}, ${localY.toInt()}) titleRect=" +
                "[${rect[0].toInt()}, ${rect[1].toInt()}, ${rect[2].toInt()}, ${rect[3].toInt()}] hit=$inside",
            LogLevel.DEBUG
        )
        if (!inside) return

        copyToClipboard(module, composeView.context, captured ?: titleNode.text.trim())
    }

    /** 在宿主容器里找 Compose 宿主视图（AndroidComposeView，具备 getSemanticsOwner）。 */
    private fun findComposeHost(root: View, depth: Int = 0): View? {
        if (depth > 20) return null
        if (root.javaClass.methods.any { it.name == "getSemanticsOwner" }) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val child = root.getChildAt(i) ?: continue
                findComposeHost(child, depth + 1)?.let { return it }
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // 语义树：取剧名节点
    // ------------------------------------------------------------------

    private class SemNode(val text: String, val node: Any)

    private fun collectSemantics(module: XposedModule, composeView: View): List<SemNode>? {
        return try {
            val owner = composeView.javaClass.getMethod("getSemanticsOwner").invoke(composeView)
                ?: return null
            val root = owner.javaClass.getDeclaredMethod("a")
                .apply { isAccessible = true }
                .invoke(owner) ?: return null

            val nodes = ArrayList<SemNode>()
            collectNodes(root, nodes, 0)
            if (nodes.isEmpty()) return null
            module.logMessage(TAG, SUB_TAG, "compose texts: ${nodes.map { it.text }}", LogLevel.DEBUG)
            nodes
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "semantics FAIL: $t", LogLevel.WARN)
            null
        }
    }

    /**
     * 定位剧名节点：优先「全xx集」锚点相邻文本，并用状态构建方法给出的剧名做精确匹配；
     * 语义顺序为「剧名 → 全xx集」。
     */
    private fun locateTitleNode(nodes: List<SemNode>, captured: String?): SemNode? {
        val epIndex = nodes.indexOfFirst { EPISODE_REGEX.containsMatchIn(it.text) }
        if (epIndex >= 0) {
            val candidates = ArrayList<SemNode>(2)
            for (j in intArrayOf(epIndex - 1, epIndex + 1)) {
                nodes.getOrNull(j)?.let { candidates.add(it) }
            }
            if (captured != null) {
                candidates.firstOrNull { it.text.trim() == captured }?.let { return it }
            }
            candidates.firstOrNull { isTitleLike(it.text) }?.let { return it }
        }
        if (captured != null) {
            // 已完结/连载文案缺失时，退回按剧名精确匹配（注意页头标题文本相同，取靠前者）
            return nodes.firstOrNull { it.text.trim() == captured }
        }
        return nodes.firstOrNull { isTitleLike(it.text) }
    }

    private fun isTitleLike(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val t = text.trim()
        if (t.length < 3) return false
        if (EPISODE_REGEX.containsMatchIn(t)) return false
        return t.any { it.isLetter() || it.code > 0x2E80 }
    }

    private fun collectNodes(node: Any, out: MutableList<SemNode>, depth: Int) {
        if (depth > 200) return
        val cls = node.javaClass
        val text = nodeText(cls, node)
        if (!text.isNullOrBlank()) out.add(SemNode(text, node))

        val children = try {
            val m = cls.getDeclaredMethod(
                "i",
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE,
                java.lang.Boolean.TYPE
            )
            m.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (m.invoke(node, false, false, false) as? List<Any?>)?.filterNotNull()
        } catch (_: Throwable) {
            null
        } ?: return

        for (child in children) {
            collectNodes(child, out, depth + 1)
        }
    }

    private fun nodeText(cls: Class<*>, node: Any): String? {
        val config = try {
            cls.getDeclaredMethod("j").apply { isAccessible = true }.invoke(node)
        } catch (_: Throwable) {
            null
        } ?: return null
        if (config !is Iterable<*>) return null

        val sb = StringBuilder()
        for (entry in config) {
            val e = entry as? Map.Entry<*, *> ?: continue
            val keyName = keyName(e.key) ?: continue
            if (keyName != "Text" && keyName != "EditableText" && keyName != "ContentDescription") {
                continue
            }
            val value = valueToText(e.value)
            if (!value.isNullOrBlank()) {
                if (sb.isNotEmpty()) sb.append(' ')
                sb.append(value)
            }
        }
        return sb.toString()
    }

    private fun keyName(key: Any?): String? {
        if (key == null) return null
        try {
            val f = key.javaClass.getDeclaredField("a")
            f.isAccessible = true
            return f.get(key) as? String
        } catch (_: Throwable) {
        }
        return try {
            key.javaClass.getMethod("getName").invoke(key) as? String
        } catch (_: Throwable) {
            null
        }
    }

    private fun valueToText(value: Any?): String? {
        return when (value) {
            null -> null
            is CharSequence -> value.toString()
            is Iterable<*> -> {
                val sb = StringBuilder()
                for (el in value) {
                    val s = elementToText(el)
                    if (!s.isNullOrBlank()) {
                        if (sb.isNotEmpty()) sb.append(' ')
                        sb.append(s)
                    }
                }
                sb.toString()
            }

            else -> elementToText(value)
        }
    }

    private fun elementToText(el: Any?): String? {
        if (el == null) return null
        if (el is CharSequence) return el.toString()
        val name = el.javaClass.name
        if (name.contains("AnnotatedString")) {
            try {
                (el.javaClass.getMethod("getText").invoke(el) as? String)?.let { return it }
            } catch (_: Throwable) {
            }
            try {
                val f = el.javaClass.getDeclaredField("text")
                f.isAccessible = true
                (f.get(el) as? CharSequence)?.toString()?.let { return it }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    /**
     * 取语义节点在 Compose 根（即 AndroidComposeView 本地坐标系）中的矩形，返回
     * {@code [left, top, right, bottom]}。对应 {@code SemanticsNode.g() -> Rect}。
     */
    private fun nodeBoundsInRoot(node: Any): FloatArray? {
        return try {
            val m = node.javaClass.getDeclaredMethod("g").apply { isAccessible = true }
            val rect = m.invoke(node) ?: return null
            val rc = rect.javaClass
            fun field(name: String): Float {
                val f = rc.getDeclaredField(name).apply { isAccessible = true }
                return f.getFloat(rect)
            }
            floatArrayOf(field("a"), field("b"), field("c"), field("d"))
        } catch (t: Throwable) {
            null
        }
    }

    private fun copyToClipboard(module: XposedModule, context: Context, text: String) {
        try {
            val clipboard =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("series_title", text))
            Toast.makeText(context, "已复制剧名：$text", Toast.LENGTH_SHORT).show()
            module.logMessage(TAG, SUB_TAG, "copied title: $text", LogLevel.DEBUG)
        } catch (t: Throwable) {
            module.logMessage(TAG, SUB_TAG, "copy FAIL: $t", LogLevel.ERROR)
        }
    }
}
