package com.doubao.imageapp.core.media

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 把最终结果写入系统相册。
 *
 * 硬约束（项目要求）：**不产生任何中间文件**。
 * - API 29+：MediaStore + IS_PENDING，网络流直接 pipe 进目标文件，失败即删除半成品
 * - API 26–28：MediaStore 不支持流式 pending，直接写到 DCIM 下的**最终路径**（不是临时文件），
 *   写完触发媒体扫描。需要 WRITE_EXTERNAL_STORAGE（已在清单里 maxSdkVersion=28 声明）
 */
class MediaStoreSaver(private val context: Context) {

  private val http: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
      .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
      .build()
  }

  /** 从公网 URL 直接流式落盘到相册（豆包返回的 url 24h 有效，必须生成后立刻保存） */
  suspend fun saveFromUrl(
    url: String,
    displayName: String,
    mime: String = "image/jpeg",
  ): Uri = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(url).get().build()
    http.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw java.io.IOException("下载失败：HTTP ${response.code}")
      }
      val body = response.body ?: throw java.io.IOException("下载失败：响应为空")
      body.byteStream().use { input ->
        save(mime, displayName) { out -> input.copyTo(out, DEFAULT_BUFFER_SIZE) }
      }
    }
  }

  /** 从内存字节写入相册（b64_json 回退路径） */
  suspend fun saveFromBytes(
    bytes: ByteArray,
    displayName: String,
    mime: String = "image/jpeg",
  ): Uri = withContext(Dispatchers.IO) {
    save(mime, displayName) { it.write(bytes) }
  }

  /**
   * 通用写入：调用方拿到 OutputStream 自己写，全程不落临时文件。
   * 失败会清理掉已创建的目标，避免留下 0 字节的空图。
   */
  suspend fun save(
    mime: String,
    displayName: String,
    write: (OutputStream) -> Unit,
  ): Uri = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      saveViaPending(mime, displayName, write)
    } else {
      saveLegacy(mime, displayName, write)
    }
  }

  // ---------------------------------------------------------------- API 29+

  private fun saveViaPending(
    mime: String,
    displayName: String,
    write: (OutputStream) -> Unit,
  ): Uri {
    val resolver = context.contentResolver
    val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val now = System.currentTimeMillis()
    val values = ContentValues().apply {
      put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
      put(MediaStore.Images.Media.MIME_TYPE, mime)
      put(MediaStore.Images.Media.DATE_ADDED, now / 1000)
      put(MediaStore.Images.Media.DATE_TAKEN, now)
      // 写在 Pictures/DoubaoImage 下，与用户自己的照片区分开
      put(
        MediaStore.Images.Media.RELATIVE_PATH,
        "${Environment.DIRECTORY_PICTURES}/DoubaoImage",
      )
      put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val uri = resolver.insert(collection, values)
      ?: throw java.io.IOException("无法在相册中创建条目")

    try {
      val out = resolver.openOutputStream(uri) ?: throw java.io.IOException("无法打开输出流")
      out.use { write(it) }
      val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
      resolver.update(uri, done, null, null)
      return uri
    } catch (t: Throwable) {
      // 清理半成品，不留垃圾
      runCatching { resolver.delete(uri, null, null) }
      throw t
    }
  }

  // ------------------------------------------------------------- API 26–28

  @Suppress("DEPRECATION")
  private fun saveLegacy(
    mime: String,
    displayName: String,
    write: (OutputStream) -> Unit,
  ): Uri {
    val album = File(
      Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
      "DoubaoImage",
    )
    if (!album.exists() && !album.mkdirs()) {
      throw java.io.IOException("无法创建目录：${album.absolutePath}")
    }
    val file = File(album, displayName)
    try {
      file.outputStream().use { write(it) }
    } catch (t: Throwable) {
      runCatching { file.delete() }
      throw t
    }

    // 触发媒体扫描并返回 content:// uri
    var scanned: Uri? = null
    MediaScannerConnection.scanFile(
      context,
      arrayOf(file.absolutePath),
      arrayOf(mime),
    ) { _, uri -> scanned = uri }
    return scanned ?: Uri.fromFile(file)
  }

  companion object {
    /** 生成形如 `doubao_20261209_133245_731.jpg` 的文件名；带毫秒，
     *  避免「自动保存 + 手动再存一次 / 连续再来一张」在同一秒撞名 */
    fun newFileName(prefix: String = "doubao", extension: String = "jpg"): String {
      val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.US)
        .format(java.util.Date())
      return "${prefix}_$stamp.$extension"
    }

    /** 读取本地文件的像素尺寸（只读文件头，不整图解码；用于在 UI 上展示信息） */
    fun imageSize(file: File): Pair<Int, Int>? {
      val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(file.absolutePath, opts)
      return if (opts.outWidth > 0 && opts.outHeight > 0) opts.outWidth to opts.outHeight else null
    }
  }
}
