package com.compose.windowbrowser

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.KeyEvent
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

class MultiWindowBrowserActivity : ComponentActivity() {

    // 音量键双击检测
    private var lastVolumeUpTime = 0L
    private var lastVolumeDownTime = 0L
    private val doubleTapInterval = 500L

    // 用于触发设置弹窗的状态
    private val showSettingsDialog = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 提示用户如何打开设置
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

// 数据模型：每个窗口的状态
data class WindowState(
    val url: String = "",
    val title: String = "空白页"
)

// 持久化配置
data class BrowserConfig(
    val isVerticalSplit: Boolean = true,
    val rememberState: Boolean = true, // 是否记住状态，下次打开恢复
    val windows: List<WindowState> = List(2) { WindowState() }
)

@Composable
fun MultiWindowBrowserScreen(
    showSettingsDialog: MutableState<Boolean>
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("multi_window_browser", Context.MODE_PRIVATE) }

    // 加载持久化配置
    var config by remember { mutableStateOf(loadConfig(prefs)) }

    // URL 输入弹窗状态
    var showUrlDialog by remember { mutableStateOf(false) }
    var editingWindowIndex by remember { mutableIntStateOf(-1) }

    // 标题编辑弹窗状态
    var showTitleDialog by remember { mutableStateOf(false) }
    var editingTitleIndex by remember { mutableIntStateOf(-1) }

    // 设置弹窗
    if (showSettingsDialog.value) {
        SettingsDialog(
            currentSplitCount = config.windows.size,
            isVerticalSplit = config.isVerticalSplit,
            rememberState = config.rememberState,
            onDismiss = { showSettingsDialog.value = false },
            onConfirm = { newCount, isVertical, remember ->
                val newWindows = if (newCount > config.windows.size) {
                    config.windows + List(newCount - config.windows.size) { WindowState() }
                } else {
                    config.windows.take(newCount)
                }
                config = config.copy(
                    isVerticalSplit = isVertical,
                    rememberState = remember,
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

    // 主布局
    Box(modifier = Modifier.fillMaxSize()) {
        if (config.windows.isEmpty()) {
            // 没有窗口时显示提示
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("双击音量键打开设置添加窗口", color = Color.Gray)
            }
        } else if (config.isVerticalSplit) {
            // 竖着切分（左右排列）
            Row(modifier = Modifier.fillMaxSize()) {
                config.windows.forEachIndexed { index, windowState ->
                    BrowserWindow(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        windowState = windowState,
                        onUrlClick = {
                            editingWindowIndex = index
                            showUrlDialog = true
                        },
                        onTitleClick = {
                            editingTitleIndex = index
                            showTitleDialog = true
                        },
                        onClose = {
                            // 动态移除该窗口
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
                    // 窗口间的分隔线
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
            // 横着切分（上下排列）
            Column(modifier = Modifier.fillMaxSize()) {
                config.windows.forEachIndexed { index, windowState ->
                    BrowserWindow(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        windowState = windowState,
                        onUrlClick = {
                            editingWindowIndex = index
                            showUrlDialog = true
                        },
                        onTitleClick = {
                            editingTitleIndex = index
                            showTitleDialog = true
                        },
                        onClose = {
                            // 动态移除该窗口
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
                    // 窗口间的分隔线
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
    onUrlClick: () -> Unit,
    onTitleClick: () -> Unit,
    onClose: () -> Unit,
    onTitleChanged: (String) -> Unit
) {
    Column(modifier = modifier) {
        // 顶部操作区域 - 紧凑高度
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(Color(0xFF2196F3))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左边：标题（点击可编辑）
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
            // 输入 URL 按钮
            Text(
                text = "网址",
                color = Color.White,
                fontSize = 10.sp,
                modifier = Modifier
                    .clickable { onUrlClick() }
                    .padding(horizontal = 6.dp)
            )
            // 右边：关闭按钮
            Text(
                text = "✕",
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .clickable { onClose() }
                    .padding(horizontal = 6.dp)
            )
        }

        // WebView 区域
        if (windowState.url.isNotBlank()) {
            WebViewContent(
                url = windowState.url,
                onTitleChanged = onTitleChanged,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // 空白状态，点击输入 URL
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewContent(
    url: String,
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

                webViewClient = WebViewClient()
                webChromeClient = object : WebChromeClient() {
                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        title?.let { onTitleChanged(it) }
                    }
                }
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
        modifier = modifier
    )
}

@Composable
fun SettingsDialog(
    currentSplitCount: Int,
    isVerticalSplit: Boolean,
    rememberState: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (splitCount: Int, isVertical: Boolean, rememberState: Boolean) -> Unit
) {
    var splitCount by remember { mutableIntStateOf(currentSplitCount) }
    var isVertical by remember { mutableStateOf(isVerticalSplit) }
    var remember by remember { mutableStateOf(rememberState) }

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
                    Button(onClick = { onConfirm(splitCount, isVertical, remember) }) {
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

// 持久化工具方法
private fun loadConfig(prefs: SharedPreferences): BrowserConfig {
    val rememberState = prefs.getBoolean("remember_state", true)
    if (!rememberState) {
        // 不恢复状态，返回默认配置（但保留方向和记住状态的设置）
        val json = prefs.getString("browser_config", null)
        if (json != null) {
            try {
                val gson = Gson()
                val type = object : TypeToken<BrowserConfig>() {}.type
                val saved: BrowserConfig = gson.fromJson(json, type)
                return BrowserConfig(
                    isVerticalSplit = saved.isVerticalSplit,
                    rememberState = false,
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
