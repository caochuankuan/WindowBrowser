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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
 * 通过 JS 注入捕获点击元素的 CSS 选择器路径，在其他 WebView 上触发相同元素的点击
 */
object SyncClickManager {
    // 所有注册的 WebView
    private val webViews = mutableListOf<WebView>()
    // 同步模式开关
    var syncEnabled = false
    // 防止递归触发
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

    /**
     * 某个 WebView 中的元素被点击，同步到其他 WebView
     * elementInfo 是一个 JSON 字符串，包含 selector/tag/text/href/className
     */
    fun onElementClicked(sourceWebView: WebView, elementInfo: String) {
        if (!syncEnabled || isSyncing) {
            android.util.Log.d("[SYNC-DEBUG]", "跳过同步: syncEnabled=$syncEnabled, isSyncing=$isSyncing")
            return
        }
        isSyncing = true
        android.util.Log.d("[SYNC-DEBUG]", "开始同步点击到 ${webViews.size - 1} 个其他窗口")
        handler.post {
            webViews.forEach { targetWebView ->
                if (targetWebView != sourceWebView) {
                    // 将元素信息传递给目标页面的 JS，由 JS 用多策略匹配
                    val escapedInfo = elementInfo.replace("\\", "\\\\").replace("`", "\\`")
                    val js = SYNC_CLICK_TARGET_JS.replace("__INFO_PLACEHOLDER__", escapedInfo)
                    android.util.Log.d("[SYNC-DEBUG]", "向目标WebView执行多策略匹配点击")
                    targetWebView.evaluateJavascript(js, null)
                }
            }
            handler.postDelayed({ isSyncing = false }, 500)
        }
    }
}

/**
 * JS 接口，供 WebView 中的 JS 调用来通知点击事件
 */
class SyncJsInterface(private val webView: WebView) {
    @JavascriptInterface
    fun onElementClicked(elementInfo: String) {
        android.util.Log.d("[SYNC-DEBUG]", "收到点击事件: $elementInfo, syncEnabled: ${SyncClickManager.syncEnabled}")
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
                MultiWindowBrowserScreen(
                    showSettingsDialog = showSettingsDialog
                )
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
    val title: String = "空白页"
)

data class BrowserConfig(
    val isVerticalSplit: Boolean = true,
    val rememberState: Boolean = true,
    val syncMode: Boolean = false, // 同步模式
    val windows: List<WindowState> = List(2) { WindowState() }
)

@Composable
fun MultiWindowBrowserScreen(
    showSettingsDialog: MutableState<Boolean>
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("multi_window_browser", Context.MODE_PRIVATE) }

    var config by remember { mutableStateOf(loadConfig(prefs)) }

    // 同步模式状态同步到 Manager
    LaunchedEffect(config.syncMode) {
        SyncClickManager.syncEnabled = config.syncMode
    }

    var showUrlDialog by remember { mutableStateOf(false) }
    var editingWindowIndex by remember { mutableIntStateOf(-1) }

    var showTitleDialog by remember { mutableStateOf(false) }
    var editingTitleIndex by remember { mutableIntStateOf(-1) }

    if (showSettingsDialog.value) {
        SettingsDialog(
            currentSplitCount = config.windows.size,
            isVerticalSplit = config.isVerticalSplit,
            rememberState = config.rememberState,
            syncMode = config.syncMode,
            onDismiss = { showSettingsDialog.value = false },
            onConfirm = { newCount, isVertical, remember, sync ->
                val newWindows = if (newCount > config.windows.size) {
                    config.windows + List(newCount - config.windows.size) { WindowState() }
                } else {
                    config.windows.take(newCount)
                }
                config = config.copy(
                    isVerticalSplit = isVertical,
                    rememberState = remember,
                    syncMode = sync,
                    windows = newWindows
                )
                saveConfig(prefs, config)
                showSettingsDialog.value = false
            }
        )
    }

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

    if (showTitleDialog && editingTitleIndex >= 0 && editingTitleIndex < config.windows.size) {
        TitleInputDialog(
            currentTitle = config.windows[editingTitleIndex].title,
            onDismiss = { showTitleDialog = false },
            onConfirm = { title ->
                val updatedWindows = config.windows.toMutableList()
                updatedWindows[editingTitleIndex] = updatedWindows[editingTitleIndex].copy(title = title)
                config = config.copy(windows = updatedWindows)
                saveConfig(prefs, config)
                showTitleDialog = false
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (config.windows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("双击音量键打开设置添加窗口", color = Color.Gray)
            }
        } else if (config.isVerticalSplit) {
            Row(modifier = Modifier.fillMaxSize()) {
                config.windows.forEachIndexed { index, windowState ->
                    BrowserWindow(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        windowState = windowState,
                        syncMode = config.syncMode,
                        onUrlClick = {
                            editingWindowIndex = index
                            showUrlDialog = true
                        },
                        onTitleClick = {
                            editingTitleIndex = index
                            showTitleDialog = true
                        },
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
                        VerticalDivider(
                            modifier = Modifier.fillMaxHeight(),
                            thickness = 1.dp,
                            color = Color.Gray
                        )
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                config.windows.forEachIndexed { index, windowState ->
                    BrowserWindow(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        windowState = windowState,
                        syncMode = config.syncMode,
                        onUrlClick = {
                            editingWindowIndex = index
                            showUrlDialog = true
                        },
                        onTitleClick = {
                            editingTitleIndex = index
                            showTitleDialog = true
                        },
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

@Composable
fun BrowserWindow(
    modifier: Modifier = Modifier,
    windowState: WindowState,
    syncMode: Boolean,
    onUrlClick: () -> Unit,
    onTitleClick: () -> Unit,
    onClose: () -> Unit,
    onTitleChanged: (String) -> Unit
) {
    Column(modifier = modifier) {
        // 顶部操作区域
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(Color(0xFF2196F3))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = windowState.title,
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable { onTitleClick() }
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
                Text(
                    text = "点击输入网址",
                    color = Color.Gray,
                    fontSize = 14.sp
                )
            }
        }
    }
}

// 注入到 WebView 的 JS 脚本：监听点击事件，收集元素多维度信息传给 Native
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
                        if (parent.children[i].tagName === current.tagName) {
                            siblings.push(parent.children[i]);
                        }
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
        if (path.length > 0 && path[0].charAt(0) === '#') {
            return path.join(' > ');
        }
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
                selector: selector,
                tag: tag,
                text: text,
                href: href,
                className: typeof className === 'string' ? className : ''
            });
            console.log('[SYNC-DEBUG] 点击info:', info);
            if (window.SyncBridge) {
                window.SyncBridge.onElementClicked(info);
            }
        } catch(err) {
            console.log('[SYNC-DEBUG] 出错:', err);
        }
    }, true);
    
    console.log('[SYNC-DEBUG] 同步点击脚本已注入');
})();
"""

// 在目标 WebView 中多策略查找并点击元素
private const val SYNC_CLICK_TARGET_JS = """
(function() {
    var info = __INFO_PLACEHOLDER__;
    
    // 策略1：CSS 选择器
    try {
        var el = document.querySelector(info.selector);
        if (el) {
            console.log('[SYNC-DEBUG] 策略1命中: selector');
            el.click();
            return;
        }
    } catch(e) {}
    
    // 策略2：href 匹配（链接元素）
    if (info.href && info.tag === 'a') {
        var links = document.querySelectorAll('a');
        for (var i = 0; i < links.length; i++) {
            if (links[i].getAttribute('href') === info.href) {
                console.log('[SYNC-DEBUG] 策略2命中: href');
                links[i].click();
                return;
            }
        }
    }
    
    // 策略3：tag + 文本精确匹配
    if (info.text) {
        var all = document.querySelectorAll(info.tag);
        for (var i = 0; i < all.length; i++) {
            var t = (all[i].innerText || all[i].textContent || '').trim();
            if (t === info.text) {
                console.log('[SYNC-DEBUG] 策略3命中: tag+text精确');
                all[i].click();
                return;
            }
        }
    }
    
    // 策略4：tag + 文本包含匹配
    if (info.text && info.text.length > 1) {
        var all2 = document.querySelectorAll(info.tag);
        for (var i = 0; i < all2.length; i++) {
            var t = (all2[i].innerText || all2[i].textContent || '').trim();
            if (t.length > 0 && t.length < 200 && t.indexOf(info.text) >= 0) {
                console.log('[SYNC-DEBUG] 策略4命中: text包含');
                all2[i].click();
                return;
            }
        }
    }
    
    // 策略5：className + tag
    if (info.className) {
        var classes = info.className.trim().split(/\s+/);
        var sel = info.tag + '.' + classes.join('.');
        try {
            var found = document.querySelectorAll(sel);
            if (found.length === 1) {
                console.log('[SYNC-DEBUG] 策略5命中: className唯一');
                found[0].click();
                return;
            }
            // 如果有多个，结合文本再筛选
            if (found.length > 1 && info.text) {
                for (var i = 0; i < found.length; i++) {
                    var t = (found[i].innerText || found[i].textContent || '').trim();
                    if (t === info.text) {
                        console.log('[SYNC-DEBUG] 策略5b命中: className+text');
                        found[i].click();
                        return;
                    }
                }
            }
        } catch(e) {}
    }
    
    console.log('[SYNC-DEBUG] 所有策略均未命中');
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

    // 保持 WebView 引用用于注册/注销
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    // 同步模式变化时注入或移除 JS
    DisposableEffect(syncMode) {
        onDispose { }
    }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false

                // 添加 JS 接口
                addJavascriptInterface(SyncJsInterface(this), "SyncBridge")

                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        // 页面加载完后注入同步点击脚本
                        view?.evaluateJavascript(SYNC_CLICK_JS, null)
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        title?.let { onTitleChanged(it) }
                    }
                }

                // 注册到同步管理器
                SyncClickManager.register(this)
                webViewRef.value = this
            }
        },
        update = { webView ->
            if (url != currentLoadedUrl) {
                currentLoadedUrl = url
                val loadUrl = if (url.startsWith("http://") || url.startsWith("https://")) {
                    url
                } else {
                    "https://$url"
                }
                webView.loadUrl(loadUrl)
            }
        },
        modifier = modifier,
        onRelease = { webView ->
            // 从同步管理器注销
            SyncClickManager.unregister(webView)
        }
    )
}

@Composable
fun SettingsDialog(
    currentSplitCount: Int,
    isVerticalSplit: Boolean,
    rememberState: Boolean,
    syncMode: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (splitCount: Int, isVertical: Boolean, rememberState: Boolean, syncMode: Boolean) -> Unit
) {
    var splitCount by remember { mutableIntStateOf(currentSplitCount) }
    var isVertical by remember { mutableStateOf(isVerticalSplit) }
    var remember by remember { mutableStateOf(rememberState) }
    var sync by remember { mutableStateOf(syncMode) }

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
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

                // 切分数量
                Text("窗口数量: $splitCount", fontSize = 14.sp, color = Color.Gray)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { if (splitCount > 1) splitCount-- },
                        enabled = splitCount > 1
                    ) {
                        Text("-")
                    }
                    Text("$splitCount", fontSize = 18.sp)
                    Button(
                        onClick = { if (splitCount < 6) splitCount++ },
                        enabled = splitCount < 6
                    ) {
                        Text("+")
                    }
                }

                // 同步模式开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("同步模式（点击同步到所有窗口）", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = sync,
                        onCheckedChange = { sync = it }
                    )
                }

                // 记住状态开关
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("记住状态（下次恢复）", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = remember,
                        onCheckedChange = { remember = it }
                    )
                }

                // 确认/取消按钮
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(splitCount, isVertical, remember, sync) }) {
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
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(8.dp)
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
                    TextButton(onClick = onDismiss) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(url) }) {
                        Text("确定")
                    }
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
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text("设置标题", fontSize = 18.sp)

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消")
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = { onConfirm(title) }) {
                        Text("确定")
                    }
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
