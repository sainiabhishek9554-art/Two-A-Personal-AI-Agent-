package com.Two.assistant.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import com.Two.assistant.safety.MoneyBlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

data class UiElementSummary(
    val index: Int,
    val text: String,
    val description: String,
    val hint: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checked: Boolean?,
    val centerX: Int,
    val centerY: Int
)

data class RichScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val elements: List<UiElementSummary>
) {
    fun toSummaryString(): String {
        val obj = JSONObject().apply {
            put("package_name", packageName)
            if (appLabel.isNotBlank()) put("app_name", appLabel)
            put("screen_size", "${screenWidth}x${screenHeight}")
            val arr = JSONArray()
            for (el in elements) {
                arr.put(JSONObject().apply {
                    put("i", el.index)
                    if (el.text.isNotBlank()) put("text", el.text)
                    if (el.description.isNotBlank() && el.description != el.text) put("desc", el.description)
                    if (el.hint.isNotBlank()) put("hint", el.hint)
                    if (el.viewId.isNotBlank()) put("id", el.viewId)
                    if (el.clickable) put("clickable", true)
                    if (el.editable) put("editable", true)
                    if (el.scrollable) put("scrollable", true)
                    el.checked?.let { put("checked", it) }
                    put("xy", "${el.centerX},${el.centerY}")
                })
            }
            put("elements", arr)
        }
        return obj.toString()
    }
}

class AccessibilityScreenDriver(private val service: TwoAccessibilityService) : ScreenDriver {

    companion object {
        @Volatile
        private var lastSnapshotElements: List<UiElementSummary> = emptyList()
    }

    private fun screenBounds(): Pair<Int, Int> {
        val dm = service.resources.displayMetrics
        return dm.widthPixels.coerceAtLeast(1080) to dm.heightPixels.coerceAtLeast(1920)
    }

    override suspend fun waitForWindow(targetPackage: String, timeoutMs: Long): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < timeoutMs) {
            val roots = service.getRootNodes()
            if (roots.any { it.packageName?.toString() == targetPackage }) {
                return true
            }
            delay(250)
        }
        return false
    }

    fun readRichScreenSnapshot(maxElements: Int = 90): RichScreenSnapshot? {
        if (service.isCurrentScreenBlockedBySafety()) return null
        val roots = service.getRootNodes()
        if (roots.isEmpty()) return null

        val primaryPkg = roots.first().packageName?.toString() ?: ""
        val appLabel = try {
            val pm = service.packageManager
            val info = pm.getApplicationInfo(primaryPkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            ""
        }

        val (screenW, screenH) = screenBounds()
        val elements = mutableListOf<UiElementSummary>()
        val seenKeys = HashSet<String>()
        val rect = Rect()

        fun traverse(node: AccessibilityNodeInfo, depth: Int, inClickableParent: Boolean) {
            if (depth > 26 || elements.size >= maxElements) return
            if (!node.isVisibleToUser) return

            val isPass = node.isPassword
            val rawText = if (isPass) "[HIDDEN_PASSWORD]" else (node.text?.toString()?.trim() ?: "")
            val rawDesc = if (isPass) "" else (node.contentDescription?.toString()?.trim() ?: "")
            val rawHint = if (!isPass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim() ?: ""
            } else {
                ""
            }
            val shortId = node.viewIdResourceName?.substringAfterLast('/')?.trim() ?: ""
            val clickable = node.isClickable || inClickableParent
            val editable = node.isEditable
            val scrollable = node.isScrollable

            val hasMeaning = rawText.isNotBlank() || rawDesc.isNotBlank() || rawHint.isNotBlank() ||
                editable || (node.isClickable && shortId.isNotBlank())

            if (hasMeaning) {
                node.getBoundsInScreen(rect)
                val cx = rect.centerX().coerceIn(0, screenW)
                val cy = rect.centerY().coerceIn(0, screenH)
                if (rect.width() > 0 && rect.height() > 0) {
                    val dedupKey = "$rawText|$rawDesc|$rawHint|$shortId|$cx,$cy"
                    if (seenKeys.add(dedupKey)) {
                        elements.add(
                            UiElementSummary(
                                index = elements.size + 1,
                                text = rawText.take(90),
                                description = rawDesc.take(90),
                                hint = rawHint.take(60),
                                viewId = shortId.take(40),
                                className = node.className?.toString()?.substringAfterLast('.') ?: "",
                                clickable = clickable,
                                editable = editable,
                                scrollable = scrollable,
                                checked = if (node.isCheckable) node.isChecked else null,
                                centerX = cx,
                                centerY = cy
                            )
                        )
                    }
                }
            }

            val childClickableContext = node.isClickable || inClickableParent
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                traverse(child, depth + 1, childClickableContext)
            }
        }

        for (r in roots) {
            traverse(r, 0, false)
        }

        lastSnapshotElements = elements
        return RichScreenSnapshot(
            packageName = primaryPkg,
            appLabel = appLabel,
            screenWidth = screenW,
            screenHeight = screenH,
            elements = elements
        )
    }

    override suspend fun typeText(text: String, targetFragment: String?, submit: Boolean): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        if (MoneyBlock.isBlockedAction(text) || MoneyBlock.isBlockedAction(targetFragment ?: "")) {
            return ScreenActionResult.BLOCKED_BY_SAFETY
        }

        var roots = service.getRootNodes()
        if (roots.isEmpty()) return ScreenActionResult.FAILED

        var editable = findBestEditableNode(roots, targetFragment)
        // If no editable field is visible yet and caller named a target (e.g. "Search"), click it to open input
        if (editable == null && !targetFragment.isNullOrBlank()) {
            val (clickRes, _) = clickTarget(targetFragment, longPress = false)
            if (clickRes == ScreenActionResult.OK) {
                delay(450L)
                roots = service.getRootNodes()
                editable = findBestEditableNode(roots, targetFragment) ?: findBestEditableNode(roots, null)
            }
        }
        // Fallback: if still null and user wants to type into Search, try clicking common Search button
        if (editable == null && targetFragment.isNullOrBlank()) {
            val (clickRes, _) = clickTarget("Search", longPress = false)
            if (clickRes == ScreenActionResult.OK) {
                delay(450L)
                roots = service.getRootNodes()
                editable = findBestEditableNode(roots, null)
            }
        }

        if (editable == null) return ScreenActionResult.NOT_FOUND

        editable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        delay(120L)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        var setOk = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!setOk) {
            // Tap center of editable node and retry ACTION_SET_TEXT
            val rect = Rect()
            editable.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                gestureTap(rect.centerX().toFloat(), rect.centerY().toFloat())
                delay(200L)
                setOk = editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }

        if (setOk && submit) {
            delay(200L)
            var submitted = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                submitted = editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            }
            if (!submitted) {
                val (btnRes, _) = clickTarget("Search", longPress = false)
                if (btnRes != ScreenActionResult.OK) {
                    clickTarget("Send", longPress = false)
                }
            }
        }

        return if (setOk) ScreenActionResult.OK else ScreenActionResult.FAILED
    }

    override suspend fun clickText(text: String): ScreenActionResult {
        return clickTarget(text, longPress = false).first
    }

    suspend fun clickTarget(target: String, longPress: Boolean = false): Pair<ScreenActionResult, String> {
        if (service.isCurrentScreenBlockedBySafety()) {
            return ScreenActionResult.BLOCKED_BY_SAFETY to MoneyBlock.BLOCKED_MESSAGE
        }
        val query = target.trim()
        if (query.isBlank()) {
            return ScreenActionResult.NOT_FOUND to "Empty click target."
        }
        if (MoneyBlock.isBlockedAction(query)) {
            return ScreenActionResult.BLOCKED_BY_SAFETY to MoneyBlock.BLOCKED_MESSAGE
        }

        // Check if target references an element index from recent read_screen (e.g., "4" or "#4")
        val indexMatch = Regex("""^#?(\d+)$""").matchEntire(query)
        if (indexMatch != null) {
            val idx = indexMatch.groupValues[1].toIntOrNull()
            val cached = lastSnapshotElements.firstOrNull { it.index == idx }
            if (cached != null) {
                val tapRes = if (longPress) {
                    gestureLongPress(cached.centerX.toFloat(), cached.centerY.toFloat())
                } else {
                    gestureTap(cached.centerX.toFloat(), cached.centerY.toFloat())
                }
                val label = cached.text.ifBlank { cached.description }.ifBlank { "#${cached.index}" }
                return tapRes to if (tapRes == ScreenActionResult.OK) "Tapped '$label' at (${cached.centerX}, ${cached.centerY})." else "Failed to tap '$label'."
            }
        }

        val roots = service.getRootNodes()
        if (roots.isEmpty()) return ScreenActionResult.FAILED to "No active screen window."

        val matched = findBestMatchingNode(roots, query)
            ?: return ScreenActionResult.NOT_FOUND to "No element matching '$target' is visible on screen."

        val matchedLabel = (matched.text?.toString()?.takeIf { it.isNotBlank() }
            ?: matched.contentDescription?.toString()?.takeIf { it.isNotBlank() }
            ?: target).take(60)

        if (MoneyBlock.isBlockedAction(matchedLabel)) {
            return ScreenActionResult.BLOCKED_BY_SAFETY to MoneyBlock.BLOCKED_MESSAGE
        }

        // 1) Try native accessibility click / long_click walking up clickable ancestors
        var curr: AccessibilityNodeInfo? = matched
        var steps = 0
        while (curr != null && steps < 6) {
            if (longPress && curr.isLongClickable) {
                if (curr.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                    return ScreenActionResult.OK to "Long-pressed '$matchedLabel'."
                }
            } else if (!longPress && curr.isClickable) {
                if (curr.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return ScreenActionResult.OK to "Clicked '$matchedLabel'."
                }
            }
            curr = curr.parent
            steps++
        }

        // 2) Fallback: dispatch real touch gesture at element's screen bounds center
        val rect = Rect()
        matched.getBoundsInScreen(rect)
        if (rect.width() > 0 && rect.height() > 0) {
            val cx = rect.centerX().toFloat()
            val cy = rect.centerY().toFloat()
            val gRes = if (longPress) gestureLongPress(cx, cy) else gestureTap(cx, cy)
            if (gRes == ScreenActionResult.OK) {
                return ScreenActionResult.OK to "${if (longPress) "Long-pressed" else "Tapped"} '$matchedLabel'."
            }
        }

        return ScreenActionResult.FAILED to "Found '$matchedLabel' but could not activate it."
    }

    override suspend fun clickById(idFragment: String): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        val roots = service.getRootNodes()
        if (roots.isEmpty()) return ScreenActionResult.FAILED
        for (root in roots) {
            val target = findNodeByIdFragment(root, idFragment) ?: continue
            var curr: AccessibilityNodeInfo? = target
            var steps = 0
            while (curr != null && steps < 5) {
                if (curr.isClickable && curr.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return ScreenActionResult.OK
                }
                curr = curr.parent
                steps++
            }
            val rect = Rect()
            target.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                return gestureTap(rect.centerX().toFloat(), rect.centerY().toFloat())
            }
        }
        return ScreenActionResult.NOT_FOUND
    }

    override suspend fun gestureTap(x: Float, y: Float): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return ScreenActionResult.UNSUPPORTED

        val path = Path().apply { moveTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f)) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        return dispatchAndAwaitGesture(gesture)
    }

    suspend fun gestureLongPress(x: Float, y: Float): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return ScreenActionResult.UNSUPPORTED

        val path = Path().apply { moveTo(x.coerceAtLeast(1f), y.coerceAtLeast(1f)) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 650))
            .build()
        return dispatchAndAwaitGesture(gesture)
    }

    suspend fun gestureSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320L): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return ScreenActionResult.UNSUPPORTED

        val path = Path().apply {
            moveTo(x1.coerceAtLeast(1f), y1.coerceAtLeast(1f))
            lineTo(x2.coerceAtLeast(1f), y2.coerceAtLeast(1f))
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        return dispatchAndAwaitGesture(gesture)
    }

    private suspend fun dispatchAndAwaitGesture(gesture: GestureDescription): ScreenActionResult {
        val result = withTimeoutOrNull(1800L) {
            suspendCancellableCoroutine { cont ->
                val accepted = service.dispatchGesture(
                    gesture,
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                    null
                )
                if (!accepted && cont.isActive) {
                    cont.resume(false)
                }
            }
        }
        return if (result == true) ScreenActionResult.OK else ScreenActionResult.FAILED
    }

    override suspend fun scroll(directionDown: Boolean): ScreenActionResult {
        return scrollDirection(if (directionDown) "down" else "up", times = 1)
    }

    suspend fun scrollDirection(direction: String, times: Int = 1): ScreenActionResult {
        if (service.isCurrentScreenBlockedBySafety()) return ScreenActionResult.BLOCKED_BY_SAFETY
        val dir = direction.trim().lowercase(Locale.ROOT)
        val count = times.coerceIn(1, 5)
        val (w, h) = screenBounds()
        var anyOk = false

        for (step in 0 until count) {
            var stepOk = false
            val roots = service.getRootNodes()

            if (dir == "down" || dir == "up") {
                val action = if (dir == "down") {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                val scrollables = mutableListOf<AccessibilityNodeInfo>()
                for (r in roots) collectScrollableNodes(r, scrollables, 0)
                // Prefer the largest scrollable container
                val rect = Rect()
                val sorted = scrollables.sortedByDescending { node ->
                    node.getBoundsInScreen(rect)
                    rect.width().toLong() * rect.height().toLong()
                }
                for (sc in sorted) {
                    if (sc.performAction(action)) {
                        stepOk = true
                        break
                    }
                }
            }

            // Fallback (or horizontal swipe): dispatch physical touch swipe gesture
            if (!stepOk) {
                val cx = w * 0.5f
                val cy = h * 0.52f
                val res = when (dir) {
                    "down" -> gestureSwipe(cx, h * 0.75f, cx, h * 0.25f, 320L)
                    "up" -> gestureSwipe(cx, h * 0.28f, cx, h * 0.78f, 320L)
                    "left" -> gestureSwipe(w * 0.85f, cy, w * 0.15f, cy, 280L)
                    "right" -> gestureSwipe(w * 0.15f, cy, w * 0.85f, cy, 280L)
                    else -> gestureSwipe(cx, h * 0.75f, cx, h * 0.25f, 320L)
                }
                stepOk = (res == ScreenActionResult.OK)
            }

            if (stepOk) anyOk = true
            if (step < count - 1) delay(280L)
        }

        return if (anyOk) ScreenActionResult.OK else ScreenActionResult.FAILED
    }

    suspend fun performGlobalNavigation(action: String): Boolean {
        val globalId = when (action.trim().lowercase(Locale.ROOT)) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents", "recent", "overview" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications", "notification_shade" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "power_dialog" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            "lock_screen" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
            } else {
                return false
            }
            else -> return false
        }
        return service.performGlobalAction(globalId)
    }

    override suspend fun pressBack(): Boolean {
        return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    override suspend fun pressHome(): Boolean {
        return service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }

    override fun getObservation(): ScreenObservation? {
        val snap = readRichScreenSnapshot(maxElements = 40) ?: return null
        val labels = snap.elements.mapNotNull { el ->
            el.text.ifBlank { el.description }.ifBlank { null }
        }
        return ScreenObservation(
            packageName = snap.packageName,
            visibleLabels = labels,
            isEditablePresent = snap.elements.any { it.editable }
        )
    }

    private fun collectScrollableNodes(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (depth > 20) return
        if (!node.isVisibleToUser) return
        if (node.isScrollable) out.add(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectScrollableNodes(child, out, depth + 1)
        }
    }

    private fun findBestEditableNode(roots: List<AccessibilityNodeInfo>, fragment: String?): AccessibilityNodeInfo? {
        val frag = fragment?.trim()?.lowercase(Locale.ROOT) ?: ""
        val editables = mutableListOf<AccessibilityNodeInfo>()

        fun collect(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 22) return
            if (!node.isVisibleToUser) return
            if (node.isEditable) editables.add(node)
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                collect(child, depth + 1)
            }
        }

        for (r in roots) {
            r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
                if (focused.isEditable && focused.isVisibleToUser && frag.isBlank()) {
                    return focused
                }
            }
            collect(r, 0)
        }

        if (editables.isEmpty()) return null
        if (frag.isNotBlank()) {
            editables.firstOrNull { node ->
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.lowercase(Locale.ROOT) ?: "" else ""
                val txt = node.text?.toString()?.lowercase(Locale.ROOT) ?: ""
                val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT) ?: ""
                val vid = node.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""
                hint.contains(frag) || txt.contains(frag) || desc.contains(frag) || vid.contains(frag)
            }?.let { return it }
        }
        return editables.firstOrNull { it.isFocused } ?: editables.first()
    }

    private fun findBestMatchingNode(roots: List<AccessibilityNodeInfo>, query: String): AccessibilityNodeInfo? {
        val q = query.trim().lowercase(Locale.ROOT)
        val candidates = mutableListOf<Pair<Int, AccessibilityNodeInfo>>()

        fun scoreNode(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 26 || !node.isVisibleToUser) return

            val fields = listOfNotNull(
                node.text?.toString()?.trim(),
                node.contentDescription?.toString()?.trim(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim() else null,
                node.viewIdResourceName?.substringAfterLast('/')?.trim()
            )

            var bestScore = 0
            for (f in fields) {
                val fl = f.lowercase(Locale.ROOT)
                val s = when {
                    fl == q -> 100
                    fl.startsWith(q) -> 80
                    fl.contains(q) -> 60
                    else -> 0
                }
                if (s > bestScore) bestScore = s
            }
            if (bestScore > 0) {
                // Boost clickable nodes or nodes inside clickable rows
                val bonus = if (node.isClickable) 10 else 0
                candidates.add((bestScore + bonus) to node)
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scoreNode(child, depth + 1)
            }
        }

        for (r in roots) {
            scoreNode(r, 0)
        }

        return candidates.maxByOrNull { it.first }?.second
    }

    private fun findNodeByIdFragment(root: AccessibilityNodeInfo, fragment: String): AccessibilityNodeInfo? {
        val viewId = root.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""
        if (viewId.contains(fragment.lowercase(Locale.ROOT)) && root.isVisibleToUser) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val res = findNodeByIdFragment(child, fragment)
            if (res != null) return res
        }
        return null
    }
}
