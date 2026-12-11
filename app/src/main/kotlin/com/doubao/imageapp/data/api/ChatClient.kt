package com.doubao.imageapp.data.api

import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

/**
 * 统一 HTTP 封装（OkHttp 4.12）。
 *
 * 硬约束：
 * - **不配置磁盘缓存**（项目「零中间产物」），响应体只以 String 返回，绝不落文件；
 * - connect 15s / read 120s（4K 生图 10–30s 很常见）；写超时同样 120s；
 * - 切换线程用调用方/ChatClient 内部的 Dispatchers.IO，不阻塞主线程；
 * - 不打印 API Key，任何日志都不含 Key。
 */
class ChatClient(
  private val client: OkHttpClient = defaultOkHttpClient(),
) {

  /** 小请求体：整段 JSON 直接发 */
  suspend fun postJson(
    url: String,
    apiKey: String,
    bodyJson: String,
    timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    extraHeaders: Map<String, String> = emptyMap(),
  ): ApiResult<String> {
    val body = bodyJson.toRequestBody(JSON_MEDIA_TYPE)
    return execute(buildRequest(url, apiKey, body, extraHeaders), timeoutSeconds)
  }

  /**
   * 流式 JSON 体：先写 [prefix]，再把 [base64Chunks] 按 Base64 **连续**编码写入 socket，最后写 [suffix]。
   *
   * 分块编码走 `Base64.Encoder.wrap(...)`，跨块的分组（3 字节一组）仍然正确，末尾自动补 `=`；
   * 因此内存里始终只有单个 chunk，不会为了 4MB 图片再拼一份完整 base64 字符串。
   */
  suspend fun postJsonStreaming(
    url: String,
    apiKey: String,
    prefix: String,
    base64Chunks: List<ByteArray>,
    suffix: String,
    timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
  ): ApiResult<String> {
    val parts = listOf(
      JsonPart.Text(prefix),
      JsonPart.Base64(base64Chunks),
      JsonPart.Text(suffix),
    )
    return execute(buildRequest(url, apiKey, JsonBody(parts)), timeoutSeconds)
  }

  /**
   * 多图场景：在 JSON 文本片段之间插入**各自独立编码**的 base64（每段一个完整 base64 值）。
   * 供 ArkImageClient 拼 `"image":["data:image/jpeg;base64,…","…"]` 使用，仍不拼大字符串。
   */
  internal suspend fun postJsonParts(
    url: String,
    apiKey: String,
    parts: List<JsonPart>,
    timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
  ): ApiResult<String> {
    return execute(buildRequest(url, apiKey, JsonBody(parts)), timeoutSeconds)
  }

  private fun buildRequest(
    url: String,
    apiKey: String,
    body: RequestBody,
    extraHeaders: Map<String, String> = emptyMap(),
  ): Request {
    val builder = Request.Builder()
      .url(url)
      .post(body)
      .header("Accept", "application/json")
    if (apiKey.isNotBlank()) {
      builder.header("Authorization", "Bearer " + apiKey.trim())
    }
    extraHeaders.forEach { (k, v) -> builder.header(k, v) }
    return builder.build()
  }

  private suspend fun execute(request: Request, timeoutSeconds: Long): ApiResult<String> {
    // 允许调用方传更长的超时（Qwen 生图官方建议 600s）
    val timeout = timeoutSeconds.coerceIn(5L, MAX_TIMEOUT_SECONDS)
    val callClient = client.newBuilder()
      .readTimeout(timeout, TimeUnit.SECONDS)
      .writeTimeout(timeout, TimeUnit.SECONDS)
      .callTimeout(timeout + CALL_TIMEOUT_GRACE_SECONDS, TimeUnit.SECONDS)
      .build()
    val call = callClient.newCall(request)

    return suspendCancellableCoroutine { continuation ->
      continuation.invokeOnCancellation {
        runCatching { call.cancel() }
      }
      call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
          if (continuation.isActive) {
            continuation.resume(ApiResult.Err(0, networkMessage(e)))
          }
        }

        override fun onResponse(call: Call, response: Response) {
          val result: ApiResult<String> = response.use { res ->
            val raw = runCatching { res.body?.string() }.getOrNull().orEmpty()
            if (res.isSuccessful) {
              ApiResult.Ok(raw)
            } else {
              ApiResult.Err(res.code, errorMessage(res.code, raw), raw.snapshot())
            }
          }
          if (continuation.isActive) continuation.resume(result)
        }
      })
    }
  }

  companion object {
    const val DEFAULT_TIMEOUT_SECONDS = 120L
    const val MAX_TIMEOUT_SECONDS = 900L
    private const val CONNECT_TIMEOUT_SECONDS = 15L
    private const val CALL_TIMEOUT_GRACE_SECONDS = 15L
    internal val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /** 无磁盘缓存，只走内存/连接复用 */
    fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
      .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .readTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .writeTimeout(DEFAULT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .cache(null)
      .retryOnConnectionFailure(true)
      .build()

    internal fun networkMessage(error: IOException): String = when (error) {
      is UnknownHostException -> "网络不可用：无法解析接口域名"
      is SocketTimeoutException -> "请求超时，请检查网络后重试"
      is SSLException -> "HTTPS 证书校验失败"
      else -> "网络异常：" + (error.message ?: error.javaClass.simpleName)
    }

    internal fun errorMessage(code: Int, raw: String): String {
      val root = MiniJson.parseOrNull(raw).asObjectMap()
      val fromError = root.childObject("error").text("message", "msg")
      val fromRoot = root.text("message", "msg")
      val detail = fromError ?: fromRoot
      return if (detail != null) {
        detail + "（HTTP " + code + "）"
      } else {
        httpHint(code) + "（HTTP " + code + "）"
      }
    }

    private fun httpHint(code: Int): String = when {
      code == 400 -> "请求参数有误"
      code == 401 -> "鉴权失败，请检查 API Key"
      code == 403 -> "无权访问该模型或接口"
      code == 404 -> "接口地址或模型不存在"
      code == 413 -> "请求体过大"
      code == 429 -> "请求过于频繁或额度不足"
      code in 500..599 -> "服务端错误，请稍后重试"
      else -> "请求失败"
    }
  }
}

/** JSON 请求体片段：文本原样写入 / 一段原始字节按 Base64 写入 */
internal sealed interface JsonPart {
  data class Text(val value: String) : JsonPart

  /**
   * 多个 chunk 视为**同一个** base64 值的分片：跨块分组正确、末尾只补一次 padding。
   * 需要多个独立 base64 值（多图）时，用多个 [Base64] 片段，中间插 [Text] 分隔符。
   */
  data class Base64(val chunks: List<ByteArray>) : JsonPart
}

/** 按片段流式写 JSON 体，Content-Length 精确算出来（避免 chunked 传输不被服务端接受） */
internal class JsonBody(private val parts: List<JsonPart>) : RequestBody() {

  override fun contentType() = ChatClient.JSON_MEDIA_TYPE

  override fun contentLength(): Long = parts.sumOf { partLength(it) }

  override fun writeTo(sink: BufferedSink) {
    for (part in parts) {
      when (part) {
        is JsonPart.Text -> sink.writeUtf8(part.value)
        is JsonPart.Base64 -> Base64Stream.write(sink.outputStream(), part.chunks)
      }
    }
    sink.flush()
  }

  private fun partLength(part: JsonPart): Long = when (part) {
    is JsonPart.Text -> part.value.toByteArray(Charsets.UTF_8).size.toLong()
    is JsonPart.Base64 -> {
      val bytes = part.chunks.sumOf { it.size.toLong() }
      4L * ((bytes + 2L) / 3L)
    }
  }
}

/** Base64 流式写出：跨 chunk 分组正确，末尾写 padding */
internal object Base64Stream {

  fun write(out: OutputStream, chunks: List<ByteArray>) {
    val encoder = Base64.getEncoder()
    val safe = NonClosingOutputStream(out)
    val stream = encoder.wrap(safe)
    for (chunk in chunks) {
      if (chunk.isNotEmpty()) stream.write(chunk)
    }
    // 写完剩余不满 3 字节的部分并补 '='；NonClosingOutputStream 保证底层 socket 不被关掉
    stream.close()
  }

  private class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
    override fun close() {
      flush()
    }
  }
}

/** 把字节数组按 [chunkSize] 切片（默认 64KB 且为 3 的倍数，便于连续编码） */
internal fun ByteArray.chunked(chunkSize: Int = DEFAULT_CHUNK_BYTES): List<ByteArray> {
  if (isEmpty()) return emptyList()
  val size = chunkSize.coerceAtLeast(3)
  val result = ArrayList<ByteArray>((this.size + size - 1) / size)
  var offset = 0
  while (offset < this.size) {
    val end = minOf(offset + size, this.size)
    result.add(copyOfRange(offset, end))
    offset = end
  }
  return result
}

internal const val DEFAULT_CHUNK_BYTES = 3 * 32 * 1024

/** baseUrl + path 拼接口地址，避免 "//" 与重复路径 */
internal fun joinUrl(baseUrl: String, path: String): String {
  val base = baseUrl.trim().trimEnd('/')
  val suffix = if (path.startsWith("/")) path else "/" + path
  if (base.isEmpty()) return suffix
  return if (base.endsWith(suffix)) base else base + suffix
}
