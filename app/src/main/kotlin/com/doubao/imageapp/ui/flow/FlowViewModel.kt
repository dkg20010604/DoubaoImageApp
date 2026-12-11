package com.doubao.imageapp.ui.flow

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.doubao.imageapp.core.image.ImageNormalizer
import com.doubao.imageapp.core.image.MultiImagePrompt
import com.doubao.imageapp.core.image.ReferenceRole
import com.doubao.imageapp.core.image.ReferenceSpec
import com.doubao.imageapp.core.image.RegionEditPrompt
import com.doubao.imageapp.core.image.SizeSpec
import com.doubao.imageapp.core.media.CropProcessor
import com.doubao.imageapp.core.media.CropRect
import com.doubao.imageapp.core.media.InputImageFormat
import com.doubao.imageapp.core.media.MediaStoreSaver
import com.doubao.imageapp.core.media.TransparentGate
import com.doubao.imageapp.data.api.ApiResult
import com.doubao.imageapp.data.api.ArkErrorHint
import com.doubao.imageapp.data.api.ArkImageClient
import com.doubao.imageapp.data.api.ChatClient
import com.doubao.imageapp.data.api.EnhanceRequest
import com.doubao.imageapp.data.api.GeneratedImage
import com.doubao.imageapp.data.api.ImageGenRequest
import com.doubao.imageapp.data.api.ImageGenRouter
import com.doubao.imageapp.data.api.PromptCandidate
import com.doubao.imageapp.data.api.PromptEnhancer
import com.doubao.imageapp.data.api.QwenImageClient
import com.doubao.imageapp.data.model.ImageModelSpec
import com.doubao.imageapp.data.model.ImageProvider
import com.doubao.imageapp.data.model.ModelCatalog
import com.doubao.imageapp.data.settings.AppSettings
import com.doubao.imageapp.data.settings.ChatSessionId
import com.doubao.imageapp.data.settings.SettingsRepository
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** 当前处于流程的哪一步 */
enum class FlowStep { CROP, PICK, CANDIDATES, RESULT, SETTINGS, MASK_BOX }

/** 编辑模式：单图直接提示词改（默认） / 遮罩区域框选改 / 多图参考改 */
enum class EditMode { SINGLE, MASK, MULTI }

/** 结果页自动保存状态（仅用于 UI 反馈；手动保存仍用 saved） */
enum class AutoSaveStatus { IDLE, SAVING, SAVED, FAILED }

data class FlowUiState(
  val step: FlowStep = FlowStep.PICK,
  /** 编辑模式：默认单图直接提示词改；抽屉里可切到遮罩框选编辑 */
  val editMode: EditMode = EditMode.SINGLE,
  // 选图 / 裁切
  val pickedUri: Uri? = null,
  val pickedWidth: Int = 0,      // 当前显示方向下的宽（旋转后已交换）
  val pickedHeight: Int = 0,
  val pickedBytes: Long = 0L,
  /** 输入图是否为真实 PNG（按文件头判定）；透明背景开关的唯一门控条件 */
  val inputIsPng: Boolean = false,
  /** 候选提示词页的透明背景开关；非 PNG / 不支持的模型会被强制钳制成 false */
  val transparentEnabled: Boolean = false,
  val thumbnail: ImageBitmap? = null,
  val cropPreview: ImageBitmap? = null,
  val cropBasePreview: ImageBitmap? = null,
  val cropRotation: Int = 0,
  val cropFineAngle: Float = 0f,
  val cropSafeRect: CropRect = CropRect.FULL,
  val cropRect: CropRect = CropRect.FULL,
  val plannedRefWidth: Int = 0,
  val plannedRefHeight: Int = 0,
  val requirement: String = "",
  // 遮罩框选编辑（相对「裁切后的图」归一化 0..1）
  /** 框选区域；FULL = 整张图（此时退化为普通编辑） */
  val regionRect: CropRect = CropRect.FULL,
  /** 用户对框选区域下的编辑指令，如「替换成花园」 */
  val regionInstruction: String = "",
  /** 遮罩模式单独的模型选择，只允许支持交互编辑的 Seedream 5.0 */
  val regionModelId: String = ModelCatalog.defaultRegionEditModelId,
  // 多图参考（多图修改模式）：第 1 张永远是主图（pickedUri），这里只存其余参考图
  /** 参考图列表，最多 [MultiImagePrompt.MAX_IMAGES] - 1 张；首张主图在 pickedUri 里 */
  val extras: List<ExtraImageUi> = emptyList(),
  /** 当前在选图页下方大图区展示的图片下标：0 = 主图，1..N = extras[下标-1] */
  val selectedPreviewIndex: Int = 0,
  /** 正在裁切的参考图在 [extras] 中的下标；-1 表示当前裁切的是主图 */
  val cropExtraIndex: Int = -1,
  /** 进入参考图裁切前的主图裁切状态快照，退出参考图裁切时原样恢复 */
  val mainCropSnapshot: MainCropSnapshot? = null,
  // 候选
  val candidates: List<CandidateUi> = emptyList(),
  val selectedId: String? = null,
  val editingCandidateId: String? = null,
  // 结果
  val resultBitmap: ImageBitmap? = null,
  val resultBytes: ByteArray? = null,
  val resultWidth: Int = 0,
  val resultHeight: Int = 0,
  val resultMime: String = "image/jpeg",
  val saved: Boolean = false,
  /** 自动保存状态：成功后结果页显示「已自动保存」，失败给可手动重试的提示 */
  val autoSaveStatus: AutoSaveStatus = AutoSaveStatus.IDLE,
  val autoSaveError: String = "",
  val sizeInfo: SizeInfoUi? = null,
  // 通用
  val busy: Boolean = false,
  val busyText: String = "",
  val error: String? = null,
  val testMessage: String? = null,
)

/**
 * 删除参考图后重算大图区选中下标。
 * 参考图 i 对应下标 i+1：删掉正选中的那张回到主图(0)，删掉它前面的则整体前移一位。
 */
internal fun nextSelectedPreviewIndex(selected: Int, removedExtraIndex: Int): Int = when {
  selected == removedExtraIndex + 1 -> 0
  selected > removedExtraIndex + 1 -> selected - 1
  else -> selected
}

/** 主图的裁切状态快照：参考图借用同一个裁切页，进入前存、退出后还原 */
data class MainCropSnapshot(
  val pickedWidth: Int,
  val pickedHeight: Int,
  val cropPreview: ImageBitmap?,
  val cropBasePreview: ImageBitmap?,
  val cropRotation: Int,
  val cropFineAngle: Float,
  val cropSafeRect: CropRect,
  val cropRect: CropRect,
  val plannedRefWidth: Int,
  val plannedRefHeight: Int,
)

/** 生成参考图的中间结果（全在内存里，不落盘） */
private data class Reference(
  val bytes: ByteArray,
  val width: Int,
  val height: Int,
  val quality: Int,
  val sourceW: Int,
  val sourceH: Int,
  val targetW: Int,
  val targetH: Int,
  val note: String,
  val mime: String = "image/jpeg",
)

/**
 * 全流程 ViewModel：选图 → 裁切/旋转 → 提示词增强 → 选一条 → 生图 → 保存。
 * 全程不落任何中间文件。
 */
class FlowViewModel(app: Application) : AndroidViewModel(app) {

  private val settingsRepository = SettingsRepository(app)
  private val normalizer = ImageNormalizer(app)
  private val cropProcessor = CropProcessor(app)
  private val saver = MediaStoreSaver(app)

  private val chatClient = ChatClient()
  private val enhancer = PromptEnhancer(chatClient)
  private val router = ImageGenRouter(ArkImageClient(chatClient), QwenImageClient(chatClient))

  private val downloadClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .build()

  val settings: StateFlow<AppSettings> = settingsRepository.settings

  private val _state = MutableStateFlow(FlowUiState())
  val state: StateFlow<FlowUiState> = _state.asStateFlow()

  // ------------------------------------------------------------------ 选图

  fun onPick(uri: Uri) {
    viewModelScope.launch { loadPicked(uri, extraUris = emptyList()) }
  }

  /**
   * 多图模式一次选多张：**第 1 张作主图**走裁切/生图主流程，其余暂存为参考图。
   * 已经有主图时，全部按参考图追加（受 6 张上限约束）。
   */
  fun onPickMulti(uris: List<Uri>) {
    if (uris.isEmpty()) return
    if (_state.value.pickedUri != null) {
      onAddExtras(uris)
    } else {
      viewModelScope.launch { loadPicked(uris.first(), extraUris = uris.drop(1)) }
    }
  }

  /** 追加参考图（多图模式）；超上限只收前几张并提示 */
  fun onAddExtras(uris: List<Uri>) {
    if (uris.isEmpty()) return
    val remain = MAX_UPLOAD - 1 - _state.value.extras.size
    if (remain <= 0) {
      _state.update { it.copy(error = "最多 $MAX_UPLOAD 张图（1 张主图 + ${MAX_UPLOAD - 1} 张参考图），请先删掉一些") }
      return
    }
    val accept = uris.take(remain)
    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "读取参考图…", error = null) }
      val added = withContext(Dispatchers.IO) { accept.map { ExtraImageUi(it, loadThumbnail(it)) } }
      _state.update {
        it.copy(
          extras = it.extras + added,
          busy = false,
          busyText = "",
          error = if (uris.size > remain) "最多 $MAX_UPLOAD 张图，只添加了前 ${accept.size} 张" else null,
        )
      }
    }
  }

  fun onRemoveExtra(index: Int) = _state.update {
    if (index !in it.extras.indices) return@update it
    val nextSelected = nextSelectedPreviewIndex(it.selectedPreviewIndex, index)
    it.copy(
      extras = it.extras.filterIndexed { i, _ -> i != index },
      selectedPreviewIndex = nextSelected,
      error = null,
    )
  }

  /** 点缩略图：切换下方大图区展示的图片（0 = 主图） */
  fun onSelectPreviewIndex(index: Int) = _state.update {
    it.copy(selectedPreviewIndex = index.coerceIn(0, it.extras.size))
  }

  /** 设置某张参考图的用途标签（只改这一张，不影响其它图的标签与选中项） */
  fun onSetExtraRole(index: Int, role: ReferenceRole) = _state.update {
    if (index !in it.extras.indices) return@update it
    it.copy(extras = it.extras.mapIndexed { i, e -> if (i == index) e.copy(role = role) else e })
  }

  /** 设置某张参考图的补充说明（UI 已限长，这里再兜一层清洗） */
  fun onSetExtraNote(index: Int, text: String) = _state.update {
    if (index !in it.extras.indices) return@update it
    val note = MultiImagePrompt.cleanNote(text)
    it.copy(extras = it.extras.mapIndexed { i, e -> if (i == index) e.copy(note = note) else e })
  }

  /** 候选页用途摘要：按当前模型的 maxImages 截断，保证与 onGenerate 实际发送的张数一致 */
  fun multiImageSummary(): String {
    val s = _state.value
    if (s.editMode != EditMode.MULTI || s.extras.isEmpty()) return ""
    val spec = ModelCatalog.imageModel(settingsRepository.settings.value.imageModelId)
    val max = spec?.maxImages ?: MultiImagePrompt.MAX_IMAGES
    val sent = s.extras.take((max - 1).coerceAtLeast(0))
    if (sent.isEmpty()) return ""
    return "将发送 ${sent.size + 1} 张图 · 1 主图 + " + sent.joinToString(" + ") { it.role.shortLabel }
  }

  private suspend fun loadPicked(uri: Uri, extraUris: List<Uri>) {
    _state.update { it.copy(busy = true, busyText = "读取图片…", error = null) }
    try {
      val size = withContext(Dispatchers.IO) { normalizer.sourceSize(uri) }
      val bytes = withContext(Dispatchers.IO) { queryFileSize(uri) }
      val isPng = withContext(Dispatchers.IO) { detectInputPng(uri) }
      val thumb = withContext(Dispatchers.IO) { loadThumbnail(uri) }
      val preview = withContext(Dispatchers.IO) { cropProcessor.loadPreview(uri) }
      val extras = withContext(Dispatchers.IO) {
        extraUris.take(MAX_UPLOAD - 1).map { ExtraImageUi(it, loadThumbnail(it)) }
      }
      _state.update {
        it.copy(
          step = FlowStep.CROP,
          pickedUri = uri,
          pickedWidth = size.width,
          pickedHeight = size.height,
          pickedBytes = bytes,
          inputIsPng = isPng,
          // 换图重置开关：默认关闭，且非 PNG 时会被 TransparentGate 强制关闭
          transparentEnabled = false,
          thumbnail = thumb,
          cropPreview = preview.asImageBitmap(),
          cropBasePreview = preview.asImageBitmap(),
          cropRotation = 0,
          cropFineAngle = 0f,
          cropSafeRect = CropRect.FULL,
          cropRect = CropRect.FULL,
          plannedRefWidth = 0,
          plannedRefHeight = 0,
          extras = extras,
          selectedPreviewIndex = 0,
          cropExtraIndex = -1,
          mainCropSnapshot = null,
          candidates = emptyList(),
          selectedId = null,
          resultBitmap = null,
          resultBytes = null,
          saved = false,
          sizeInfo = null,
          busy = false,
          busyText = "",
          requirement = "",
        )
      }
    } catch (t: Throwable) {
      _state.update { it.copy(busy = false, busyText = "", error = "读取图片失败：${t.friendly()}") }
    }
  }

  fun onCropCancel() {
    // 取消裁切：回到上一个可选图的状态；没图就回空态
    _state.update { st ->
      val snap = st.mainCropSnapshot
      st.copy(
        step = FlowStep.PICK,
        cropExtraIndex = -1,
        mainCropSnapshot = null,
        // 参考图裁切被取消：把主图的裁切状态原样还回去
        pickedWidth = snap?.pickedWidth ?: st.pickedWidth,
        pickedHeight = snap?.pickedHeight ?: st.pickedHeight,
        cropPreview = if (snap != null) snap.cropPreview else null,
        cropBasePreview = if (snap != null) snap.cropBasePreview else null,
        cropRect = snap?.cropRect ?: CropRect.FULL,
        cropRotation = snap?.cropRotation ?: 0,
        cropFineAngle = snap?.cropFineAngle ?: 0f,
        cropSafeRect = snap?.cropSafeRect ?: CropRect.FULL,
        plannedRefWidth = snap?.plannedRefWidth ?: 0,
        plannedRefHeight = snap?.plannedRefHeight ?: 0,
      )
    }
  }

  fun onRotateClockwise() = rotateBy(90)

  fun onRotateCounterClockwise() = rotateBy(-90)

  private fun rotateBy(delta: Int) {
    val s = _state.value
    val swapped = delta % 180 != 0
    _state.update {
      it.copy(
        cropRotation = ((s.cropRotation + delta) % 360 + 360) % 360,
        pickedWidth = if (swapped) s.pickedHeight else s.pickedWidth,
        pickedHeight = if (swapped) s.pickedWidth else s.pickedHeight,
      )
    }
    refreshCropPreview()
  }

  /** 任意角度微调（-45°..45°），用于把拍歪的图校正 */
  fun onFineAngleChange(angle: Float) {
    _state.update { it.copy(cropFineAngle = angle.coerceIn(-45f, 45f)) }
    refreshCropPreview()
  }

  /** 用「未旋转的预览」重新生成当前角度的预览，避免反复旋转累积重采样损失 */
  private fun refreshCropPreview() {
    val s = _state.value
    val base = s.cropBasePreview ?: return
    val total = s.cropRotation + s.cropFineAngle
    viewModelScope.launch {
      try {
        val result = withContext(Dispatchers.IO) {
          val bmp = cropProcessor.rotate(base.asAndroidBitmap(), total)
          bmp to safeCropRect(bmp.width.toFloat(), bmp.height.toFloat(), total)
        }
        _state.update { it.copy(cropPreview = result.first.asImageBitmap(), cropSafeRect = result.second) }
      } catch (t: Throwable) {
        _state.update { it.copy(error = "旋转失败：${t.friendly()}") }
      }
    }
  }

  /**
   * 旋转后能完整落在图片内的最大同比例矩形（居中），用来把裁切框收进有效区域，
   * 避免框到旋转产生的空白角。
   */
  private fun safeCropRect(w: Float, h: Float, totalDegrees: Float): CropRect {
    val deg = ((totalDegrees % 90f) + 90f) % 90f
    if (deg < 0.01f) return CropRect.FULL
    val rad = Math.toRadians(deg.toDouble())
    val c = abs(kotlin.math.cos(rad)).toFloat()
    val sn = abs(kotlin.math.sin(rad)).toFloat()
    val bw = w * c + h * sn
    val bh = w * sn + h * c
    val scale = minOf(w / (w * c + h * sn), h / (w * sn + h * c))
    val rw = w * scale
    val rh = h * scale
    return CropRect((bw - rw) / 2f / bw, (bh - rh) / 2f / bh, (bw + rw) / 2f / bw, (bh + rh) / 2f / bh)
  }

  fun onCropConfirm(rect: CropRect) {
    val s = _state.value
    val crop = rect.clamped()

    // 参考图裁切：裁完直接生成新的参考图文件替换该张（主图仍是「记裁切框、生成时再渲染」）
    if (s.cropExtraIndex >= 0) {
      confirmExtraCrop(s, crop)
      return
    }

    val cropW = (crop.width * s.pickedWidth).roundToInt().coerceAtLeast(16)
    val cropH = (crop.height * s.pickedHeight).roundToInt().coerceAtLeast(16)
    val planned = planReference(SizeSpec(cropW, cropH))

    // 主页面要展示「裁切后的图」，而不是原图缩略图：直接从当前预览位图上裁一块
    val croppedThumb = cropThumbnail(s.cropPreview, crop)

    _state.update {
      it.copy(
        // 遮罩模式裁切完直接进框选页；单图模式保持原逻辑回选图页写提示词
        step = if (it.editMode == EditMode.MASK) FlowStep.MASK_BOX else FlowStep.PICK,
        cropRect = crop,
        plannedRefWidth = planned.width,
        plannedRefHeight = planned.height,
        thumbnail = croppedThumb ?: it.thumbnail,
        error = null,
      )
    }
  }

  /** 从预览位图裁出与裁切框一致的缩略图（纯内存，不落盘） */
  private fun cropThumbnail(preview: ImageBitmap?, crop: CropRect): ImageBitmap? {
    val src = preview?.asAndroidBitmap() ?: return null
    if (src.isRecycled) return null
    return runCatching {
      val x = (crop.left * src.width).roundToInt().coerceIn(0, src.width - 1)
      val y = (crop.top * src.height).roundToInt().coerceIn(0, src.height - 1)
      val w = (crop.width * src.width).roundToInt().coerceIn(1, src.width - x)
      val h = (crop.height * src.height).roundToInt().coerceIn(1, src.height - y)
      val cut = if (x == 0 && y == 0 && w == src.width && h == src.height) {
        src
      } else {
        Bitmap.createBitmap(src, x, y, w, h)
      }
      cut.asImageBitmap()
    }.getOrNull()
  }

  /**
   * 参考图裁切确认：渲染裁切后的 JPEG 落到 cache，替换 extras[index]。
   * 裁切页共用主图那套状态，处理完必须把快照还原，否则主图卡片/再次裁切会显示参考图。
   */
  private fun confirmExtraCrop(s: FlowUiState, crop: CropRect) {
    val index = s.cropExtraIndex
    val extra = s.extras.getOrNull(index)
    if (extra == null) {
      onCropCancel()
      return
    }
    val rotation = s.cropRotation + s.cropFineAngle
    val thumb = cropThumbnail(s.cropPreview, crop)
    val snap = s.mainCropSnapshot
    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "裁切参考图…", error = null) }
      try {
        val rendered = withContext(Dispatchers.IO) {
          cropProcessor.render(
            uri = extra.uri,
            rect = crop,
            rotationDegrees = rotation,
            targetLongSide = EXTRA_REFERENCE_LONG_SIDE,
            align = 1,
            maxBytes = 3_000_000L,
          )
        }
        val file = withContext(Dispatchers.IO) {
          File(getApplication<Application>().cacheDir, "extra_crop_${System.currentTimeMillis()}.jpg")
            .also { it.writeBytes(rendered.bytes) }
        }
        val newThumb = thumb ?: withContext(Dispatchers.IO) {
          BitmapFactory.decodeFile(file.path)?.asImageBitmap()
        }
        _state.update { st ->
          st.restoreMainCrop(snap).copy(
            busy = false,
            busyText = "",
            step = FlowStep.PICK,
            cropExtraIndex = -1,
            mainCropSnapshot = null,
            extras = st.extras.mapIndexed { i, e ->
              // 用 copy 而非重建：裁切后仍保留该张图的 role/note 用途标签
              if (i == index) e.copy(uri = Uri.fromFile(file), thumbnail = newThumb) else e
            },
            error = null,
          )
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "裁切参考图失败：${t.friendly()}") }
      }
    }
  }

  /** 用快照还原主图裁切状态（快照为 null 时原样返回） */
  private fun FlowUiState.restoreMainCrop(snap: MainCropSnapshot?): FlowUiState =
    if (snap == null) {
      this
    } else {
      copy(
        pickedWidth = snap.pickedWidth,
        pickedHeight = snap.pickedHeight,
        cropPreview = snap.cropPreview,
        cropBasePreview = snap.cropBasePreview,
        cropRotation = snap.cropRotation,
        cropFineAngle = snap.cropFineAngle,
        cropSafeRect = snap.cropSafeRect,
        cropRect = snap.cropRect,
        plannedRefWidth = snap.plannedRefWidth,
        plannedRefHeight = snap.plannedRefHeight,
      )
    }

  /** 回裁切页重新调整（保留已选图与要求） */
  fun onEditCrop() {    val s = _state.value
    if (s.pickedUri == null) return
    // 从参考图裁切回来后再进主图裁切：清掉参考图目标，避免裁切结果写错地方
    _state.update { it.copy(step = FlowStep.CROP, cropExtraIndex = -1, mainCropSnapshot = null) }
  }

  /**
   * 裁切某张参考图：裁切页是主图专用的，所以先把主图的裁切状态存成快照，
   * 退出（确认或取消）时再还原，避免两张图的裁切框/旋转互相污染。
   */
  fun onEditExtraCrop(index: Int) {
    val s = _state.value
    val extra = s.extras.getOrNull(index) ?: return
    val snapshot = MainCropSnapshot(
      pickedWidth = s.pickedWidth,
      pickedHeight = s.pickedHeight,
      cropPreview = s.cropPreview,
      cropBasePreview = s.cropBasePreview,
      cropRotation = s.cropRotation,
      cropFineAngle = s.cropFineAngle,
      cropSafeRect = s.cropSafeRect,
      cropRect = s.cropRect,
      plannedRefWidth = s.plannedRefWidth,
      plannedRefHeight = s.plannedRefHeight,
    )
    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "读取图片…", error = null) }
      try {
        val size = withContext(Dispatchers.IO) { normalizer.sourceSize(extra.uri) }
        val preview = withContext(Dispatchers.IO) { cropProcessor.loadPreview(extra.uri) }
        _state.update {
          it.copy(
            step = FlowStep.CROP,
            cropExtraIndex = index,
            mainCropSnapshot = snapshot,
            pickedWidth = size.width,
            pickedHeight = size.height,
            cropPreview = preview.asImageBitmap(),
            cropBasePreview = preview.asImageBitmap(),
            cropRotation = 0,
            cropFineAngle = 0f,
            cropSafeRect = CropRect.FULL,
            cropRect = CropRect.FULL,
            busy = false,
            busyText = "",
          )
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "读取图片失败：${t.friendly()}") }
      }
    }
  }

  fun onRequirementChange(text: String) = _state.update { it.copy(requirement = text, error = null) }

  // ------------------------------------------------------------------ 编辑模式

  /**
   * 抽屉里切换编辑模式。切换即回到选图页并清空当前流程，避免两种模式的图/提示词互相串味；
   * 设置与 API Key 不受影响（单独存）。
   */
  fun onSwitchMode(mode: EditMode) {
    _state.update {
      FlowUiState(
        step = FlowStep.PICK,
        editMode = mode,
        regionModelId = it.regionModelId,
      )
    }
  }

  fun onRegionRectChange(rect: CropRect) = _state.update {
    it.copy(regionRect = rect.clamped(), error = null)
  }

  fun onRegionInstructionChange(text: String) = _state.update {
    it.copy(regionInstruction = text, error = null)
  }

  /** 遮罩模式模型切换：只允许支持交互编辑的型号，非法 id 直接忽略 */
  fun onRegionModelChange(id: String) {
    if (ModelCatalog.regionEditModels.any { it.id == id }) {
      _state.update { it.copy(regionModelId = id, error = null) }
    }
  }

  /** 从框选页回退：回到裁切后的选图页，图还在，可重新裁切 */
  fun onBackFromMaskBox() = _state.update { it.copy(step = FlowStep.PICK, error = null) }

  /** 框选页里点「重新裁切」 */
  fun onEditCropFromMask() = _state.update { it.copy(step = FlowStep.CROP, error = null) }

  // -------------------------------------------------------------- 提示词增强

  fun onEnhance() {
    val s = _state.value
    val uri = s.pickedUri ?: return
    if (s.requirement.isBlank()) return

    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "正在读图并生成候选提示词…", error = null) }
      try {
        val cfg = settingsRepository.settings.value
        val spec = resolveChatSpec(cfg) ?: run {
          _state.update { it.copy(busy = false, busyText = "", error = "未配置可用的增强模型") }
          return@launch
        }

        // 预览图：有裁切就按裁切框重绘，否则缩原图
        val previewBytes = withContext(Dispatchers.IO) { buildPreviewBytes(uri, s, PREVIEW_LONG_SIDE) }
        val base64 = Base64.encodeToString(previewBytes, Base64.NO_WRAP)

        val request = EnhanceRequest(
          userRequest = s.requirement,
          previewJpegBase64 = base64,
          count = cfg.candidateCount,
        )
        val apiKey = resolveChatKey(cfg)

        when (val result = enhancer.enhance(request, spec, apiKey, spec.baseUrl, spec.id, chatHeaders(spec.baseUrl, cfg, uri))) {
          is ApiResult.Ok -> {
            val list = result.value.map { it.toUi() }
            if (list.isEmpty()) {
              _state.update { it.copy(busy = false, busyText = "", error = "模型没有返回可用提示词，请重试") }
            } else {
              _state.update {
                it.copy(
                  step = FlowStep.CANDIDATES,
                  candidates = list,
                  selectedId = list.first().id,
                  busy = false,
                  busyText = "",
                  error = null,
                )
              }
            }
          }
          is ApiResult.Err -> _state.update {
            it.copy(busy = false, busyText = "", error = "提示词增强失败：${result.message}")
          }
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "提示词增强失败：${t.friendly()}") }
      }
    }
  }

  /**
   * 选图页主按钮的统一入口：按「跳过提示词增强」开关分流。
   * - 关闭（默认）：走 [onEnhance] 调增强模型生成多条候选；
   * - 开启：不联网，直接用用户原文作为唯一候选进入选模型阶段。
   */
  fun onProceed() {
    if (settingsRepository.settings.value.skipPromptEnhance) {
      onSkipEnhance()
    } else {
      onEnhance()
    }
  }

  /** 跳过增强：用户原文即提示词，构造单条候选直接进 CANDIDATES（不访问 DeepSeek） */
  private fun onSkipEnhance() {
    val s = _state.value
    val uri = s.pickedUri ?: return
    val text = s.requirement.trim()
    if (text.isEmpty()) return
    _state.update {
      it.copy(
        step = FlowStep.CANDIDATES,
        candidates = listOf(
          CandidateUi(
            id = "raw",
            title = "我的描述",
            prompt = text,
            styleTags = emptyList(),
            negativePrompt = "",
          ),
        ),
        selectedId = "raw",
        busy = false,
        busyText = "",
        error = null,
      )
    }
  }

  fun onSelectCandidate(id: String) = _state.update { it.copy(selectedId = id, error = null) }

  fun onStartEditCandidate(id: String) = _state.update { it.copy(editingCandidateId = id) }

  fun onCancelEditCandidate() = _state.update { it.copy(editingCandidateId = null) }

  fun onSaveCandidateEdit(id: String, newPrompt: String) {
    _state.update { st ->
      st.copy(
        editingCandidateId = null,
        candidates = st.candidates.map { if (it.id == id) it.copy(prompt = newPrompt) else it },
      )
    }
  }

  // ------------------------------------------------------------------- 生图

  fun onGenerate() {
    val s = _state.value
    val uri = s.pickedUri ?: return
    val selected = s.candidates.firstOrNull { it.id == s.selectedId } ?: return

    viewModelScope.launch {
      _state.update {
        it.copy(
          busy = true,
          busyText = "正在生成（约 10–60 秒）…",
          error = null,
          autoSaveStatus = AutoSaveStatus.IDLE,
          autoSaveError = "",
        )
      }
      try {
        val cfg = settingsRepository.settings.value
        val spec = ModelCatalog.imageModel(cfg.imageModelId)
          ?: ModelCatalog.imageModel(ModelCatalog.defaultImageModelId)!!

        // 参考图与出图共用同一组尺寸：按裁切后比例、按档位出满 maxPixels，
        // 保证「发送像素量 = 出图像素量」，UI 上两处显示也完全一致。
        val cropW = (s.cropRect.width * s.pickedWidth).roundToInt().coerceAtLeast(16)
        val cropH = (s.cropRect.height * s.pickedHeight).roundToInt().coerceAtLeast(16)
        val (outW, outH) = ModelCatalog.syncedSize(spec, cropW, cropH)

        // 透明背景唯一裁决点：只有「输入是真 PNG + 模型支持 + 用户在候选页打开」才生效。
        // 生效时参考图必须编码成 PNG（带 Alpha），否则方舟会报
        // "transparent background requires a PNG input"。其它情况一律 JPEG 且不带 background。
        // 多图时强制走 JPEG：多张图共用同一个 data URL MIME，混入 PNG 会让其余图前缀错乱。
        val extras = if (s.editMode == EditMode.MULTI) {
          s.extras.take((spec.maxImages - 1).coerceAtLeast(0))
        } else {
          emptyList()
        }
        val transparent = TransparentGate.resolve(
          inputIsPng = s.inputIsPng,
          modelSupportsTransparent = spec.supportsTransparent && extras.isEmpty(),
          userEnabled = s.transparentEnabled,
        )
        val reference = withContext(Dispatchers.IO) {
          buildReference(uri, s, spec, outW, outH, transparent.effective)
        }

        // 多图：主图在前（顺序即 prompt 里的「图 1、图 2…」），其余按模型长边归一化
        val extraImages = withContext(Dispatchers.IO) {
          val longSide = spec.referenceLongSide.takeIf { it > 0 } ?: EXTRA_REFERENCE_LONG_SIDE
          extras.map { normalizer.makePreview(it.uri, longSide).bytes }
        }
        val allBase64 = listOf(Base64.encodeToString(reference.bytes, Base64.NO_WRAP)) +
          extraImages.map { Base64.encodeToString(it, Base64.NO_WRAP) }
        // 用途列表必须由「截断后的 extras」生成：prompt 里的「图 N」与 allBase64 数组下标一一对应，
        // 若按 UI 上的 6 张生成，Qwen 3.0（只发 3 张）会点名不存在的图、编号错位改错图。
        val prompt = MultiImagePrompt.build(
          selected.prompt,
          extras.take(allBase64.size - 1).map { ReferenceSpec(it.role, it.note) },
        )

        val request = ImageGenRequest(
          modelId = spec.id,
          prompt = prompt,
          referenceJpegBase64 = allBase64,
          size = "${outW}x$outH",
          responseFormat = "url",
          watermark = cfg.watermark,
          negativePrompt = if (spec.supportsNegativePrompt) selected.negativePrompt else "",
          background = if (transparent.effective) "transparent" else "",
          outputFormat = if (transparent.effective) "png" else "",
          referenceMime = transparent.referenceMime,
        )

        val apiKey = if (spec.provider == ImageProvider.QWEN) cfg.qwenApiKey else cfg.arkApiKey
        val baseUrl = if (spec.provider == ImageProvider.QWEN) cfg.qwenBaseUrl else cfg.arkBaseUrl

        when (val result = router.generate(spec, request, apiKey, baseUrl)) {
          is ApiResult.Err -> _state.update {
            it.copy(busy = false, busyText = "", error = "生图失败：${result.message}" + arkHint(result.message))
          }
          is ApiResult.Ok -> {
            _state.update { it.copy(busyText = "正在接收图片…") }
            val bytes = withContext(Dispatchers.IO) { fetchResultBytes(result.value) }
            if (bytes == null) {
              _state.update { it.copy(busy = false, busyText = "", error = "生图成功但取图失败，请重试") }
              return@launch
            }
            val (bm, mime) = withContext(Dispatchers.IO) { decodeResult(bytes) }
            _state.update {
              it.copy(
                step = FlowStep.RESULT,
                busy = false,
                busyText = "",
                resultBitmap = bm?.asImageBitmap(),
                resultBytes = bytes,
                // 用请求尺寸而不是解码预览位图的尺寸：decodeResult 会对近正方形大图
                // 做 inSampleSize 采样，直接取 bm.width 会把 4096x4096 显示成 1024x1024。
                resultWidth = outW,
                resultHeight = outH,
                resultMime = mime,
                saved = false,
                autoSaveStatus = AutoSaveStatus.IDLE,
                autoSaveError = "",
                error = null,
                sizeInfo = SizeInfoUi(
                  originalWidth = reference.sourceW,
                  originalHeight = reference.sourceH,
                  targetWidth = reference.targetW,
                  targetHeight = reference.targetH,
                  outputWidth = outW,
                  outputHeight = outH,
                  outputBytes = reference.bytes.size.toLong(),
                  jpegQuality = reference.quality,
                  uploadFormat = if (reference.mime == "image/png") "PNG 无损" else "JPEG q${reference.quality}",
                  elapsedMs = 0,
                  note = buildString {
                    append(reference.note)
                    if (allBase64.size > 1) {
                      append(" · 多图参考 ${allBase64.size} 张（1 张主图 + ${allBase64.size - 1} 张参考）")
                      val roles = extras.joinToString(" + ") { it.role.shortLabel }
                      if (roles.isNotEmpty()) append("，用途：$roles")
                      if (extras.size < s.extras.size) {
                        append("；当前模型最多 ${spec.maxImages} 张，超出部分未发送")
                      }
                    }
                  },
                ),
              )
            }
            // 出图成功即自动写入相册；失败只给提示，不影响已展示的结果与手动保存。
            if (cfg.autoSave) autoSaveResult(bytes, mime)
          }
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "生图失败：${t.friendly()}") }
      }
    }
  }

  fun onRetry() = onGenerate()

  // --------------------------------------------------------------- 遮罩区域编辑

  /**
   * 框选区域编辑：把用户在裁切后图片上画的矩形转成官方 `<bbox>` 坐标写进 prompt，
   * 只让模型重绘框内。参考图、出图尺寸、结果解码/保存全部复用单图模式的同一套实现。
   */
  fun onMaskGenerate() {
    val s = _state.value
    val uri = s.pickedUri ?: return
    if (s.regionInstruction.isBlank()) {
      _state.update { it.copy(error = "请先写下要怎么改这个区域") }
      return
    }

    viewModelScope.launch {
      _state.update {
        it.copy(
          busy = true,
          busyText = "正在按框选区域修改（约 10–60 秒）…",
          error = null,
          autoSaveStatus = AutoSaveStatus.IDLE,
          autoSaveError = "",
        )
      }
      try {
        val cfg = settingsRepository.settings.value
        val spec = ModelCatalog.imageModel(s.regionModelId)
          ?.takeIf { it.supportsRegionEdit }
          ?: ModelCatalog.regionEditModels.firstOrNull()
        if (spec == null) {
          _state.update { it.copy(busy = false, busyText = "", error = "没有可用的区域编辑模型") }
          return@launch
        }

        // 框选坐标是相对「裁切后的图」，参考图同样从裁切框渲染，二者坐标系一致
        val cropW = (s.cropRect.width * s.pickedWidth).roundToInt().coerceAtLeast(16)
        val cropH = (s.cropRect.height * s.pickedHeight).roundToInt().coerceAtLeast(16)
        val (outW, outH) = ModelCatalog.syncedSize(spec, cropW, cropH)

        val reference = withContext(Dispatchers.IO) {
          buildReference(uri, s, spec, outW, outH, outputPng = false)
        }
        val prompt = RegionEditPrompt.build(s.regionInstruction, s.regionRect)

        val request = ImageGenRequest(
          modelId = spec.id,
          prompt = prompt,
          referenceJpegBase64 = listOf(Base64.encodeToString(reference.bytes, Base64.NO_WRAP)),
          size = "${outW}x$outH",
          responseFormat = "url",
          watermark = cfg.watermark,
          // 交互编辑走官方示例口径：JPEG 输入、不带 background/output_format
          referenceMime = "image/jpeg",
        )

        val apiKey = cfg.arkApiKey
        val baseUrl = cfg.arkBaseUrl

        when (val result = router.generate(spec, request, apiKey, baseUrl)) {
          is ApiResult.Err -> _state.update {
            it.copy(busy = false, busyText = "", error = "区域编辑失败：${result.message}" + arkHint(result.message))
          }
          is ApiResult.Ok -> {
            _state.update { it.copy(busyText = "正在接收图片…") }
            val bytes = withContext(Dispatchers.IO) { fetchResultBytes(result.value) }
            if (bytes == null) {
              _state.update { it.copy(busy = false, busyText = "", error = "区域编辑成功但取图失败，请重试") }
              return@launch
            }
            val (bm, mime) = withContext(Dispatchers.IO) { decodeResult(bytes) }
            _state.update {
              it.copy(
                step = FlowStep.RESULT,
                busy = false,
                busyText = "",
                resultBitmap = bm?.asImageBitmap(),
                resultBytes = bytes,
                resultWidth = outW,
                resultHeight = outH,
                resultMime = mime,
                saved = false,
                autoSaveStatus = AutoSaveStatus.IDLE,
                autoSaveError = "",
                error = null,
                sizeInfo = SizeInfoUi(
                  originalWidth = reference.sourceW,
                  originalHeight = reference.sourceH,
                  targetWidth = reference.targetW,
                  targetHeight = reference.targetH,
                  outputWidth = outW,
                  outputHeight = outH,
                  outputBytes = reference.bytes.size.toLong(),
                  jpegQuality = reference.quality,
                  uploadFormat = "JPEG q${reference.quality}",
                  elapsedMs = 0,
                  note = "框选区域编辑 · " + ModelCatalog.imageModelShortName(spec.id) + " · " + reference.note,
                ),
              )
            }
            if (cfg.autoSave) autoSaveResult(bytes, mime)
          }
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "区域编辑失败：${t.friendly()}") }
      }
    }
  }

  /** 遮罩模式结果页返回：回框选页而不是候选页 */
  fun onBackFromMaskResult() = _state.update { it.copy(step = FlowStep.MASK_BOX, error = null) }

  // ------------------------------------------------------------------- 保存

  fun onSave() {
    val s = _state.value
    val bytes = s.resultBytes ?: return
    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "正在保存到相册…", error = null) }
      try {
        writeResultToGallery(bytes, s.resultMime)
        _state.update {
          it.copy(
            busy = false,
            busyText = "",
            saved = true,
            autoSaveStatus = AutoSaveStatus.IDLE,
            autoSaveError = "",
          )
        }
      } catch (t: Throwable) {
        _state.update { it.copy(busy = false, busyText = "", error = "保存失败：${t.friendly()}") }
      }
    }
  }

  /** 自动保存与手动保存共用的唯一写入点：按真实 MIME 决定扩展名，全程不落中间文件 */
  private suspend fun writeResultToGallery(bytes: ByteArray, mime: String) {
    val ext = if (mime.contains("png")) "png" else "jpg"
    withContext(Dispatchers.IO) {
      saver.saveFromBytes(bytes, MediaStoreSaver.newFileName(extension = ext), mime)
    }
  }

  /** 生成成功后自动写相册；不占用 busy（结果图立即可见），失败可手动重试 */
  private fun autoSaveResult(bytes: ByteArray, mime: String) {
    viewModelScope.launch {
      _state.update { it.copy(autoSaveStatus = AutoSaveStatus.SAVING, autoSaveError = "") }
      try {
        writeResultToGallery(bytes, mime)
        _state.update { it.copy(saved = true, autoSaveStatus = AutoSaveStatus.SAVED) }
      } catch (t: Throwable) {
        _state.update {
          it.copy(
            autoSaveStatus = AutoSaveStatus.FAILED,
            autoSaveError = "自动保存失败：${t.friendly()}，可点右下角「保存到相册」重试",
          )
        }
      }
    }
  }

  /** 换一张图：保留当前编辑模式，只清空流程状态 */
  fun onRestart() = _state.update {
    FlowUiState(
      step = FlowStep.PICK,
      editMode = it.editMode,
      regionModelId = it.regionModelId,
    )
  }

  /** 结果页返回到候选列表（保留已生成的候选与选择） */
  fun onBackToCandidates() {
    _state.update { it.copy(step = FlowStep.CANDIDATES, error = null) }
  }

  // ------------------------------------------------------------------ 设置

  fun onSettings() = _state.update { it.copy(step = FlowStep.SETTINGS, error = null) }

  fun onCloseSettings() {
    val hadResult = _state.value.resultBytes != null
    _state.update { it.copy(step = if (hadResult) FlowStep.RESULT else FlowStep.PICK) }
    val s = _state.value
    if (s.pickedWidth > 0) {
      val cropW = (s.cropRect.width * s.pickedWidth).roundToInt().coerceAtLeast(16)
      val cropH = (s.cropRect.height * s.pickedHeight).roundToInt().coerceAtLeast(16)
      val planned = planReference(SizeSpec(cropW, cropH))
      _state.update { it.copy(plannedRefWidth = planned.width, plannedRefHeight = planned.height) }
    }
  }

  fun updateSettings(block: (AppSettings) -> AppSettings) = settingsRepository.update(block)

  /** 关掉测试结果弹窗 */
  fun dismissTestMessage() {
    _state.update { it.copy(testMessage = null) }
  }

  fun onTestConnection() {
    viewModelScope.launch {
      _state.update { it.copy(busy = true, busyText = "正在测试连接…", testMessage = null) }
      val cfg = settingsRepository.settings.value
      val spec = resolveChatSpec(cfg)
      val lines = mutableListOf<String>()
      try {
        if (spec == null) {
          lines += "✗ 未知的增强模型：${cfg.chatModelId}"
        } else {
          val key = resolveChatKey(cfg)
          if (key.isBlank()) {
            lines += "✗ 增强模型的 API Key 还没填"
          } else {
            val body =
              """{"model":"${spec.id}","messages":[{"role":"user","content":"ping"}],"max_tokens":1,"stream":false}"""
            when (val r = chatClient.postJson(joinUrl(spec.baseUrl, "/chat/completions"), key, body, 60, chatHeaders(spec.baseUrl, cfg))) {
              is ApiResult.Ok -> lines += "✓ 增强模型可用（${spec.label}）"
              is ApiResult.Err -> lines += "✗ 增强模型失败：HTTP ${r.httpCode} ${r.message}"
            }
          }
        }
        lines += if (cfg.qwenApiKey.isBlank()) "✗ 百炼 Qwen Key 未填" else "○ Qwen Key 已填（未实测，避免产生费用）"
        lines += if (cfg.arkApiKey.isBlank()) "○ 方舟 Key 未填（不用 Seedream 可忽略）" else "○ 方舟 Key 已填（未实测）"
      } catch (t: Throwable) {
        lines += "✗ 测试异常：${t.friendly()}"
      }
      _state.update { it.copy(busy = false, busyText = "", testMessage = lines.joinToString("\n")) }
    }
  }

  // ------------------------------------------------------------- 内部实现

  private fun keyForChat(baseUrl: String, cfg: AppSettings): String =
    if (baseUrl.contains("deepseek", ignoreCase = true)) cfg.chatApiKey else cfg.arkApiKey

  /** 主页面展示的「参考图 / 出图」尺寸：与实际上传、实际出图完全同一组 */
  private fun planReference(src: SizeSpec): SizeSpec {
    val cfg = settingsRepository.settings.value
    val spec = ModelCatalog.imageModel(cfg.imageModelId)
      ?: ModelCatalog.imageModel(ModelCatalog.defaultImageModelId)!!
    val (w, h) = ModelCatalog.syncedSize(spec, src.width, src.height)
    return SizeSpec(w, h)
  }

  /** 增强用的预览图：有裁切/旋转就走裁切渲染，否则直接缩原图 */
  private suspend fun buildPreviewBytes(uri: Uri, s: FlowUiState, longSide: Int): ByteArray {
    return if (s.cropRotation != 0 || s.cropFineAngle != 0f || s.cropRect != CropRect.FULL) {
      cropProcessor.render(
        uri = uri,
        rect = s.cropRect,
        rotationDegrees = s.cropRotation + s.cropFineAngle,
        targetLongSide = longSide,
        align = 1,
        maxBytes = 800_000L,
      ).bytes
    } else {
      normalizer.makePreview(uri, longSide).bytes
    }
  }

  /** 生成参考图：裁切/旋转 → 精确缩放到与出图同一组宽高（发送像素量 = 出图像素量） */
  private suspend fun buildReference(
    uri: Uri,
    s: FlowUiState,
    spec: ImageModelSpec,
    targetW: Int,
    targetH: Int,
    outputPng: Boolean,
  ): Reference {
    val cropW = (s.cropRect.width * s.pickedWidth).roundToInt().coerceAtLeast(16)
    val cropH = (s.cropRect.height * s.pickedHeight).roundToInt().coerceAtLeast(16)
    val cropSrc = SizeSpec(cropW, cropH)

    val rendered = cropProcessor.render(
      uri = uri,
      rect = s.cropRect,
      rotationDegrees = s.cropRotation + s.cropFineAngle,
      targetLongSide = max(targetW, targetH),
      targetWidth = targetW,
      targetHeight = targetH,
      align = 1, // 目标尺寸已由 outputSizeForMax 做过 16 对齐，不再二次对齐
      maxBytes = REFERENCE_MAX_BYTES,
      outputPng = outputPng,
    )

    val errPct = if (cropSrc.pixels > 0) {
      abs(rendered.width.toDouble() / rendered.height - arOf(cropSrc)) / arOf(cropSrc) * 100.0
    } else 0.0

    val note = buildString {
      append(if (s.cropRotation != 0 || s.cropFineAngle != 0f) "已旋转 ${(s.cropRotation + s.cropFineAngle).toInt()}°；" else "")
      if (s.cropRect != CropRect.FULL) append("已裁切；")
      append(
        "参考图与出图同为 ${rendered.width}×${rendered.height}" +
          "（出满 ${"%.2f".format(spec.maxPixels / 1_000_000.0)}MP 档位）"
      )
      append(if (outputPng) " · 透明背景：PNG 无损编码（保留 Alpha）" else " · JPEG 编码")
      append("，比例误差 %.2f%%".format(errPct))
    }

    return Reference(
      bytes = rendered.bytes,
      width = rendered.width,
      height = rendered.height,
      quality = rendered.quality,
      sourceW = s.pickedWidth,
      sourceH = s.pickedHeight,
      targetW = targetW,
      targetH = targetH,
      note = note,
      mime = rendered.mime,
    )
  }

  private fun arOf(s: SizeSpec): Double = s.width.toDouble() / s.height

  private fun fetchResultBytes(image: GeneratedImage): ByteArray? {
    image.b64Json?.takeIf { it.isNotBlank() }?.let { b64 ->
      return runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
    }
    val url = image.url ?: return null
    val request = Request.Builder().url(url).get().build()
    return runCatching {
      downloadClient.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) return null
        resp.body?.bytes()
      }
    }.getOrNull()
  }

  private fun decodeResult(bytes: ByteArray): Pair<Bitmap?, String> {
    val mime = if (bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) {
      "image/png"
    } else {
      "image/jpeg"
    }
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    var sample = 1
    while (opts.outWidth / (sample * 2) >= UI_MAX_SIDE && opts.outHeight / (sample * 2) >= UI_MAX_SIDE) {
      sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    return runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) }.getOrNull() to mime
  }

  private fun loadThumbnail(uri: Uri): ImageBitmap? {
    val ctx = getApplication<Application>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      // 系统相机写入的 FileProvider Uri 不一定支持 loadThumbnail，失败时回退到流解码
      runCatching { ctx.contentResolver.loadThumbnail(uri, Size(640, 640), null) }
        .getOrNull()?.let { return it.asImageBitmap() }
    }
    return runCatching { decodeThumbnailFromStream(uri) }.getOrNull()
  }

  private fun decodeThumbnailFromStream(uri: Uri): ImageBitmap? {
    val ctx = getApplication<Application>()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
      ?: return null
    var sample = 1
    while (opts.outWidth / (sample * 2) >= 480) sample *= 2
    return ctx.contentResolver.openInputStream(uri)?.use {
      BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap()
    }
  }

  private fun queryFileSize(uri: Uri): Long = runCatching {
    getApplication<Application>().contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
  }.getOrDefault(0L)

  /** 读文件头判断输入图是否为真 PNG：不信扩展名，也不信相册返回的 MIME */
  private fun detectInputPng(uri: Uri): Boolean = runCatching {
    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
      val header = ByteArray(8)
      var total = 0
      while (total < header.size) {
        val n = input.read(header, total, header.size - total)
        if (n < 0) break
        total += n
      }
      InputImageFormat.isPng(header.copyOf(total))
    } ?: false
  }.getOrDefault(false)

  /**
   * 候选提示词页切换透明背景。用 [TransparentGate] 做唯一裁决：
   * 非 PNG 输入 / 当前模型不支持时直接钳制成 false，杜绝误发 transparent。
   */
  fun onToggleTransparent(enabled: Boolean) {
    _state.update { st ->
      val spec = ModelCatalog.imageModel(settingsRepository.settings.value.imageModelId)
      val decision = TransparentGate.resolve(
        inputIsPng = st.inputIsPng,
        modelSupportsTransparent = spec?.supportsTransparent == true,
        userEnabled = enabled,
      )
      st.copy(transparentEnabled = decision.effective)
    }
  }

  private fun PromptCandidate.toUi() = CandidateUi(
    id = id,
    title = title.ifBlank { "方案" },
    prompt = prompt,
    styleTags = styleTags,
    negativePrompt = negativePrompt,
  )

  private fun joinUrl(base: String, path: String): String = base.trimEnd('/') + path

  private fun Throwable.friendly(): String =
    message?.takeIf { it.isNotBlank() } ?: this::class.java.simpleName

  /** 自定义（OpenAI 兼容）优先，否则用内置模型 */
  private fun resolveChatSpec(cfg: AppSettings): com.doubao.imageapp.data.model.ChatModelSpec? {
    if (cfg.chatUseCustom && cfg.customChatBaseUrl.isNotBlank() && cfg.customChatModelId.isNotBlank()) {
      return com.doubao.imageapp.data.model.ChatModelSpec(
        id = cfg.customChatModelId.trim(),
        label = "自定义：" + cfg.customChatModelId.trim(),
        baseUrl = cfg.customChatBaseUrl.trim(),
        supportsVision = cfg.customChatSupportsVision,
        supportsJsonMode = true,
        defaultDetail = "high",
        maxImageSide = 2048,
      )
    }
    return ModelCatalog.chatModel(cfg.chatModelId)
      ?: ModelCatalog.chatModel(ModelCatalog.defaultChatModelId)
  }
  private fun resolveChatKey(cfg: AppSettings): String =
    if (cfg.chatUseCustom) cfg.customChatApiKey else cfg.customChatApiKey.ifBlank { keyForChat(cfg.chatBaseUrl, cfg) }

  /**
   * 方舟报错提示：委托给 [ArkErrorHint] 纯逻辑层，便于单测。
   * 真人隐私（PrivacyInformation）与版权审核（PolicyViolation）走两条独立提示，
   * 不再合并成一条把「真人改图」误导向版权问题。
   */
  private fun arkHint(message: String): String = ArkErrorHint.hint(message)

  /**
   * OpenCode（Console / Go）要求每条请求带 `x-opencode-session`；其它厂商不需要，返回空表。
   *
   * session 按图片维度派生：同一张图（同一 URI）复用同一条会话与提示词缓存，
   * 换图即换会话，避免不同图片的上下文串味。无图场景（测试连接 ping）回退到安装级种子。
   */
  private fun chatHeaders(
    baseUrl: String,
    cfg: AppSettings,
    imageUri: Uri? = null,
  ): Map<String, String> =
    if (baseUrl.contains("opencode.ai", ignoreCase = true)) {
      val id = imageUri?.let { ChatSessionId.forImage(cfg.chatSessionId, it.toString()) }
        ?: cfg.chatSessionId
      mapOf("x-opencode-session" to id)
    } else {
      emptyMap()
    }

  companion object {
    /** 多图模式单次最多上传张数（含主图）：1 张主图 + 5 张参考图 */
    const val MAX_UPLOAD = MultiImagePrompt.MAX_IMAGES

    private const val PREVIEW_LONG_SIDE = 1280
    /** 参考图（非主图）没有出图尺寸要求，长边压到这个值即可，避免多图上传过大 */
    private const val EXTRA_REFERENCE_LONG_SIDE = 2048
    // 参考图放大到出图档位后像素量翻数倍，放宽到 8MB（仍低于两家 10MB 输入图上限），
    // 避免为了压到 3MB 把 JPEG 降到低质量、反而损失参考图细节。
    private const val REFERENCE_MAX_BYTES = 8_000_000L
    private const val UI_MAX_SIDE = 1080
  }
}
