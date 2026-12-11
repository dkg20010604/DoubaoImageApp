package com.doubao.imageapp

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
// import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.doubao.imageapp.ui.theme.DoubaoImageTheme

class MainActivity : ComponentActivity() {

  /** 从外部（相册分享 / 其它 App 打开）带进来的图片 */
  private val sharedImage = mutableStateOf<Uri?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    sharedImage.value = extractImageUri(intent)
    // 关掉 edge-to-edge：让系统按 adjustResize 真正缩放窗口，输入法就不会盖住输入框
    setContent {
      DoubaoImageTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
          MainNavigation(initialImage = sharedImage.value)
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    extractImageUri(intent)?.let { sharedImage.value = it }
  }

  /** 支持 ACTION_SEND（分享）与 ACTION_VIEW（用本 App 打开图片） */
  private fun extractImageUri(intent: Intent?): Uri? {
    intent ?: return null
    return when (intent.action) {
      Intent.ACTION_SEND -> {
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        (stream ?: intent.data)?.takeIf { intent.type?.startsWith("image/") != false }
      }
      Intent.ACTION_VIEW -> intent.data
      else -> null
    }
  }
}
