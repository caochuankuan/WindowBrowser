package com.compose.windowbrowser

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.compose.windowbrowser.ui.theme.WindowBrowserTheme
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * 同步点击管理器
 */
object SyncClickManager {
    private val webViews = mutableListOf<WebView>()
    var syncEnabled = false
    private var isSyncing = false
    private val handler = Handler(Looper.getMainLooper())

    fun register(webView: WebView) {
        if (!webViews.contains(webView)) {
            webViews.add(webView)
        }
    }

    fun unregister(webView: WebView) {
        webViews.remove(webView)
    }

    fun onElementClicked(sourceWebView: WebView, elementInfo: String) {
        if (!syncEnabled || isSyncing) return
        isSyncing = true
        handler.post {
            webViews.forEach { targetWebView ->
                if (targetWebView != sourceWebView) {
                    val escapedInfo = elementInfo.replace("\\", "\\\\").replace("`", "\\`")
                    val js = SYNC_CLICK_TARGET_JS.replace("__INFO_PLACEHOLDER__", escapedInfo)
                    targetWebView.evaluateJavascript(js, null)
                }
            }
            handler.postDelayed({ isSyncing = false }, 500)
        }
    }
}

class SyncJsInterface(private val webView: WebView) {
    @JavascriptInterface
    fun onElementClicked(elementInfo: String) {
        SyncClickManager.onElementClicked(webView, elementInfo)
    }
}

class MultiWindowBrowserActivity : ComponentActivity() {

    private var lastVolumeUpTime = 0L
    private var lastVolumeDownTime = 0L
    private val doubleTapInterval = 500L
    private val showSettingsDialog = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, "双击音量+或音量-打开设置", Toast.LENGTH_LONG).show()
        setContent {
            WindowBrowserTheme {
                MultiWindowBrowserScreen(showSettingsDialog = showSettingsDialog)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val currentTime = System.currentTimeMillis()
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (currentTime - lastVolumeUpTime < doubleTapInterval) {
                    showSettingsDialog.value = true
                    lastVolumeUpTime = 0L
                    return true
                }
                lastVolumeUpTime = currentTime
                return true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (currentTime - lastVolumeDownTime < doubleTapInterval) {
                    showSettingsDialog.value = true
                    lastVolumeDownTime = 0L
                    return true
                }
                lastVolumeDownTime = currentTime
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}

data class WindowState(
    val url: String = "",
    val title: String = "空白页",
    val label: String = "" // 用户自定义窗口标签，为空则显示默认 "窗口X"
)

data class BrowserConfig(
    val isVerticalSplit: Boolean = true,
    val rememberState: Boolean = true,
    val syncMode: Boolean = false,
    val centerMode: Boolean = false, // C位模式
    val centerIndex: Int = 0, // 当前C位窗口的索引
    val windows: List<WindowState> = List(2) { WindowState() }
)

@Composable
fun MultiWindowBrowserScreen(
    showSettingsDialog: MutableState<Boolean>
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("multi_window_browser", Context.MODE_PRIVATE) }

    var config by remember { mutableStateOf(loadConfig(prefs)) }

    LaunchedEffect(config.syncMode) {
        SyncClickManager.syncEnabled = config.syncMode
    }

    var showUrlDialog by remember { mutableStateOf(false) }
    var editingWindowIndex by remember { mutableIntStateOf(-1) }
    var showTitleDialog by remember { mutableStateOf(false) }
    var editingTitleIndex by remember { mutableIntStateOf(-1) }

    // 设置弹窗
    if (showSettingsDialog.value) {
        SettingsDialog(
            currentSplitCount = config.windows.size,
            isVerticalSplit = config.isVerticalSplit,
            rememberState = config.rememberState,
            syncMode = config.syncMode,
            centerMode = config.centerMode,
            onDismiss = { showSettingsDialog.value = false },
            onConfirm = { newCount, isVertical, remember, sync, center ->
                val newWindows = if (newCount > config.windows.size) {
                    config.windows + List(newCount - config.windows.size) { WindowState() }
                } else {
                    config.windows.take(newCount)
                }
                val newCenterIndex = if (config.centerIndex >= newWindows.size) 0 else config.centerIndex
                config = config.copy(
                    isVerticalSplit = isVertical,
                    rememberState = remember,
                    syncMode = sync,
                    centerMode = center,
                    centerIndex = newCenterIndex,
                    windows = newWindows
                )
                saveConfig(prefs, config)
                showSettingsDialog.value = false
            }
        )
    }

    // URL 输入弹窗
    if (showUrlDialog && editingWindowIndex >= 0 && editingWindowIndex < config.windows.size) {
        UrlInputDialog(
            currentUrl = config.windows[editingWindowIndex].url,
            onDismiss = { showUrlDialog = false },
            onConfirm = { url ->
                val updatedWindows = config.windows.toMutableList()
                updatedWindows[editingWindowIndex] = updatedWindows[editingWindowIndex].copy(url = url)
                config = config.copy(windows = updatedWindows)
                saveConfig(prefs, config)
                showUrlDialog = false
            }
        )
    }

    // 标题编辑弹窗
    if (showTitleDialog && editingTitleIndex >= 0 && editingTitleIndex < config.windows.size) {
        TitleInputDialog(
            currentTitle = config.windows[editingTitleIndex].label.ifBlank { "窗口${editingTitleIndex + 1}" },
            onDismiss = { showTitleDialog = false },
            onConfirm = { label ->
                val updatedWindows = config.windows.toMutableList()
                updatedWindows[editingTitleIndex] = updatedWindows[editingTitleIndex].copy(label = label)
                config = config.copy(windows = updatedWindows)
                saveConfig(prefs, config)
                showTitleDialog = false
            }
        )
    }

    // 辅助函数：切换C位
    fun swapToCenter(index: Int) {
        if (index == config.centerIndex) return
        config = config.copy(centerIndex = index)
        saveConfig(prefs, config)
    }

    // 主布局
    Box(modifier = Modifier.fillMaxSize()) {
        when {
            config.windows.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("双击音量键打开设置添加窗口", color = Color.Gray)
                }
            }
            // C位模式
            config.centerMode && config.windows.size > 1 -> {
                CenterModeLayout(
                    config = config,
                    isVerticalSplit = config.isVerticalSplit,
                    onUrlClick = { index ->
                        editingWindowIndex = index
                        showUrlDialog = true
                    },
                    onTitleClick = { index ->
                        editingTitleIndex = index
                        showTitleDialog = true
                    },
                    onClose = { index ->
                        val updatedWindows = config.windows.toMutableList()
                        updatedWindows.removeAt(index)
                        val newCenterIndex = when {
                            index == config.centerIndex -> 0
                            index < config.centerIndex -> config.centerIndex - 1
                            else -> config.centerIndex
                        }
                        config = config.copy(
                            windows = updatedWindows,
                            centerIndex = newCenterIndex.coerceIn(0, (updatedWindows.size - 1).coerceAtLeast(0))
                        )
                        saveConfig(prefs, config)
                    },
                    onTitleChanged = { index, newTitle ->
                        val updatedWindows = config.windows.toMutableList()
                        updatedWindows[index] = updatedWindows[index].copy(title = newTitle)
                        config = config.copy(windows = updatedWindows)
                        saveConfig(prefs, config)
                    },
                    onSwapToCenter = { index -> swapToCenter(index) }
                )
            }
            // 普通竖切
            config.isVerticalSplit -> {
                Row(modifier = Modifier.fillMaxSize()) {
                    config.windows.forEachIndexed { index, windowState ->
                        BrowserWindow(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            windowState = windowState,
                            windowIndex = index,
                            syncMode = config.syncMode,
                            onUrlClick = { editingWindowIndex = index; showUrlDialog = true },
                            onTitleClick = { editingTitleIndex = index; showTitleDialog = true },
                            onLongClickTitle = { swapToCenter(index) },
                            onClose = {
                                val updatedWindows = config.windows.toMutableList()
                                updatedWindows.removeAt(index)
                                config = config.copy(windows = updatedWindows)
                                saveConfig(prefs, config)
                            },
                            onTitleChanged = { newTitle ->
                                val updatedWindows = config.windows.toMutableList()
                                updatedWindows[index] = updatedWindows[index].copy(title = newTitle)
                                config = config.copy(windows = updatedWindows)
                                saveConfig(prefs, config)
                            }
                        )
                        if (index < config.windows.size - 1) {
                            VerticalDivider(modifier = Modifier.fillMaxHeight(), thickness = 1.dp, color = Color.Gray)
                        }
                    }
                }
            }
            // 普通横切
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    config.windows.forEachIndexed { index, windowState ->
                        BrowserWindow(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            windowState = windowState,
                            windowIndex = index,
                            syncMode = config.syncMode,
                            onUrlClick = { editingWindowIndex = index; showUrlDialog = true },
                            onTitleClick = { editingTitleIndex = index; showTitleDialog = true },
                            onLongClickTitle = { swapToCenter(index) },
                            onClose = {
                                val updatedWindows = config.windows.toMutableList()
                                updatedWindows.removeAt(index)
                                config = config.copy(windows = updatedWindows)
                                saveConfig(prefs, config)
                            },
                            onTitleChanged = { newTitle ->
                                val updatedWindows = config.windows.toMutableList()
                                updatedWindows[index] = updatedWindows[index].copy(title = newTitle)
                                config = config.copy(windows = updatedWindows)
                                saveConfig(prefs, config)
                            }
                        )
                        if (index < config.windows.size - 1) {
                            HorizontalDivider(modifier = Modifier.fillMaxWidth(), thickness = 1.dp, color = Color.Gray)
                        }
                    }
                }
            }
        }
    }
}

/**
 * C位模式布局
 * 横切：顶部4/5是主窗口，底部1/5横向可滚动排列其他窗口
 * 竖切：左边3/4是主窗口，右边1/4纵向可滚动排列其他窗口
 * 长按副窗口可切换到C位
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CenterModeLayout(
    config: BrowserConfig,
    isVerticalSplit: Boolean,
    onUrlClick: (Int) -> Unit,
    onTitleClick: (Int) -> Unit,
    onClose: (Int) -> Unit,
    onTitleChanged: (Int, String) -> Unit,
    onSwapToCenter: (Int) -> Unit
) {
    val centerIndex = config.centerIndex.coerceIn(0, config.windows.size - 1)
    val centerWindow = config.windows[centerIndex]
    // 副窗口列表（排除C位）
    val sideWindows = config.windows.indices.filter { it != centerIndex }

    if (!isVerticalSplit) {
        // 横切C位：上面大窗口 + 下面横向滚动小窗口
        Column(modifier = Modifier.fillMaxSize()) {
            // 主窗口区域 4/5
            BrowserWindow(
                modifier = Modifier
                    .weight(4f)
                    .fillMaxWidth(),
                windowState = centerWindow,
                windowIndex = centerIndex,
                syncMode = config.syncMode,
                onUrlClick = { onUrlClick(centerIndex) },
                onTitleClick = { onTitleClick(centerIndex) },
                onLongClickTitle = {},
                onClose = { onClose(centerIndex) },
                onTitleChanged = { onTitleChanged(centerIndex, it) }
            )

            HorizontalDivider(thickness = 2.dp, color = Color(0xFF2196F3))

            // 副窗口区域 1/5，横向可滚动
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                sideWindows.forEach { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(200.dp)
                    ) {
                        BrowserWindow(
                            modifier = Modifier.fillMaxSize(),
                            windowState = config.windows[index],
                            windowIndex = index,
                            syncMode = config.syncMode,
                            onUrlClick = { onUrlClick(index) },
                            onTitleClick = { onTitleClick(index) },
                            onLongClickTitle = { onSwapToCenter(index) },
                            onClose = { onClose(index) },
                            onTitleChanged = { onTitleChanged(index, it) }
                        )
                    }
                    if (index != sideWindows.last()) {
                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(),
                            thickness = 1.dp,
                            color = Color.Gray
                        )
                    }
                }
            }
        }
    } else {
        // 竖切C位：左边大窗口 + 右边纵向滚动小窗口
        Row(modifier = Modifier.fillMaxSize()) {
            // 主窗口区域 3/4
            BrowserWindow(
                modifier = Modifier
                    .weight(3f)
                    .fillMaxHeight(),
                windowState = centerWindow,
                windowIndex = centerIndex,
                syncMode = config.syncMode,
                onUrlClick = { onUrlClick(centerIndex) },
                onTitleClick = { onTitleClick(centerIndex) },
                onLongClickTitle = {},
                onClose = { onClose(centerIndex) },
                onTitleChanged = { onTitleChanged(centerIndex, it) }
            )

            VerticalDivider(thickness = 2.dp, color = Color(0xFF2196F3))

            // 副窗口区域 1/4，纵向可滚动
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
            ) {
                sideWindows.forEach { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                    ) {
                        BrowserWindow(
                            modifier = Modifier.fillMaxSize(),
                            windowState = config.windows[index],
                            windowIndex = index,
                            syncMode = config.syncMode,
                            onUrlClick = { onUrlClick(index) },
                            onTitleClick = { onTitleClick(index) },
                            onLongClickTitle = { onSwapToCenter(index) },
                            onClose = { onClose(index) },
                            onTitleChanged = { onTitleChanged(index, it) }
                        )
                    }
                    if (index != sideWindows.last()) {
                        HorizontalDivider(
                            modifier = Modifier.fillMaxWidth(),
                            thickness = 1.dp,
                            color = Color.Gray
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrowserWindow(
    modifier: Modifier = Modifier,
    windowState: WindowState,
    windowIndex: Int = 0,
    syncMode: Boolean,
    onUrlClick: () -> Unit,
    onTitleClick: () -> Unit,
    onLongClickTitle: () -> Unit = {},
    onClose: () -> Unit,
    onTitleChanged: (String) -> Unit
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(Color(0xFF2196F3))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${windowState.label.ifBlank { "窗口${windowIndex + 1}" }} ${windowState.title}",
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .combinedClickable(
                        onClick = { onTitleClick() },
                        onLongClick = { onLongClickTitle() }
                    )
                    .padding(horizontal = 4.dp)
            )
            Text(
                text = "网址",
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .clickable { onUrlClick() }
                    .padding(horizontal = 6.dp)
            )
            Text(
                text = "✕",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable { onClose() }
                    .padding(horizontal = 6.dp)
            )
        }

        if (windowState.url.isNotBlank()) {
            WebViewContent(
                url = windowState.url,
                syncMode = syncMode,
                onTitleChanged = onTitleChanged,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFF5F5F5))
                    .clickable { onUrlClick() },
                contentAlignment = Alignment.Center
            ) {
                Text(text = "点击输入网址", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}

// JS 注入脚本
private const val SYNC_CLICK_JS = """
(function() {
    if (window.__syncClickInstalled) return;
    window.__syncClickInstalled = true;
    function getCssSelector(el) {
        if (!el || el === document.documentElement) return 'html';
        if (el === document.body) return 'body';
        if (el.id) return '#' + el.id.replace(/([^\w-])/g, '\\${'$'}1');
        var path = [];
        var current = el;
        while (current && current !== document.body && current !== document.documentElement) {
            var selector = current.tagName.toLowerCase();
            if (current.id) {
                path.unshift('#' + current.id.replace(/([^\w-])/g, '\\${'$'}1'));
                break;
            } else {
                var parent = current.parentElement;
                if (parent) {
                    var siblings = [];
                    for (var i = 0; i < parent.children.length; i++) {
                        if (parent.children[i].tagName === current.tagName) siblings.push(parent.children[i]);
                    }
                    if (siblings.length > 1) {
                        var index = siblings.indexOf(current) + 1;
                        selector += ':nth-of-type(' + index + ')';
                    }
                }
                path.unshift(selector);
            }
            current = current.parentElement;
        }
        if (path.length > 0 && path[0].charAt(0) === '#') return path.join(' > ');
        return 'body > ' + path.join(' > ');
    }
    document.addEventListener('click', function(e) {
        try {
            var el = e.target;
            var selector = getCssSelector(el);
            var tag = el.tagName.toLowerCase();
            var text = (el.innerText || el.textContent || '').trim().substring(0, 100);
            var href = el.getAttribute('href') || '';
            var className = el.className || '';
            var info = JSON.stringify({
                selector: selector, tag: tag, text: text, href: href,
                className: typeof className === 'string' ? className : ''
            });
            if (window.SyncBridge) window.SyncBridge.onElementClicked(info);
        } catch(err) {}
    }, true);
})();
"""

private const val SYNC_CLICK_TARGET_JS = """
(function() {
    var info = __INFO_PLACEHOLDER__;
    try { var el = document.querySelector(info.selector); if (el) { el.click(); return; } } catch(e) {}
    if (info.href && info.tag === 'a') {
        var links = document.querySelectorAll('a');
        for (var i = 0; i < links.length; i++) { if (links[i].getAttribute('href') === info.href) { links[i].click(); return; } }
    }
    if (info.text) {
        var all = document.querySelectorAll(info.tag);
        for (var i = 0; i < all.length; i++) { var t = (all[i].innerText || all[i].textContent || '').trim(); if (t === info.text) { all[i].click(); return; } }
        for (var i = 0; i < all.length; i++) { var t = (all[i].innerText || all[i].textContent || '').trim(); if (info.text.length > 1 && t.indexOf(info.text) >= 0) { all[i].click(); return; } }
    }
    if (info.className) {
        var classes = info.className.trim().split(/\s+/);
        var sel = info.tag + '.' + classes.join('.');
        try { var found = document.querySelectorAll(sel); if (found.length === 1) { found[0].click(); return; } } catch(e) {}
    }
})();
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewContent(
    url: String,
    syncMode: Boolean,
    onTitleChanged: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var currentLoadedUrl by remember { mutableStateOf("") }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                addJavascriptInterface(SyncJsInterface(this), "SyncBridge")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        view?.evaluateJavascript(SYNC_CLICK_JS, null)
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        title?.let { onTitleChanged(it) }
                    }
                }
                SyncClickManager.register(this)
            }
        },
        update = { webView ->
            if (url != currentLoadedUrl) {
                currentLoadedUrl = url
                val loadUrl = if (url.startsWith("http://") || url.startsWith("https://")) url
                else "https://$url"
                webView.loadUrl(loadUrl)
            }
        },
        modifier = modifier,
        onRelease = { webView -> SyncClickManager.unregister(webView) }
    )
}

@Composable
fun SettingsDialog(
    currentSplitCount: Int,
    isVerticalSplit: Boolean,
    rememberState: Boolean,
    syncMode: Boolean,
    centerMode: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (splitCount: Int, isVertical: Boolean, rememberState: Boolean, syncMode: Boolean, centerMode: Boolean) -> Unit
) {
    var splitCount by remember { mutableIntStateOf(currentSplitCount) }
    var isVertical by remember { mutableStateOf(isVerticalSplit) }
    var remember by remember { mutableStateOf(rememberState) }
    var sync by remember { mutableStateOf(syncMode) }
    var center by remember { mutableStateOf(centerMode) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("布局设置", fontSize = 18.sp)

                // 切分方向
                Text("切分方向", fontSize = 14.sp, color = Color.Gray)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isVertical,
                        onClick = { isVertical = true },
                        label = { Text("竖切（左右）") }
                    )
                    FilterChip(
                        selected = !isVertical,
                        onClick = { isVertical = false },
                        label = { Text("横切（上下）") }
                    )
                }

                // 窗口数量
                Text("窗口数量: $splitCount", fontSize = 14.sp, color = Color.Gray)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = { if (splitCount > 1) splitCount-- }, enabled = splitCount > 1) {
                        Text("-")
                    }
                    Text("$splitCount", fontSize = 18.sp)
                    Button(onClick = { if (splitCount < 10) splitCount++ }, enabled = splitCount < 10) {
                        Text("+")
                    }
                }

                // C位模式
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("C位模式", fontSize = 14.sp)
                        Text(
                            text = "主窗口放大显示，长按副窗口切换C位",
                            fontSize = 11.sp,
                            color = Color.Gray
                        )
                    }
                    Switch(checked = center, onCheckedChange = { center = it })
                }

                // 同步模式
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("同步模式（点击同步到所有窗口）", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = sync, onCheckedChange = { sync = it })
                }

                // 记住状态
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("记住状态（下次恢复）", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = remember, onCheckedChange = { remember = it })
                }

                // 确认/取消
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(splitCount, isVertical, remember, sync, center) }) {
                        Text("确定")
                    }
                }
            }
        }
    }
}

@Composable
fun UrlInputDialog(
    currentUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var url by remember { mutableStateOf(currentUrl) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.9f).padding(8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("输入网址", fontSize = 18.sp)
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    placeholder = { Text("例如: www.baidu.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(url) }) { Text("确定") }
                }
            }
        }
    }
}

@Composable
fun TitleInputDialog(
    currentTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var title by remember { mutableStateOf(currentTitle) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(0.9f).padding(8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("编辑窗口标签", fontSize = 18.sp)
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标签名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(title) }) { Text("确定") }
                }
            }
        }
    }
}

private fun loadConfig(prefs: SharedPreferences): BrowserConfig {
    val rememberState = prefs.getBoolean("remember_state", true)
    if (!rememberState) {
        val json = prefs.getString("browser_config", null)
        if (json != null) {
            try {
                val gson = Gson()
                val type = object : TypeToken<BrowserConfig>() {}.type
                val saved: BrowserConfig = gson.fromJson(json, type)
                return BrowserConfig(
                    isVerticalSplit = saved.isVerticalSplit,
                    rememberState = false,
                    syncMode = saved.syncMode,
                    centerMode = saved.centerMode,
                    centerIndex = saved.centerIndex,
                    windows = List(saved.windows.size) { WindowState() }
                )
            } catch (_: Exception) {}
        }
        return BrowserConfig(rememberState = false)
    }
    val json = prefs.getString("browser_config", null) ?: return BrowserConfig()
    return try {
        val gson = Gson()
        val type = object : TypeToken<BrowserConfig>() {}.type
        gson.fromJson(json, type)
    } catch (e: Exception) {
        BrowserConfig()
    }
}

private fun saveConfig(prefs: SharedPreferences, config: BrowserConfig) {
    val gson = Gson()
    val json = gson.toJson(config)
    prefs.edit()
        .putString("browser_config", json)
        .putBoolean("remember_state", config.rememberState)
        .apply()
}
