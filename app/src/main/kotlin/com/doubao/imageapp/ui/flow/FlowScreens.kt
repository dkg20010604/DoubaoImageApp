package com.doubao.imageapp.ui.flow

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.doubao.imageapp.core.image.ImageNormalizer
import com.doubao.imageapp.core.image.MultiImagePrompt
import com.doubao.imageapp.core.image.ReferenceRole
import android.graphics.BitmapFactory
import com.doubao.imageapp.data.settings.StylePreset
import com.doubao.imageapp.data.settings.StylePresets
import com.doubao.imageapp.ui.theme.gradientColors



/**
 * 展示层：只依赖 UI 模型。
 * 视觉参考「图片工具类 App」：白底 + 浅灰大圆角容器 + 琥珀主按钮 + emoji 分类。
 */

data class PickedImageUi(
  val uri: Uri,
  val width: Int,
  val height: Int,
  val sizeBytes: Long,
  val thumbnail: ImageBitmap?,
  /** 是否已裁切/旋转过（用于文案提示） */
  val cropped: Boolean = false,
)

/** 多图模式下的参考图（主图之外的其余图片，按选择顺序即「图 2、图 3…」） */
data class ExtraImageUi(
  val uri: Uri,
  val thumbnail: ImageBitmap? = null,
  /** 用途标签：决定提示词怎么点名这张图，默认 AUTO 与旧版一致 */
  val role: ReferenceRole = ReferenceRole.AUTO,
  /** 补充说明（可选）：具体对象，如「黑色连衣裙」「莫奈油画风」 */
  val note: String = "",
)

/** 大图预览的目标：主图 extraIndex = -1，参考图为其在 extras 中的下标 */
data class PreviewTarget(
  val uri: Uri,
  val label: String,
  val extraIndex: Int = -1,
)

data class CandidateUi(
  val id: String,
  val title: String,
  val prompt: String,
  val styleTags: List<String>,
  val negativePrompt: String,
)

data class ResultUi(
  val imageUri: Uri?,
  val bitmap: ImageBitmap?,
  val width: Int,
  val height: Int,
  val sizeBytes: Long,
  /** 裁切后的原图，用于「前后对比」 */
  val originalBitmap: ImageBitmap? = null,
)

data class SizeInfoUi(
  val originalWidth: Int,
  val originalHeight: Int,
  val targetWidth: Int,
  val targetHeight: Int,
  val outputWidth: Int,
  val outputHeight: Int,
  val outputBytes: Long,
  val jpegQuality: Int,
  val elapsedMs: Long,
  val note: String,
  val uploadFormat: String = "JPEG",
)

private val PAGE_PADDING = 18.dp
private val CARD_RADIUS = 26.dp

private const val TITLE_SIZE = 17

// --------------------------------------------------------------------- 基础件

/** 页面骨架：居中标题 + 左侧返回（无 TopAppBar 的阴影与色块，更接近现代 App） */
@Composable
private fun AppPage(
  title: String,
  onBack: (() -> Unit)? = null,
  /** 左上角内容：传入时优先于返回箭头（用于抽屉菜单按钮） */
  leading: (@Composable () -> Unit)? = null,
  trailing: @Composable (() -> Unit)? = null,
  content: @Composable (PaddingValues) -> Unit,
) {
  Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
    Column(Modifier.padding(padding).fillMaxSize()) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .height(52.dp)
          .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
          if (leading != null) {
            leading()
          } else if (onBack != null) {
            Text(
              "‹",
              fontSize = 30.sp,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.clip(CircleShape).clickable { onBack() }.padding(horizontal = 6.dp),
            )
          }
        }
        Text(
          title,
          style = MaterialTheme.typography.titleMedium.copy(fontSize = TITLE_SIZE.sp),
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
          textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { trailing?.invoke() }
      }
      content(padding)
    }
  }
}

/** 琥珀主按钮：与参考图一致，暖黄渐变 + 深色字 */
@Composable
fun PrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  loading: Boolean = false,
  badge: String? = null,
) {
  val shape = RoundedCornerShape(18.dp)
  val brush = if (enabled) {
    Brush.horizontalGradient(gradientColors(isDark = false))
  } else {
    Brush.horizontalGradient(
      listOf(
        MaterialTheme.colorScheme.surfaceContainerHighest,
        MaterialTheme.colorScheme.surfaceContainerHighest,
      )
    )
  }
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(52.dp)
      .clip(shape)
      .background(brush)
      .clickable(enabled = enabled && !loading) { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      if (loading) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF241A00))
        Spacer(Modifier.width(8.dp))
      }
      Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
        color = if (enabled) Color(0xFF241A00) else MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Bold,
      )
      if (badge != null) {
        Spacer(Modifier.width(6.dp))
        Text(badge, style = MaterialTheme.typography.bodySmall, color = Color(0xFF241A00).copy(alpha = 0.65f))
      }
    }
  }
}

/** 次要按钮：白底描边 */
@Composable
fun GhostButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  val shape = RoundedCornerShape(18.dp)
  Box(
    modifier = modifier
      .height(52.dp)
      .clip(shape)
      .background(MaterialTheme.colorScheme.surface)
      .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
      .clickable(enabled = enabled) { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Text(
      text,
      style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp),
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

/** emoji 分类胶囊 */
@Composable
private fun EmojiChip(text: String, selected: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(50)
  Box(
    modifier = Modifier
      .clip(shape)
      .background(
        if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surface
      )
      .clickable { onClick() }
      .padding(horizontal = 14.dp, vertical = 9.dp)
  ) {
    Text(
      text,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
      color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
      else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun SectionTitle(text: String, hint: String? = null) {
  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    if (hint != null) {
      Spacer(Modifier.width(8.dp))
      // 提示过长时省略，避免把标题挤出屏幕
      Text(
        hint,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
      )
    }
  }
}

/** 相册图标（纯 Canvas 画，避免引图标库） */
@Composable
private fun PhotoIcon(tint: Color, modifier: Modifier = Modifier) {
  Canvas(modifier.size(34.dp)) {
    val w = size.width
    val h = size.height
    val stroke = 2.2.dp.toPx()
    drawRoundRect(
      color = tint,
      cornerRadius = CornerRadius(7.dp.toPx()),
      style = Stroke(stroke),
    )
    drawCircle(color = tint, radius = w * 0.075f, center = Offset(w * 0.30f, h * 0.32f))
    val path = Path().apply {
      moveTo(w * 0.14f, h * 0.78f)
      lineTo(w * 0.42f, h * 0.46f)
      lineTo(w * 0.60f, h * 0.66f)
      lineTo(w * 0.74f, h * 0.52f)
      lineTo(w * 0.88f, h * 0.78f)
    }
    drawPath(path, color = tint, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
  }
}

// ------------------------------------------------------------------ 1. 选图页


@Composable
fun PickStep(
  image: PickedImageUi?,
  presets: List<StylePreset> = StylePresets.DEFAULT,
  plannedWidth: Int = 0,
  plannedHeight: Int = 0,
  modelLabel: String = "",
  requirement: String,
  busy: Boolean,
  error: String?,
  chatModelLabel: String = "",
  onChatModelClick: () -> Unit = {},
  onPick: () -> Unit,
  /** 调用系统相机拍照，拍完直接作为输入图走同一套裁切/生图流程 */
  onTakePhoto: () -> Unit = {},
  /** 从系统文件管理器选图：能看到相册之外的全部图片（下载/微信/未被媒体扫描的目录） */
  onPickFile: () -> Unit = {},
  /** 申请系统照片权限后，由应用内相册展示媒体库全部照片 */
  onOpenGallery: () -> Unit = {},
  onRequirementChange: (String) -> Unit,
  onEnhance: () -> Unit,
  onEditCrop: () -> Unit = {},
  onSettings: () -> Unit,
  /** 左上角菜单按钮：打开模式抽屉（单图修改 / 遮罩修改） */
  onMenuClick: () -> Unit = {},
  /** 开启时主按钮文案改为「下一步·选模型」，点击走 onEnhance（由 ViewModel 分流为跳过增强） */
  skipEnhance: Boolean = false,
  /** 多图修改模式：显示参考图行、可继续添加；第 1 张永远是主图 */
  multiMode: Boolean = false,
  extras: List<ExtraImageUi> = emptyList(),
  maxImages: Int = MultiImagePrompt.MAX_IMAGES,
  onAddImages: () -> Unit = {},
  onRemoveExtra: (Int) -> Unit = {},
  /** 裁切某张参考图（走与主图相同的裁切页，裁完替换该张） */
  onEditExtraCrop: (Int) -> Unit = {},
  /** 下方大图区当前展示的下标：0 = 主图，1..N = 参考图；由 ViewModel 持有，裁切返回后不丢失 */
  selectedIndex: Int = 0,
  onSelectIndex: (Int) -> Unit = {},
  /** 参考图用途标签（编辑器跟着当前选中项走） */
  onSetExtraRole: (Int, ReferenceRole) -> Unit = { _, _ -> },
  onSetExtraNote: (Int, String) -> Unit = { _, _ -> },
) {
  // 「主图 + 参考图」构成可选列表；点缩略图只切换下方大图区，不再弹全屏预览
  val previewTargets = remember(image?.uri, extras) {
    buildList {
      image?.let { add(PreviewTarget(it.uri, "主图", -1)) }
      extras.forEachIndexed { i, extra -> add(PreviewTarget(extra.uri, "图 ${i + 2}", i)) }
    }
  }
  val currentIndex = selectedIndex.coerceIn(0, (previewTargets.size - 1).coerceAtLeast(0))
  val current = previewTargets.getOrNull(currentIndex)
  AppPage(
    title = "通画 · AI 改图",
    leading = {
      Text(
        "☰",
        fontSize = 22.sp,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.clip(CircleShape).clickable { onMenuClick() }.padding(horizontal = 8.dp, vertical = 6.dp),
      )
    },
    trailing = {
      Text(
        "设置",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(CircleShape).clickable { onSettings() }.padding(6.dp),
      )
    },
  ) { _ ->
    Column(Modifier.fillMaxSize().imePadding()) {
      Column(
        modifier = Modifier
          .weight(1f)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = PAGE_PADDING),
      ) {
        Spacer(Modifier.height(4.dp))
        if (image == null) {
          UploadZone(onPick, onTakePhoto, onPickFile, onOpenGallery)
          if (multiMode) {
            Spacer(Modifier.height(10.dp))
            Text(
              "多图模式：可一次选多张，第 1 张为主图，最多 $maxImages 张",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        } else {
          // 多图模式把参考图行放在主图上面：一进来就能看到「主图 + 已选参考图」和添加入口
          if (multiMode) {
            MultiReferenceRow(
              main = image,
              extras = extras,
              maxImages = maxImages,
              selectedIndex = currentIndex,
              onSelect = onSelectIndex,
              onAdd = onAddImages,
              onRemove = onRemoveExtra,
            )
            // 缩略图下方直接展示当前选中图片；点这张大图就进入裁切页
            current?.let { target ->
              val extra = extras.getOrNull(currentIndex - 1)
              Spacer(Modifier.height(12.dp))
              SelectedImagePane(
                target = target,
                position = currentIndex + 1,
                total = previewTargets.size,
                onCrop = {
                  if (target.extraIndex >= 0) onEditExtraCrop(target.extraIndex) else onEditCrop()
                },
                role = extra?.role ?: ReferenceRole.AUTO,
                note = extra?.note.orEmpty(),
                onRoleChange = { if (target.extraIndex >= 0) onSetExtraRole(target.extraIndex, it) },
                onNoteChange = { if (target.extraIndex >= 0) onSetExtraNote(target.extraIndex, it) },
              )
            }
            Spacer(Modifier.height(12.dp))
          }
          PickedCard(
            image, plannedWidth, plannedHeight, modelLabel,
            onPick, onTakePhoto, onPickFile, onOpenGallery, onEditCrop,
            // 多图模式的内联大图区已承担展示，卡片只保留换图入口与尺寸信息
            showImage = !multiMode,
          )
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("风格灵感", "点一下自动填入")
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          presets.forEachIndexed { i, preset ->
            EmojiChip(preset.label, selected = i == 0) { onRequirementChange(preset.prompt) }
          }
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("输入要生成的内容")
        Spacer(Modifier.height(10.dp))
        Box(
          Modifier
            .fillMaxWidth()
            .heightIn(min = 132.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp)
        ) {
          OutlinedTextField(
            value = requirement,
            onValueChange = onRequirementChange,
            placeholder = {
              Text(
                "描述你想怎么改，比如：换成赛博朋克夜景，保留人物姿势",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
              )
            },
            minLines = 4,
            maxLines = 8,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
              unfocusedBorderColor = Color.Transparent,
              focusedBorderColor = MaterialTheme.colorScheme.primary,
              unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
              focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
          )
        }

        if (error != null) {
          Spacer(Modifier.height(12.dp))
          ErrorBanner(error)
        }
        Spacer(Modifier.height(18.dp))
      }

      // 底部操作条：模型 + 主按钮（与参考图一致）
      Surface(color = MaterialTheme.colorScheme.background) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PAGE_PADDING, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (!skipEnhance) {
            Box(
              Modifier
                .height(52.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                .clickable { onChatModelClick() }
                .padding(horizontal = 14.dp),
              contentAlignment = Alignment.Center,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                  "增强 · " + shortModelName(chatModelLabel),
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(4.dp))
                Text("▾", color = MaterialTheme.colorScheme.onPrimaryContainer)
              }
            }
          }
          PrimaryButton(
            text = if (skipEnhance) "下一步·选模型" else "生成候选",
            onClick = onEnhance,
            enabled = image != null && requirement.isNotBlank() && !busy,
            loading = busy,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }
  }
}

private fun shortModelName(label: String): String = when {
  label.contains("Qwen", true) || label.contains("千问") -> "Qwen"
  label.contains("Seedream", true) -> "Seedream"
  label.isBlank() -> "模型"
  else -> label.take(8)
}

// ------------------------------------------------------------ 多图参考行（多图修改）

/** 多图参考行：主图（带「主图」徽标）+ 参考图（序号 + 可删除）+ 添加入口，横向滚动 */
@Composable
private fun MultiReferenceRow(
  main: PickedImageUi,
  extras: List<ExtraImageUi>,
  maxImages: Int,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  onAdd: () -> Unit,
  onRemove: (Int) -> Unit,
) {
  val total = 1 + extras.size
  Column {
    SectionTitle("多图参考", "共 $total/$maxImages 张 · 点图切换")
    Spacer(Modifier.height(10.dp))
    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ReferenceTile(
        index = 1,
        thumb = main.thumbnail,
        isMain = true,
        selected = selectedIndex == 0,
        onSelect = { onSelect(0) },
      )
      extras.forEachIndexed { i, extra ->
        ReferenceTile(
          index = i + 2,
          thumb = extra.thumbnail,
          isMain = false,
          selected = selectedIndex == i + 1,
          role = extra.role,
          onSelect = { onSelect(i + 1) },
          onRemove = { onRemove(i) },
        )
      }
      if (total < maxImages) {
        AddReferenceTile(remaining = maxImages - total, onClick = onAdd)
      }
    }
  }
}

@Composable
private fun ReferenceTile(
  index: Int,
  thumb: ImageBitmap?,
  isMain: Boolean,
  selected: Boolean,
  role: ReferenceRole = ReferenceRole.AUTO,
  onSelect: () -> Unit,
  onRemove: (() -> Unit)? = null,
) {
  val shape = RoundedCornerShape(16.dp)
  Box(Modifier.size(96.dp)) {
    Surface(
      shape = shape,
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier
        .fillMaxSize()
        .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
        .clip(shape)
        .clickable { onSelect() },
    ) {
      if (thumb != null) {
        Image(
          bitmap = thumb,
          contentDescription = if (isMain) "主图" else "参考图 $index",
          contentScale = ContentScale.Crop,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text("读取中", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }
    Text(
      if (isMain) "主图" else "图 $index",
      style = MaterialTheme.typography.labelSmall,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.onPrimaryContainer,
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(6.dp)
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.primaryContainer)
        .padding(horizontal = 6.dp, vertical = 2.dp),
    )
    if (onRemove != null) {
      Text(
        "×",
        fontSize = 14.sp,
        color = Color.White,
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(4.dp)
          .clip(CircleShape)
          .background(Color.Black.copy(alpha = 0.55f))
          .clickable { onRemove() }
          .padding(horizontal = 5.dp, vertical = 1.dp),
      )
    }
    // 用途角标：非 AUTO 才显示，方便一眼扫出每张参考图的分工
    if (role != ReferenceRole.AUTO) {
      Text(
        role.shortLabel,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
          .align(Alignment.BottomEnd)
          .padding(5.dp)
          .clip(RoundedCornerShape(8.dp))
          .background(MaterialTheme.colorScheme.primaryContainer)
          .padding(horizontal = 6.dp, vertical = 2.dp),
      )
    }
  }
}

@Composable
private fun AddReferenceTile(remaining: Int, onClick: () -> Unit) {
  Box(
    modifier = Modifier
      .size(96.dp)
      .clip(RoundedCornerShape(16.dp))
      .background(MaterialTheme.colorScheme.surfaceContainer)
      .clickable { onClick() },
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      Text("＋", fontSize = 22.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Text(
        "还能加 $remaining 张",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/**
 * 当前选中图片的内联大图区：紧跟在缩略图行下方，按原始比例完整显示（Fit，不裁剪）。
 * 整块可点击，点一下就直接进裁切页（主图走 onEditCrop，参考图走 onEditExtraCrop）。
 * 解码与上传链路共用同一套归一化（含 EXIF 方向校正），避免竖拍照片侧躺。
 */
@Composable
private fun SelectedImagePane(
  target: PreviewTarget,
  position: Int,
  total: Int,
  onCrop: () -> Unit,
  role: ReferenceRole = ReferenceRole.AUTO,
  note: String = "",
  onRoleChange: (ReferenceRole) -> Unit = {},
  onNoteChange: (String) -> Unit = {},
) {
  val context = LocalContext.current
  val bitmap by produceState<ImageBitmap?>(initialValue = null, target.uri) {
    value = withContext(Dispatchers.IO) {
      runCatching {
        val bytes = ImageNormalizer(context).makePreview(target.uri, longSide = 2048).bytes
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
      }.getOrNull()
    }
  }
  val shape = RoundedCornerShape(CARD_RADIUS)
  Column {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        "当前选中 · ${target.label}" +
          if (target.extraIndex >= 0 && role != ReferenceRole.AUTO) " · ${role.shortLabel}" else "",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f, fill = false),
      )
      Spacer(Modifier.width(8.dp))
      Text(
        "$position/$total",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Spacer(Modifier.weight(1f))
      Text(
        "点图片裁切",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
          .clip(RoundedCornerShape(50))
          .clickable { onCrop() }
          .padding(horizontal = 8.dp, vertical = 4.dp),
      )
    }
    Spacer(Modifier.height(8.dp))
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(260.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
        .clickable { onCrop() },
      contentAlignment = Alignment.Center,
    ) {
      val bmp = bitmap
      if (bmp != null) {
        Image(
          bitmap = bmp,
          contentDescription = "${target.label}，点击裁切",
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize().padding(6.dp),
        )
      } else {
        CircularProgressIndicator(strokeWidth = 2.dp)
      }
    }
    // 用途是「当前选中这张图」的属性，所以编辑器跟着选中项走；主图不显示编辑器
    Spacer(Modifier.height(12.dp))
    if (target.extraIndex >= 0) {
      ReferenceRoleEditor(role, note, onRoleChange, onNoteChange)
    } else {
      Text(
        "图 1 是主图，出图沿用它的构图与主体，其余内容保持不变",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/**
 * 参考图用途编辑器：一排标签 + 一个可选补充说明。
 * 用固定两行 Row 而不是实验性的 FlowRow，避免受当前 Material3 版本限制。
 */
@Composable
private fun ReferenceRoleEditor(
  role: ReferenceRole,
  note: String,
  onRoleChange: (ReferenceRole) -> Unit,
  onNoteChange: (String) -> Unit,
) {
  Column {
    Text("这张图的用途", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    Text(
      "决定提示词怎么点名它",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      ReferenceRole.values().toList().chunked(3).forEach { rowRoles ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          rowRoles.forEach { r ->
            RoleChip(
              label = r.label,
              selected = role == r,
              onClick = { onRoleChange(r) },
              modifier = Modifier.weight(1f),
            )
          }
          repeat(3 - rowRoles.size) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
    Spacer(Modifier.height(10.dp))
    OutlinedTextField(
      value = note,
      onValueChange = { onNoteChange(it.take(MultiImagePrompt.NOTE_LIMIT)) },
      placeholder = { Text("补充说明（可选）：黑色连衣裙、莫奈油画风…") },
      singleLine = true,
      shape = RoundedCornerShape(16.dp),
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

/** 用途标签胶囊：选中态用 primaryContainer + primary 描边，未选中用中性底色 */
@Composable
private fun RoleChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(50)
  Text(
    label,
    style = MaterialTheme.typography.labelLarge,
    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
    textAlign = TextAlign.Center,
    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier
      .clip(shape)
      .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
      .then(if (selected) Modifier.border(1.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
      .clickable { onClick() }
      .padding(horizontal = 4.dp, vertical = 8.dp),
  )
}

@Composable
private fun UploadZone(
  onPick: () -> Unit,
  onTakePhoto: () -> Unit,
  onPickFile: () -> Unit,
  onOpenGallery: () -> Unit,
) {
  val shape = RoundedCornerShape(28.dp)
  Column {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(300.dp)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable { onOpenGallery() },
      contentAlignment = Alignment.Center,
    ) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
          shape = RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surface,
          border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
          ),
        ) {
          Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            PhotoIcon(MaterialTheme.colorScheme.outline)
          }
        }
        Spacer(Modifier.height(14.dp))
        Text(
          "点击上传图片",
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
          "JPG / PNG / WebP / HEIC",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          "首次使用会申请「照片和视频」权限，授权后查看全部照片",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.outline,
        )
      }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      GhostButton("调用相机拍照", onClick = onTakePhoto, modifier = Modifier.weight(1f))
      GhostButton("系统相册", onClick = onPick, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(6.dp))
    Text(
      "仍找不到？从文件选择",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.clickable { onPickFile() }.padding(vertical = 4.dp),
    )
  }
}

@Composable
private fun PickedCard(
  image: PickedImageUi,
  plannedWidth: Int,
  plannedHeight: Int,
  modelLabel: String,
  onPick: () -> Unit,
  onTakePhoto: () -> Unit,
  onPickFile: () -> Unit,
  onOpenGallery: () -> Unit,
  onEditCrop: () -> Unit,
  /** 多图模式：内联大图区已承担展示，这里只保留换图入口与尺寸信息 */
  showImage: Boolean = true,
) {
  val shape = RoundedCornerShape(CARD_RADIUS)
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (showImage) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        // 按图片真实比例展示，避免把裁切后的图再次裁掉
        .aspectRatio((image.width.toFloat() / image.height.toFloat()).coerceIn(0.72f, 2.2f))
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable { onEditCrop() },
    ) {
      if (image.thumbnail != null) {
        Image(
          bitmap = image.thumbnail,
          contentDescription = "已选图片",
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
      }
      Box(
        Modifier
          .matchParentSize()
          .background(
            Brush.verticalGradient(
              listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
              startY = 420f,
            )
          )
      )
      Text(
        buildString {
          append(image.width); append(" × "); append(image.height)
          append("   "); append("%.1f".format(image.sizeBytes / 1024.0 / 1024.0)); append(" MB")
          if (image.cropped) append("   · 已裁切")
        },
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.92f),
        modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
      )
      Surface(
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = 0.92f),
        modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(50))
          .clickable { onOpenGallery() },
      ) {
        Text(
          "裁切/更换",
          style = MaterialTheme.typography.bodySmall,
          color = Color(0xFF111114),
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
      }
    }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        "调用相机拍照",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { onTakePhoto() }.padding(vertical = 4.dp),
      )
      Text(
        "系统相册",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { onPick() }.padding(vertical = 4.dp),
      )
      Text(
        "从文件选择",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clickable { onPickFile() }.padding(vertical = 4.dp),
      )
    }

    if (plannedWidth > 0 && plannedHeight > 0) {
      val same = plannedWidth == image.width && plannedHeight == image.height
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(
            if (same) "原图已是 $plannedWidth × $plannedHeight，参考图与出图同尺寸"
            else "参考图 / 出图 $plannedWidth × $plannedHeight · 同尺寸出满档位",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
          Spacer(Modifier.weight(1f))
          if (modelLabel.isNotBlank()) {
            Text(
              modelLabel,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ErrorBanner(message: String) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Text(
      message,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onErrorContainer,
      modifier = Modifier.padding(14.dp),
    )
  }
}

// -------------------------------------------------------------- 2. 候选提示词页

@Composable
fun CandidatesStep(
  candidates: List<CandidateUi>,
  selectedId: String?,
  busy: Boolean,
  error: String?,
  onSelect: (String) -> Unit,
  onEditPrompt: (String) -> Unit,
  onGenerate: () -> Unit,
  onBack: () -> Unit,
  onRegenerate: () -> Unit,
  imageModelLabel: String = "",
  onImageModelClick: () -> Unit = {},
  /** 透明背景：仅「输入图是真 PNG + 模型支持」时可用，其余强制关闭 */
  transparentAvailable: Boolean = false,
  transparentEnabled: Boolean = false,
  transparentReason: String = "",
  onToggleTransparent: (Boolean) -> Unit = {},
  /** 跳过增强时没有 AI 候选，隐藏「换一批」并把标题改成选模型阶段 */
  canRegenerate: Boolean = true,
  /** 多图模式的用途摘要，如「将发送 4 张图 · 1 主图 + 风格 + 配色」；为空则不显示 */
  multiImageSummary: String = "",
) {
  AppPage(title = if (canRegenerate) "挑一条提示词" else "选生图模型", onBack = onBack) { _ ->
    Column(Modifier.fillMaxSize().imePadding()) {
      if (multiImageSummary.isNotEmpty()) {
        Text(
          multiImageSummary,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(horizontal = PAGE_PADDING, vertical = 8.dp),
        )
      }
      LazyColumn(
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = PAGE_PADDING, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        itemsIndexed(candidates, key = { _, c -> c.id }) { index, c ->
          CandidateCard(
            index = index,
            candidate = c,
            selected = c.id == selectedId,
            onClick = { onSelect(c.id) },
            onEdit = { onEditPrompt(c.id) },
          )
        }
      }

      if (error != null) {
        Box(Modifier.padding(horizontal = PAGE_PADDING, vertical = 6.dp)) { ErrorBanner(error) }
      }

      Surface(color = MaterialTheme.colorScheme.background) {
        Column(
          Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PAGE_PADDING, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (busy) {
            LinearProgressIndicator(
              modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
              color = MaterialTheme.colorScheme.primary,
              trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            )
            Text(
              "正在生成，约 10–60 秒…",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          // 透明背景开关：按输入图格式门控。非 PNG 或模型不支持时禁用并显示原因，
          // 强制关闭，避免请求里带 background=transparent 被方舟 400 拒绝。
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(Modifier.weight(1f)) {
                Text("透明背景（PNG 输出）", style = MaterialTheme.typography.bodyMedium)
                Text(
                  transparentReason.ifBlank { "仅 PNG 输入图可用" },
                  style = MaterialTheme.typography.bodySmall,
                  color = if (transparentAvailable) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  } else {
                    MaterialTheme.colorScheme.error
                  },
                )
              }
              Switch(
                checked = transparentEnabled && transparentAvailable,
                onCheckedChange = onToggleTransparent,
                enabled = transparentAvailable && !busy,
              )
            }
          }
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ModelChip("生图 · " + imageModelLabel, onImageModelClick)
            if (canRegenerate) {
              GhostButton("换一批", onClick = onRegenerate, enabled = !busy, modifier = Modifier.weight(1f))
            }
            PrimaryButton(
              text = "立即生图",
              onClick = onGenerate,
              enabled = selectedId != null && !busy,
              loading = busy,
              modifier = Modifier.weight(if (canRegenerate) 1.4f else 1f),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun CandidateCard(
  index: Int,
  candidate: CandidateUi,
  selected: Boolean,
  onClick: () -> Unit,
  onEdit: () -> Unit,
) {
  val shape = RoundedCornerShape(CARD_RADIUS)
  Card(
    shape = shape,
    colors = CardDefaults.cardColors(
      containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      else MaterialTheme.colorScheme.surfaceContainerLow,
    ),
    modifier = Modifier
      .fillMaxWidth()
      .clickable { onClick() }
      .then(
        if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
        else Modifier
      ),
  ) {
    Column(Modifier.padding(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(
              if (selected) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.surfaceContainerHighest
            ),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            "${index + 1}",
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Spacer(Modifier.width(8.dp))
        Text(
          candidate.title,
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.weight(1f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        RadioButton(selected = selected, onClick = onClick)
      }

      Spacer(Modifier.height(8.dp))
      Text(candidate.prompt, style = MaterialTheme.typography.bodyMedium)

      if (candidate.styleTags.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          candidate.styleTags.forEach {
            Box(
              Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
              Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }

      if (candidate.negativePrompt.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        Text(
          "排除：${candidate.negativePrompt}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
          "编辑",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onEdit() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        )
      }
    }
  }
}

// ------------------------------------------------------------------ 3. 结果页

@Composable
fun ResultStep(
  result: ResultUi?,
  savedToGallery: Boolean,
  busy: Boolean,
  error: String?,
  sizeInfo: SizeInfoUi?,
  autoSaveStatus: AutoSaveStatus = AutoSaveStatus.IDLE,
  autoSaveError: String = "",
  onSave: () -> Unit,
  /** 再来一张：回到候选提示词页，保留候选与已选提示词，可换提示词/换模型再生成 */
  onBackToCandidates: () -> Unit,
  /** 换一张图：清空状态回到选图主页面 */
  onChangeImage: () -> Unit,
) {
  AppPage(title = "生成结果") { _ ->
    Column(Modifier.fillMaxSize().imePadding()) {
      Column(
        modifier = Modifier
          .weight(1f)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = PAGE_PADDING),
      ) {
        val original = result?.originalBitmap
        val generated = result?.bitmap
        var compareOn by remember { mutableStateOf(original != null) }
        var fraction by remember { mutableStateOf(0.5f) }

        // 按结果图比例铺满，避免上下大片留白
        val paneAspect = (
          (generated?.width ?: 4).toFloat() / (generated?.height ?: 3).toFloat()
          ).coerceIn(0.62f, 1.9f)

        Box(
          modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(paneAspect)
            .clip(RoundedCornerShape(CARD_RADIUS))
            .background(MaterialTheme.colorScheme.surfaceContainer),
          contentAlignment = Alignment.Center,
        ) {
          when {
            generated == null -> Text("图片缺失", color = MaterialTheme.colorScheme.onSurfaceVariant)
            original != null && compareOn -> ComparePane(
              original = original,
              result = generated,
              fraction = fraction,
              onFraction = { fraction = it },
              modifier = Modifier.fillMaxSize(),
            )
            else -> Image(
              bitmap = generated,
              contentDescription = "生成结果",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }

        if (original != null && generated != null) {
          Spacer(Modifier.height(10.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              "左右拖动竖条对比",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            Box(
              Modifier
                .clip(RoundedCornerShape(50))
                .background(
                  if (compareOn) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.surfaceContainer
                )
                .clickable { compareOn = !compareOn }
                .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
              Text(
                if (compareOn) "对比中" else "对比",
                style = MaterialTheme.typography.bodySmall,
                color = if (compareOn) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (result != null) {
            Text("${result.width} × ${result.height}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(8.dp))
            Text(
              "· ${"%.2f".format(result.sizeBytes / 1024.0 / 1024.0)} MB",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.weight(1f))
          val badge = when (autoSaveStatus) {
            AutoSaveStatus.SAVING -> "正在自动保存…"
            AutoSaveStatus.SAVED -> "已自动保存"
            AutoSaveStatus.FAILED, AutoSaveStatus.IDLE ->
              if (savedToGallery) "已保存" else null
          }
          if (badge != null) {
            val done = autoSaveStatus == AutoSaveStatus.SAVED || savedToGallery
            Box(
              Modifier
                .clip(RoundedCornerShape(50))
                .background(
                  if (done) MaterialTheme.colorScheme.tertiaryContainer
                  else MaterialTheme.colorScheme.surfaceContainerHigh
                )
                .padding(horizontal = 12.dp, vertical = 5.dp)
            ) {
              Text(
                badge,
                style = MaterialTheme.typography.bodySmall,
                color = if (done) MaterialTheme.colorScheme.onTertiaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (sizeInfo != null) {
          Spacer(Modifier.height(12.dp))
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text("处理详情", style = MaterialTheme.typography.titleMedium)
              DetailLine("原图", "${sizeInfo.originalWidth} × ${sizeInfo.originalHeight}")
              DetailLine("参考图", "${sizeInfo.targetWidth} × ${sizeInfo.targetHeight}")
              DetailLine("出图", "${result?.width} × ${result?.height}")
              DetailLine(
                "上传编码",
                "${sizeInfo.outputWidth} × ${sizeInfo.outputHeight} · " +
                  "${sizeInfo.outputBytes / 1024} KB · ${sizeInfo.uploadFormat} · ${sizeInfo.elapsedMs} ms",
              )
              Text(
                sizeInfo.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (autoSaveStatus == AutoSaveStatus.SAVED) {
          Text(
            "已自动存入相册 Pictures/DoubaoImage，无需再点保存",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (autoSaveStatus == AutoSaveStatus.FAILED && autoSaveError.isNotBlank()) {
          Text(
            autoSaveError,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }

        Text(
          "换张图片重新开始",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier
            .clickable(enabled = !busy) { onChangeImage() }
            .padding(vertical = 10.dp),
        )

        if (error != null) {
          Spacer(Modifier.height(12.dp))
          ErrorBanner(error)
        }
        Spacer(Modifier.height(16.dp))
      }

      Surface(color = MaterialTheme.colorScheme.background) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PAGE_PADDING, vertical = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          GhostButton(
            text = "再来一张",
            onClick = onBackToCandidates,
            enabled = !busy,
            modifier = Modifier.weight(1f),
          )
          PrimaryButton(
            text = if (savedToGallery) "再存一次" else "保存到相册",
            onClick = onSave,
            enabled = result != null && !busy && autoSaveStatus != AutoSaveStatus.SAVING,
            loading = busy,
            modifier = Modifier.weight(1.4f),
          )
        }
      }
    }
  }
}

@Composable
private fun DetailLine(label: String, value: String) {
  Row(Modifier.fillMaxWidth()) {
    Text(
      label,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.width(56.dp),
    )
    Text(value, style = MaterialTheme.typography.bodySmall)
  }
}

// ------------------------------------------------------------------ 4. 设置页

@Composable
fun SettingsStep(
  arkKey: String,
  qwenKey: String,
  imageModelId: String,
  chatModelId: String,
  candidateCount: Int,
  imageModels: List<Pair<String, String>>,
  chatModels: List<Pair<String, String>>,
  testMessage: String?,
  testing: Boolean,
  autoSave: Boolean = true,
  onAutoSave: (Boolean) -> Unit = {},
  onArkKey: (String) -> Unit,
  onQwenKey: (String) -> Unit,
  onImageModel: (String) -> Unit,
  onChatModel: (String) -> Unit,
  onCandidateCount: (Int) -> Unit,
  presets: List<StylePreset>,
  onPresetsChange: (List<StylePreset>) -> Unit,
  customChat: CustomChatUi,
  onCustomChatChange: (CustomChatUi) -> Unit,
  onTest: () -> Unit,
  onDismissTest: () -> Unit = {},
  onBack: () -> Unit,
) {
  AppPage(title = "设置", onBack = onBack) { _ ->
    Column(Modifier.fillMaxSize().imePadding()) {
      Column(
        modifier = Modifier
          .weight(1f)
          .verticalScroll(rememberScrollState())
          .padding(horizontal = PAGE_PADDING),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Spacer(Modifier.height(6.dp))
        SectionTitle("API 密钥", "仅存本机")
        KeyField(qwenKey, onQwenKey, "千问Key")
        KeyField(arkKey, onArkKey, "豆包Key")

        Spacer(Modifier.height(8.dp))
        SectionTitle("生图模型")
        Surface(
          shape = RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(Modifier.padding(vertical = 4.dp)) {
            imageModels.forEachIndexed { i, (id, label) ->
              ModelRow(id, label, id == imageModelId) { onImageModel(id) }
              if (i != imageModels.lastIndex) {
                HorizontalDivider(
                  modifier = Modifier.padding(horizontal = 14.dp),
                  color = MaterialTheme.colorScheme.outlineVariant,
                )
              }
            }
          }
        }
        Text(
          "Qwen / Seedream 5.5 输出上限约 4.2 / 8.3MP；要 16MP 请选 Seedream 4.0（4.5 已下线）。",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        SectionTitle("增强模型")
        Surface(
          shape = RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(Modifier.padding(vertical = 4.dp)) {
            chatModels.forEachIndexed { i, (id, label) ->
              ModelRow(id, label, id == chatModelId) { onChatModel(id) }
              if (i != chatModels.lastIndex) {
                HorizontalDivider(
                  modifier = Modifier.padding(horizontal = 14.dp),
                  color = MaterialTheme.colorScheme.outlineVariant,
                )
              }
            }
          }
        }

        CustomChatSection(customChat, onCustomChatChange)
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(8.dp))
        // 「透明背景」已移到候选提示词页，并按输入图格式门控（见 CandidatesStep）。

        SectionTitle("候选条数")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(1, 3, 5).forEach { n ->
            val selected = n == candidateCount
            Box(
              Modifier
                .clip(RoundedCornerShape(50))
                .background(
                  if (selected) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.surfaceContainer
                )
                .clickable { onCandidateCount(n) }
                .padding(horizontal = 26.dp, vertical = 10.dp)
            ) {
              Text(
                "$n",
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }


        Spacer(Modifier.height(8.dp))
        SectionTitle("输出")
        Surface(
          shape = RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text("生成后自动保存到相册", style = MaterialTheme.typography.bodyMedium)
              Text(
                "每次成功出图自动写入 Pictures/DoubaoImage；关闭后需手动点「保存到相册」",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = autoSave, onCheckedChange = onAutoSave)
          }
        }

        Spacer(Modifier.height(8.dp))
        StylePresetSection(presets, onPresetsChange)
        if (testMessage != null) {
          AlertDialog(
            onDismissRequest = onDismissTest,
            title = { Text("连接测试") },
            text = {
              Text(
                testMessage,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
              )
            },
            confirmButton = {
              TextButton(onClick = onDismissTest) { Text("知道了") }
            },
          )
        }
        Spacer(Modifier.height(16.dp))
      }

      Surface(color = MaterialTheme.colorScheme.background) {
        Box(
          Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = PAGE_PADDING, vertical = 10.dp)
        ) {
          PrimaryButton("测试连接", onClick = onTest, loading = testing)
        }
      }
    }
  }
}

@Composable
private fun KeyField(value: String, onChange: (String) -> Unit, label: String, mask: Boolean = true) {
  OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    placeholder = { Text("sk-…") },
    singleLine = true,
    shape = RoundedCornerShape(16.dp),
    visualTransformation = if (mask) PasswordVisualTransformation() else VisualTransformation.None,
    colors = OutlinedTextFieldDefaults.colors(
      unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
      focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
      unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
      focusedBorderColor = MaterialTheme.colorScheme.primary,
    ),
    modifier = Modifier.fillMaxWidth(),
  )
}

@Composable
private fun ModelRow(id: String, label: String, selected: Boolean, onSelect: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable { onSelect() }
      .padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(selected = selected, onClick = onSelect)
    Column(Modifier.padding(start = 2.dp)) {
      Text(label, style = MaterialTheme.typography.bodyMedium)
      Text(
        id,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontFamily = FontFamily.Monospace,
      )
    }
  }
}

// ------------------------------------------------------------------ 阻塞态

@Composable
fun BlockingStep(text: String) {
  Box(
    Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.28f)),
    contentAlignment = Alignment.Center,
  ) {
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
      Row(
        Modifier.padding(horizontal = 22.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
      }
    }
  }
}

/** 风格灵感的增删改：设置页用 */
@Composable
private fun StylePresetSection(
  presets: List<StylePreset>,
  onChange: (List<StylePreset>) -> Unit,
) {
  var showDialog by remember { mutableStateOf(false) }
  var editIndex by remember { mutableStateOf(-1) }
  var labelText by remember { mutableStateOf("") }
  var promptText by remember { mutableStateOf("") }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SectionTitle("风格灵感", "点一下自动填入")
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(Modifier.padding(vertical = 4.dp)) {
        if (presets.isEmpty()) {
          Text(
            "还没有风格，点下面添加",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp),
          )
        }
        presets.forEachIndexed { i, p ->
          Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text(p.label, style = MaterialTheme.typography.bodyMedium)
              Text(
                p.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            Text(
              "编辑",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                editIndex = i
                labelText = p.label
                promptText = p.prompt
                showDialog = true
              }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
            Text(
              "删除",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
              modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                onChange(presets.filterIndexed { idx, _ -> idx != i })
              }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
          }
          if (i != presets.lastIndex) {
            HorizontalDivider(
              modifier = Modifier.padding(horizontal = 14.dp),
              color = MaterialTheme.colorScheme.outlineVariant,
            )
          }
        }
      }
    }
    GhostButton(
      text = "＋ 添加风格",
      onClick = {
        editIndex = -1
        labelText = ""
        promptText = ""
        showDialog = true
      },
    )
  }

  if (showDialog) {
    AlertDialog(
      onDismissRequest = { showDialog = false },
      title = { Text(if (editIndex >= 0) "编辑风格" else "添加风格") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = labelText,
            onValueChange = { labelText = it },
            label = { Text("名称（可带 emoji）") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
          )
          OutlinedTextField(
            value = promptText,
            onValueChange = { promptText = it },
            label = { Text("点一下填入的提示词") },
            minLines = 2,
            shape = RoundedCornerShape(14.dp),
          )
        }
      },
      confirmButton = {
        TextButton(onClick = {
          val label = labelText.trim()
          val prompt = promptText.trim()
          if (label.isNotEmpty() && prompt.isNotEmpty()) {
            val list = presets.toMutableList()
            val item = StylePreset(label, prompt)
            if (editIndex >= 0) list[editIndex] = item else list.add(item)
            onChange(list)
            showDialog = false
          }
        }) { Text("保存") }
      },
      dismissButton = {
        TextButton(onClick = { showDialog = false }) { Text("取消") }
      },
    )
  }
}

/** 自定义增强模型的 UI 状态（OpenAI 兼容端点） */
data class CustomChatUi(
  val enabled: Boolean = false,
  val baseUrl: String = "",
  val modelId: String = "",
  val apiKey: String = "",
  val supportsVision: Boolean = true,
)

data class ChatVendor(val label: String, val baseUrl: String, val modelId: String)

val CHAT_VENDORS = listOf(
  ChatVendor("DeepSeek 官方", "https://api.deepseek.com", "deepseek-flash"),
  ChatVendor("OpenCode Go", "https://opencode.ai/inference/go/openai/v1", "deepseek-v4.1-flash"),
)

@Composable
private fun CustomChatSection(
  state: CustomChatUi,
  onChange: (CustomChatUi) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    SectionTitle("自定义增强模型", "任意 OpenAI 兼容端点")
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surfaceContainer,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text("启用自定义模型", style = MaterialTheme.typography.bodyMedium)
          Text(
            "中转站 / 自建 vLLM / Ollama / 其它厂商",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = state.enabled,
          onCheckedChange = { on ->
            // 打开时若还没填，默认走官方通道，避免空白
            val fallback = CHAT_VENDORS.first()
            onChange(
              if (on && state.baseUrl.isBlank()) {
                state.copy(enabled = true, baseUrl = fallback.baseUrl, modelId = fallback.modelId)
              } else {
                state.copy(enabled = on)
              },
            )
          },
        )
      }
    }

    if (state.enabled) {
      Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        CHAT_VENDORS.forEach { preset ->
          Box(
            Modifier
              .clip(RoundedCornerShape(50))
              .background(
                if (state.baseUrl == preset.baseUrl) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer
              )
              .clickable {
                onChange(state.copy(baseUrl = preset.baseUrl, modelId = preset.modelId))
              }
              .padding(horizontal = 12.dp, vertical = 7.dp)
          ) {
            Text(
              preset.label,
              style = MaterialTheme.typography.bodySmall,
              color = if (state.baseUrl == preset.baseUrl) MaterialTheme.colorScheme.onPrimaryContainer
              else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      KeyField(state.baseUrl, { onChange(state.copy(baseUrl = it)) }, "Base URL", mask = false)
      KeyField(state.modelId, { onChange(state.copy(modelId = it)) }, "模型名", mask = false)
      KeyField(state.apiKey, { onChange(state.copy(apiKey = it)) }, "API Key")

      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(Modifier.weight(1f)) {
            Text("该模型支持读图", style = MaterialTheme.typography.bodyMedium)
            Text(
              "关闭后只按文字推测，效果会差一些",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = state.supportsVision,
            onCheckedChange = { onChange(state.copy(supportsVision = it)) },
          )
        }
      }
    }
  }
}

/** 底栏的小胶囊：显示当前模型并可点击切换 */
@Composable
fun ModelChip(text: String, onClick: () -> Unit) {
  Box(
    Modifier
      .height(52.dp)
      .clip(RoundedCornerShape(18.dp))
      .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
      .clickable { onClick() }
      .padding(horizontal = 12.dp),
    contentAlignment = Alignment.Center,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(" ▾", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
  }
}

/**
 * 通用模型选择弹窗：不跳页面，就地切换。
 * [items] 是 (id, 标题, 副标题)
 */
@Composable
fun ModelPickerDialog(
  title: String,
  items: List<Triple<String, String, String>>,
  selectedId: String,
  onPick: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = {
      Column(
        Modifier
          .heightIn(max = 420.dp)
          .verticalScroll(rememberScrollState()),
      ) {
        items.forEach { (id, label, sub) ->
          val selected = id == selectedId
          Row(
            Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .clickable { onPick(id) }
              .padding(vertical = 10.dp, horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            RadioButton(selected = selected, onClick = { onPick(id) })
            Column(Modifier.weight(1f)) {
              Text(label, style = MaterialTheme.typography.bodyMedium)
              if (sub.isNotEmpty()) {
                Text(
                  sub,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("关闭") }
    },
  )
}

/**
 * 前后对比：底图画「生成结果」，上层画「原图」并按中间竖条裁剪，
 * 左右拖动竖条即可对比（类似 ComfyUI 的 image compare）。
 */
@Composable
private fun ComparePane(
  original: ImageBitmap,
  result: ImageBitmap,
  fraction: Float,
  onFraction: (Float) -> Unit,
  modifier: Modifier = Modifier,
) {
  BoxWithConstraints(modifier) {
    val fullWidth = maxWidth
    Box(
      Modifier
        .fillMaxSize()
        .pointerInput(Unit) {
          detectDragGestures { change, _ ->
            change.consume()
            onFraction((change.position.x / size.width).coerceIn(0f, 1f))
          }
        }
    ) {
      Image(
        bitmap = result,
        contentDescription = "生成结果",
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )

      Box(
        Modifier
          .fillMaxSize()
          .drawWithContent {
            clipRect(right = size.width * fraction) {
              this@drawWithContent.drawContent()
            }
          }
      ) {
        Image(
          bitmap = original,
          contentDescription = "原图",
          contentScale = ContentScale.Fit,
          modifier = Modifier.fillMaxSize(),
        )
      }

      // 竖条 + 圆形把手
      Box(
        Modifier
          .fillMaxHeight()
          .width(2.dp)
          .align(Alignment.CenterStart)
          .offset { IntOffset((fullWidth * fraction).toPx().roundToInt(), 0) }
          .background(Color.White.copy(alpha = 0.9f))
      )
      Box(
        Modifier
          .align(Alignment.CenterStart)
          .offset { IntOffset((fullWidth * fraction).toPx().roundToInt() - 18.dp.roundToPx(), 0) }
          .size(36.dp)
          .clip(CircleShape)
          .background(Color.White.copy(alpha = 0.92f))
          .wrapContentSize(Alignment.Center)
      ) {
        Text("⇔", color = Color(0xFF333333), fontSize = 16.sp)
      }

      // 左上/右上角标签
      Box(
        Modifier
          .align(Alignment.TopStart)
          .padding(8.dp)
          .clip(RoundedCornerShape(50))
          .background(Color.Black.copy(alpha = 0.45f))
          .padding(horizontal = 8.dp, vertical = 3.dp)
      ) { Text("原图", color = Color.White, style = MaterialTheme.typography.bodySmall) }
      Box(
        Modifier
          .align(Alignment.TopEnd)
          .padding(8.dp)
          .clip(RoundedCornerShape(50))
          .background(Color.Black.copy(alpha = 0.45f))
          .padding(horizontal = 8.dp, vertical = 3.dp)
      ) { Text("结果", color = Color.White, style = MaterialTheme.typography.bodySmall) }
    }
  }
}
