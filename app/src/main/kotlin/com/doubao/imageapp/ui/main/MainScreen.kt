package com.doubao.imageapp.ui.main

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.Crossfade
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.doubao.imageapp.core.media.TransparentGate
import com.doubao.imageapp.data.model.ModelCatalog
import com.doubao.imageapp.data.settings.StylePresets
import com.doubao.imageapp.ui.flow.BlockingStep
import com.doubao.imageapp.ui.flow.CandidatesStep
import com.doubao.imageapp.ui.flow.CHAT_VENDORS
import com.doubao.imageapp.ui.flow.CustomChatUi
import com.doubao.imageapp.ui.flow.ModelPickerDialog
import com.doubao.imageapp.ui.flow.CropScreen
import com.doubao.imageapp.ui.flow.EditMode
import com.doubao.imageapp.ui.flow.FlowStep
import com.doubao.imageapp.ui.flow.FlowViewModel
import com.doubao.imageapp.ui.flow.MaskBoxScreen
import com.doubao.imageapp.ui.flow.PickStep
import com.doubao.imageapp.ui.flow.PickedImageUi
import com.doubao.imageapp.ui.flow.ResultStep
import com.doubao.imageapp.ui.flow.ResultUi
import com.doubao.imageapp.ui.flow.SettingsStep

/**
 * 流程入口：选图 → 候选提示词 → 生图结果，以及设置页。
 *
 * 输入图来自系统 Photo Picker（Android 13+ 免权限）或系统相机拍照；
 * 相机契约要求的临时文件只放应用私有 cacheDir，不进相册、不落持久中间文件。
 */
@Composable
fun MainScreen(
  onItemClick: (NavKey) -> Unit = {},
  modifier: Modifier = Modifier,
  initialImage: Uri? = null,
  viewModel: FlowViewModel = viewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()

  // 左上角菜单 → 左侧抽屉：切换「单图修改 / 遮罩修改」
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  fun openDrawer() { scope.launch { drawerState.open() } }
  val mode = state.editMode

  // 系统返回键：逐步回退，PICK 页才退出
  BackHandler(enabled = state.step != FlowStep.PICK) {
    when (state.step) {
      FlowStep.CROP -> viewModel.onCropCancel()
      FlowStep.CANDIDATES -> viewModel.onRestart()
      FlowStep.RESULT -> {
        if (mode == EditMode.MASK) viewModel.onBackFromMaskResult()
        else viewModel.onBackToCandidates()
      }
      FlowStep.SETTINGS -> viewModel.onCloseSettings()
      FlowStep.MASK_BOX -> viewModel.onBackFromMaskBox()
      FlowStep.PICK -> Unit
    }
  }


  // 从相册「分享到本 App」或其它应用打开图片时，直接进入流程
  LaunchedEffect(initialImage) {
    if (initialImage != null) viewModel.onPick(initialImage)
  }

  val context = LocalContext.current

  ModalNavigationDrawer(
    drawerState = drawerState,
    // 抽屉已展开时常开手势：Material3 的遮罩点击（点右侧空白收起）也受此开关控制，
    // 若这里为 false，点空白处不会收起抽屉。仅在收起状态下限制滑动打开的场景。
    gesturesEnabled = drawerState.isOpen ||
      (mode == EditMode.SINGLE && state.step == FlowStep.PICK),
    drawerContent = {
      ModalDrawerSheet {
        Spacer(Modifier.height(12.dp))
        Text(
          "通画 · 选择编辑方式",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Text(
          "两条流程互不干扰，切换会清空当前编辑",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        NavigationDrawerItem(
          label = { Text("单图修改") },
          selected = mode == EditMode.SINGLE,
          onClick = {
            scope.launch { drawerState.close() }
            if (mode != EditMode.SINGLE) viewModel.onSwitchMode(EditMode.SINGLE)
          },
          modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
        NavigationDrawerItem(
          label = { Text("遮罩修改") },
          selected = mode == EditMode.MASK,
          onClick = {
            scope.launch { drawerState.close() }
            if (mode != EditMode.MASK) viewModel.onSwitchMode(EditMode.MASK)
          },
          modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
        NavigationDrawerItem(
          label = {
            Column {
              Text("多图修改")
              Text(
                "最多 6 张，第 1 张为主图，其余作参考",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
          selected = mode == EditMode.MULTI,
          onClick = {
            scope.launch { drawerState.close() }
            if (mode != EditMode.MULTI) viewModel.onSwitchMode(EditMode.MULTI)
          },
          modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable {
              viewModel.updateSettings { it.copy(skipPromptEnhance = !it.skipPromptEnhance) }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
          verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text("跳过提示词增强")
            Text(
              "开启后不访问 DeepSeek，直接用你的描述选模型生图",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.width(8.dp))
          // 只读显示：点击统一由整行处理，避免双重切换
          Switch(checked = settings.skipPromptEnhance, onCheckedChange = null)
        }
        NavigationDrawerItem(
          label = { Text("设置") },
          selected = false,
          onClick = {
            scope.launch { drawerState.close() }
            viewModel.onSettings()
          },
          modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
      }
    },
  ) {
  val pickLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
    onResult = { uri -> uri?.let(viewModel::onPick) },
  )

  // 补充入口：系统相册（Photo Picker）只索引 MediaStore 里的图片，
  // 微信/QQ 保存、Download、未被媒体扫描或带 .nomedia 的目录常常看不到。
  // 用 SAF 文件选择器可浏览所有目录、所有图片格式，解决「只能看到一部分」。
  val pickFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
    onResult = { uri ->
      if (uri != null) {
        // SAF 授予的读权限默认只覆盖本次会话；持久化后「裁切 / 再来一张 / 重新生成」仍能读原图
        runCatching {
          context.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
          )
        }
        viewModel.onPick(uri)
      }
    },
  )
  fun launchFilePicker() {
    pickFileLauncher.launch(arrayOf("image/*"))
  }

  // 多图模式：系统 Photo Picker 多选（最多 6 张），返回顺序即用户选择顺序，第 1 张作主图
  val pickMultiLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickMultipleVisualMedia(FlowViewModel.MAX_UPLOAD),
    onResult = { uris -> if (uris.isNotEmpty()) viewModel.onPickMulti(uris) },
  )
  fun launchMultiPicker() {
    pickMultiLauncher.launch(
      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
    )
  }

  // 多图模式的补充入口：SAF 多选（覆盖相册之外的文件），同样第 1 张作主图
  val pickMultiFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenMultipleDocuments(),
    onResult = { uris ->
      if (uris.isNotEmpty()) {
        uris.forEach { uri ->
          runCatching {
            context.contentResolver.takePersistableUriPermission(
              uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
          }
        }
        viewModel.onPickMulti(uris)
      }
    },
  )
  fun launchMultiFilePicker() {
    pickMultiFileLauncher.launch(arrayOf("image/*"))
  }

  /** 加图：主图已在时只追加参考图；没有图时走多选入口 */
  fun addMoreImages() {
    if (mode == EditMode.MULTI) launchMultiPicker() else launchFilePicker()
  }

  // 相机拍照：ACTION_IMAGE_CAPTURE 要求一个可写的 content Uri，
  // 用 FileProvider 指向应用私有 cacheDir/camera/ 下的临时文件（不进相册、不需 CAMERA 权限）。
  // 拍完把同一个 Uri 交给 onPick，直接复用裁切 / 参考图编码 / 生图全流程。
  // 路径存进 rememberSaveable，避免相机旋转导致 Activity 重建后拿不到 Uri。
  var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
  val takePictureLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.TakePicture(),
    onResult = { ok ->
      val path = cameraPath
      if (ok && path != null) {
        val uri = FileProvider.getUriForFile(
          context, "${context.packageName}.fileprovider", File(path),
        )
        viewModel.onPick(uri)
      } else if (path != null) {
        // 用户取消拍照：清掉空的占位文件
        runCatching { File(path).delete() }
      }
      cameraPath = null
    },
  )
  fun launchCamera() {
    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    cameraPath = file.absolutePath
    val uri = FileProvider.getUriForFile(
      context, "${context.packageName}.fileprovider", file,
    )
    takePictureLauncher.launch(uri)
  }

  // 「查看全部照片」：按系统规范申请照片权限，授权后由应用内相册列出 MediaStore 全部图片。
  // 系统 Photo Picker 不需要权限、但只给媒体库的一个子集；这里补一条和其它 App 一致的授权路径。
  var showGallery by rememberSaveable { mutableStateOf(false) }
  var permissionDenied by remember { mutableStateOf(false) }

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions(),
    onResult = {
      // 读实时权限状态，才能区分 Android 14 的「仅允许选定照片」
      when (photoAccess(context)) {
        PhotoAccess.FULL, PhotoAccess.PARTIAL -> showGallery = true
        PhotoAccess.DENIED -> permissionDenied = true
      }
    },
  )
  fun openPhotoGallery() {
    when (photoAccess(context)) {
      PhotoAccess.FULL, PhotoAccess.PARTIAL -> showGallery = true
      PhotoAccess.DENIED -> permissionLauncher.launch(photoPermissions())
    }
  }
  fun openAppSettings() {
    runCatching {
      context.startActivity(
        Intent(
          Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
          Uri.parse("package:${context.packageName}"),
        ),
      )
    }
  }
  if (permissionDenied) {
    AlertDialog(
      onDismissRequest = { permissionDenied = false },
      title = { Text("需要照片权限") },
      text = { Text("要查看手机里的全部照片，请允许「通画」访问照片和视频；也可以到系统设置里改为「允许访问所有照片」。") },
      confirmButton = {
        TextButton(onClick = {
          permissionDenied = false
          openAppSettings()
        }) { Text("去设置") }
      },
      dismissButton = { TextButton(onClick = { permissionDenied = false }) { Text("取消") } },
    )
  }

  if (showGallery) {
    PhotoGalleryScreen(
      access = photoAccess(context),
      onPick = { uri ->
        showGallery = false
        viewModel.onPick(uri)
      },
      onBack = { showGallery = false },
      onOpenSettings = { openAppSettings() },
    )
  } else {

  // 「编辑这条」的对话框
  var editingText by remember(state.editingCandidateId) {
    mutableStateOf(
      state.candidates.firstOrNull { it.id == state.editingCandidateId }?.prompt ?: "",
    )
  }
  if (state.editingCandidateId != null) {
    AlertDialog(
      onDismissRequest = viewModel::onCancelEditCandidate,
      title = { Text("编辑提示词") },
      text = {
        OutlinedTextField(
          value = editingText,
          onValueChange = { editingText = it },
          minLines = 4,
          maxLines = 10,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(onClick = {
          state.editingCandidateId?.let { viewModel.onSaveCandidateEdit(it, editingText.trim()) }
        }) { Text("保存") }
      },
      dismissButton = {
        TextButton(onClick = viewModel::onCancelEditCandidate) { Text("取消") }
      },
    )
  }

  // 模型选择弹窗（不跳设置页）
  var showChatPicker by remember { mutableStateOf(false) }
  var showImagePicker by remember { mutableStateOf(false) }
  var showRegionModelPicker by remember { mutableStateOf(false) }

  val chatVendor = CHAT_VENDORS.firstOrNull { it.baseUrl == settings.customChatBaseUrl }
  val chatModelLabel = if (settings.chatUseCustom) {
    chatVendor?.label ?: "自定义"
  } else {
    "DeepSeek 官方"
  }
  val imageModelLabel = ModelCatalog.imageModel(settings.imageModelId)?.label ?: settings.imageModelId
  val imageModelShort = ModelCatalog.imageModelShortName(settings.imageModelId)

  // 候选页透明背景开关：与生图请求共用同一个裁决点，保证 UI 与实际行为一致
  val transparent = TransparentGate.resolve(
    inputIsPng = state.inputIsPng,
    modelSupportsTransparent = ModelCatalog.imageModel(settings.imageModelId)?.supportsTransparent == true,
    userEnabled = state.transparentEnabled,
  )

  if (showChatPicker) {
    ModelPickerDialog(
      title = "提示词增强模型",
      items = CHAT_VENDORS.map { Triple(it.baseUrl, it.label, it.modelId) },
      selectedId = if (settings.chatUseCustom) settings.customChatBaseUrl else CHAT_VENDORS.first().baseUrl,
      onPick = { baseUrl ->
        val v = CHAT_VENDORS.first { it.baseUrl == baseUrl }
        viewModel.updateSettings {
          it.copy(chatUseCustom = true, customChatBaseUrl = v.baseUrl, customChatModelId = v.modelId)
        }
        showChatPicker = false
      },
      onDismiss = { showChatPicker = false },
    )
  }

  if (showImagePicker) {
    ModelPickerDialog(
      title = "生图模型",
      items = ModelCatalog.imageModels.map { spec ->
        Triple(spec.id, spec.label, "输出上限 " + (spec.maxPixels / 1_000_000f).toString().take(4) + "MP")
      },
      selectedId = settings.imageModelId,
      onPick = { id ->
        viewModel.updateSettings { it.copy(imageModelId = id) }
        showImagePicker = false
      },
      onDismiss = { showImagePicker = false },
    )
  }
  if (showRegionModelPicker) {
    ModelPickerDialog(
      title = "区域编辑模型（仅支持交互编辑）",
      items = ModelCatalog.regionEditModels.map { spec -> Triple(spec.id, spec.label, "官方支持 <bbox> 框选定位") },
      selectedId = state.regionModelId,
      onPick = { id ->
        viewModel.onRegionModelChange(id)
        showRegionModelPicker = false
      },
      onDismiss = { showRegionModelPicker = false },
    )
  }

  val picked = state.pickedUri?.let { uri ->
    // 展示裁切后的实际尺寸，而不是原图尺寸
    val dispW = (state.cropRect.width * state.pickedWidth).toInt().coerceAtLeast(1)
    val dispH = (state.cropRect.height * state.pickedHeight).toInt().coerceAtLeast(1)
    PickedImageUi(
      uri = uri,
      width = dispW,
      height = dispH,
      sizeBytes = state.pickedBytes,
      thumbnail = state.thumbnail,
      cropped = state.cropRect != com.doubao.imageapp.core.media.CropRect.FULL || state.cropRotation != 0,
    )
  }

  Crossfade(targetState = state.step, label = "step") { step ->
  when (step) {
    FlowStep.CROP -> CropScreen(
      bitmap = state.cropPreview,
      // pickedWidth/Height 在旋转时已由 ViewModel 交换过，直接用即可
      initialRect = state.cropRect,
      sourceWidth = state.pickedWidth,
      sourceHeight = state.pickedHeight,
      fineAngle = state.cropFineAngle,
      safeRect = state.cropSafeRect,
      onFineAngleChange = viewModel::onFineAngleChange,
      onRotateLeft = viewModel::onRotateCounterClockwise,
      onRotateRight = viewModel::onRotateClockwise,
      onCancel = viewModel::onCropCancel,
      onConfirm = viewModel::onCropConfirm,
    )

    FlowStep.PICK -> PickStep(
      image = picked,
      plannedWidth = state.plannedRefWidth,
      plannedHeight = state.plannedRefHeight,
      modelLabel = imageModelShort,
      chatModelLabel = chatModelLabel,
      onChatModelClick = { showChatPicker = true },
      presets = StylePresets.parse(settings.stylePresetsRaw),
      requirement = state.requirement,
      busy = state.busy,
      error = state.error,
      onPick = {
        if (mode == EditMode.MULTI) {
          launchMultiPicker()
        } else {
          pickLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
          )
        }
      },
      onTakePhoto = { launchCamera() },
      onPickFile = {
        if (mode == EditMode.MULTI) launchMultiFilePicker() else launchFilePicker()
      },
      onOpenGallery = { openPhotoGallery() },
      onRequirementChange = viewModel::onRequirementChange,
      onEnhance = viewModel::onProceed,
      onEditCrop = viewModel::onEditCrop,
      onSettings = viewModel::onSettings,
      onMenuClick = ::openDrawer,
      skipEnhance = settings.skipPromptEnhance,
      multiMode = mode == EditMode.MULTI,
      extras = state.extras,
      maxImages = FlowViewModel.MAX_UPLOAD,
      onAddImages = { addMoreImages() },
      onRemoveExtra = viewModel::onRemoveExtra,
      onEditExtraCrop = viewModel::onEditExtraCrop,
      selectedIndex = state.selectedPreviewIndex,
      onSelectIndex = viewModel::onSelectPreviewIndex,
      onSetExtraRole = viewModel::onSetExtraRole,
      onSetExtraNote = viewModel::onSetExtraNote,
    )

    FlowStep.MASK_BOX -> MaskBoxScreen(
      bitmap = state.thumbnail,
      rect = state.regionRect,
      instruction = state.regionInstruction,
      modelLabel = ModelCatalog.imageModelShortName(state.regionModelId),
      busy = state.busy,
      error = state.error,
      onRectChange = viewModel::onRegionRectChange,
      onInstructionChange = viewModel::onRegionInstructionChange,
      onModelClick = { showRegionModelPicker = true },
      onEditCrop = viewModel::onEditCropFromMask,
      onBack = viewModel::onBackFromMaskBox,
      onGenerate = viewModel::onMaskGenerate,
    )

    FlowStep.CANDIDATES -> CandidatesStep(
      candidates = state.candidates,
      selectedId = state.selectedId,
      busy = state.busy,
      error = state.error,
      onSelect = viewModel::onSelectCandidate,
      onEditPrompt = { candidateId -> viewModel.onStartEditCandidate(candidateId) },
      onGenerate = viewModel::onGenerate,
      onBack = { viewModel.onRestart() },
      onRegenerate = viewModel::onEnhance,
      imageModelLabel = imageModelShort,
      onImageModelClick = { showImagePicker = true },
      transparentAvailable = transparent.available,
      transparentEnabled = transparent.effective,
      transparentReason = transparent.reason,
      onToggleTransparent = viewModel::onToggleTransparent,
      canRegenerate = !settings.skipPromptEnhance,
      multiImageSummary = viewModel.multiImageSummary(),
    )

    FlowStep.RESULT -> ResultStep(
      result = ResultUi(
        imageUri = null,
        bitmap = state.resultBitmap,
        width = state.resultWidth,
        height = state.resultHeight,
        sizeBytes = state.resultBytes?.size?.toLong() ?: 0L,
        originalBitmap = state.thumbnail,
      ),
      savedToGallery = state.saved,
      busy = state.busy,
      error = state.error,
      sizeInfo = state.sizeInfo,
      autoSaveStatus = state.autoSaveStatus,
      autoSaveError = state.autoSaveError,
      onSave = viewModel::onSave,
      onBackToCandidates = if (mode == EditMode.MASK) viewModel::onBackFromMaskResult else viewModel::onBackToCandidates,
      onChangeImage = viewModel::onRestart,
    )

    FlowStep.SETTINGS -> SettingsStep(
      arkKey = settings.arkApiKey,
      qwenKey = settings.qwenApiKey,
      imageModelId = settings.imageModelId,
      chatModelId = settings.chatModelId,
      candidateCount = settings.candidateCount,
      autoSave = settings.autoSave,
      onAutoSave = { on -> viewModel.updateSettings { it.copy(autoSave = on) } },
      imageModels = ModelCatalog.imageModels.map { it.id to it.label },
      chatModels = ModelCatalog.chatModels.map { it.id to it.label },
      testMessage = state.testMessage,
      testing = state.busy,
      onArkKey = { v -> viewModel.updateSettings { it.copy(arkApiKey = v) } },
      onQwenKey = { v -> viewModel.updateSettings { it.copy(qwenApiKey = v) } },
      onImageModel = { v -> viewModel.updateSettings { it.copy(imageModelId = v) } },
      onChatModel = { v -> viewModel.updateSettings { it.copy(chatModelId = v) } },
      onCandidateCount = { n -> viewModel.updateSettings { it.copy(candidateCount = n) } },
      presets = StylePresets.parse(settings.stylePresetsRaw),
      onPresetsChange = { list ->
        viewModel.updateSettings { it.copy(stylePresetsRaw = StylePresets.serialize(list)) }
      },
      customChat = CustomChatUi(
        enabled = settings.chatUseCustom,
        baseUrl = settings.customChatBaseUrl,
        modelId = settings.customChatModelId,
        apiKey = settings.customChatApiKey,
        supportsVision = settings.customChatSupportsVision,
      ),
      onCustomChatChange = { c ->
        viewModel.updateSettings {
          it.copy(
            chatUseCustom = c.enabled,
            customChatBaseUrl = c.baseUrl,
            customChatModelId = c.modelId,
            customChatApiKey = c.apiKey,
            customChatSupportsVision = c.supportsVision,
          )
        }
      },
      onTest = viewModel::onTestConnection,
      onDismissTest = viewModel::dismissTestMessage,
      onBack = viewModel::onCloseSettings,
    )
  }
  }

  // 忙碌且有遮罩需求时（例如保存中）给个轻提示
  if (state.busy && state.busyText.isNotBlank() && state.step == FlowStep.SETTINGS) {
    BlockingStep(state.busyText)
  }
  }
  }   // ModalNavigationDrawer content
}
