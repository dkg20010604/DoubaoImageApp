package com.doubao.imageapp.core.media

/**
 * 参考图（输入图）的真实格式：**按文件头判定**，不信任扩展名，也不信任
 * ContentResolver 返回的 MIME（相册/文件管理器经常把 PNG 报成 image/jpeg）。
 *
 * 火山方舟 `background=transparent` 要求输入恰好一张**带 alpha 通道的 PNG**；
 * 若只是把 JPEG 改个 .png 后缀，服务端仍会报：
 * `transparent background requires a PNG input: png: invalid format: not a PNG file`。
 */
enum class InputImageFormat(val mime: String) {
  PNG("image/png"),
  OTHER("image/jpeg");

  companion object {
    private val PNG_MAGIC = byteArrayOf(
      0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
      0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
    )

    /** header 至少要有 8 字节；不足或不是 PNG 魔数一律按 JPEG 处理（安全侧） */
    fun of(header: ByteArray): InputImageFormat =
      if (header.size >= PNG_MAGIC.size &&
        PNG_MAGIC.indices.all { header[it] == PNG_MAGIC[it] }
      ) PNG else OTHER

    fun isPng(header: ByteArray): Boolean = of(header) == PNG
  }
}

/**
 * 透明背景开关的唯一裁决点：候选页 UI 与生图请求共用同一份结果，
 * 避免「界面看着能开、请求没发」或「界面关着、请求却发了 transparent」。
 *
 * 规则（用户约定 + 官方约束）：
 * 1. 输入图不是 PNG → **强制关闭**，开关不可操作；
 * 2. 当前生图模型不支持 `background=transparent` → **强制关闭**；
 * 3. 两条都满足 → 由用户在「候选提示词页」自由开 / 关；
 * 4. 只有真正生效（[effective]）时才发 PNG 参考图、`background=transparent`、`output_format=png`。
 *    其它任何情况参考图一律 JPEG 编码，且请求里完全不带这两个参数。
 */
data class TransparentDecision(
  /** 开关是否可操作 */
  val available: Boolean,
  /** 本次请求是否真的走透明背景 */
  val effective: Boolean,
  /** 展示在候选页开关下方的说明（含强制关闭的原因） */
  val reason: String,
  /** 参考图上传时用的 data URL MIME */
  val referenceMime: String,
)

object TransparentGate {

  fun resolve(
    inputIsPng: Boolean,
    modelSupportsTransparent: Boolean,
    userEnabled: Boolean,
  ): TransparentDecision {
    val available = inputIsPng && modelSupportsTransparent
    val effective = available && userEnabled
    val reason = when {
      !modelSupportsTransparent ->
        "当前生图模型不支持透明背景，已强制关闭"
      !inputIsPng ->
        "输入图不是 PNG（按 JPEG 上传），透明背景已强制关闭"
      userEnabled ->
        "输入图是 PNG：以 PNG 上传，输出带 Alpha 通道的 PNG"
      else ->
        "输入图是 PNG，可开启透明背景（需带透明区域）"
    }
    return TransparentDecision(
      available = available,
      effective = effective,
      reason = reason,
      referenceMime = if (effective) InputImageFormat.PNG.mime else InputImageFormat.OTHER.mime,
    )
  }
}
