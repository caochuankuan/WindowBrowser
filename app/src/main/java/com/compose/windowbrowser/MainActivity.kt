package com.compose.windowbrowser

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 直接进入多窗口浏览器页面
        startActivity(Intent(this, MultiWindowBrowserActivity::class.java))
        finish()
    }
}
