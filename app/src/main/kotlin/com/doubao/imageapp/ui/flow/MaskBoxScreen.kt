package com.doubao.imageapp.ui.flow

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doubao.imageapp.core.image.RegionEditPrompt
import com.doubao.imageapp.core.media.CropRect
import kotlin.math.min
import kotlin.math.roundToInt

private val MASK_HANDLE_SIZE = 40.dp
private const val MASK_MIN_SIZE = 0.04f
private val MASK_CONTENT_PAD = 28.dp

private enum class MaskHandle { MOVE, TL, TR, BL, BR }

/**
 * 遮罩框选编辑页：在裁切后的图上拖一个矩形，写明要怎么改，提交给 Seedream 交互编辑。
 *
 * 画布手势分两层（与 CropScreen 一致）：整块「移动层」拖整框，四角「把手」缩放；
 * 框选坐标归一化到 0..1，提交时由 [RegionEditPrompt] 转成官方 0..999 的 <bbox>。
 */
@Composable
fun MaskBoxScreen(
  bitmap: ImageBitmap?,
  rect: CropRect,
  instruction: String,
  modelLabel: String,
  busy: Boolean,
  error: String?,
  onRectChange: (CropRect) -> Unit,
  onInstructionChange: (String) -> Unit,
  onModelClick: () -> Unit,
  onEditCrop: () -> Unit,
  onBack: () -> Unit,
  onGenerate: () -> Unit,
) {
  var handleMode by remember { mutableStateOf(MaskHandle.MOVE) }

  BackHandler(enabled = true) { onBack() }

  val imageW = (bitmap?.width ?: 1).toFloat()
  val imageH = (bitmap?.height ?: 1).toFloat()

  Surface(color = Color(0xFF0C0C0F)) {
    Column(Modifier.fillMaxSize()) {
      // ---------------- 顶栏 ----------------
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .statusBarsPadding()
          .height(52.dp)
          .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          "‹ 返回",
          color = Color(0xFFB9B9C2),
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.clickable { onBack() }.padding(horizontal = 8.dp, vertical = 8.dp),
        )
        Text(
          "遮罩修改",
          color = Color.White,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
          textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text(
          "重新裁切",
          color = Color(0xFFB9B9C2),
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.clickable { onEditCrop() }.padding(horizontal = 8.dp, vertical = 8.dp),
        )
      }

      // ---------------- 画布 ----------------
      BoxWithConstraints(
        Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(horizontal = MASK_CONTENT_PAD, vertical = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val imgRect = remember(boxW, boxH, imageW, imageH) { maskFitRect(boxW, boxH, imageW, imageH) }
        val handlePx = with(density) { MASK_HANDLE_SIZE.toPx() }

        fun toPx(r: CropRect) = Rect(
          imgRect.left + r.left * imgRect.width,
          imgRect.top + r.top * imgRect.height,
          imgRect.left + r.right * imgRect.width,
          imgRect.top + r.bottom * imgRect.height,
        )

        fun applyDrag(handle: MaskHandle, start: CropRect, dx: Float, dy: Float): CropRect {
          val nx = dx / imgRect.width
          val ny = dy / imgRect.height
          return when (handle) {
            MaskHandle.MOVE -> {
              val left = (start.left + nx).coerceIn(0f, 1f - start.width)
              val top = (start.top + ny).coerceIn(0f, 1f - start.height)
              CropRect(left, top, left + start.width, top + start.height)
            }
            MaskHandle.TL -> CropRect(
              (start.left + nx).coerceIn(0f, start.right - MASK_MIN_SIZE),
              (start.top + ny).coerceIn(0f, start.bottom - MASK_MIN_SIZE),
              start.right, start.bottom,
            )
            MaskHandle.TR -> CropRect(
              start.left,
              (start.top + ny).coerceIn(0f, start.bottom - MASK_MIN_SIZE),
              (start.right + nx).coerceIn(start.left + MASK_MIN_SIZE, 1f),
              start.bottom,
            )
            MaskHandle.BL -> CropRect(
              (start.left + nx).coerceIn(0f, start.right - MASK_MIN_SIZE),
              start.top,
              start.right,
              (start.bottom + ny).coerceIn(start.top + MASK_MIN_SIZE, 1f),
            )
            MaskHandle.BR -> CropRect(
              start.left,
              start.top,
              (start.right + nx).coerceIn(start.left + MASK_MIN_SIZE, 1f),
              (start.bottom + ny).coerceIn(start.top + MASK_MIN_SIZE, 1f),
            )
          }
        }

        Box(Modifier.fillMaxSize()) {
          if (bitmap != null) {
            Image(
              bitmap = bitmap,
              contentDescription = "待框选图片",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          }

          // 只压暗框外，框内保持原样，直观看出「改这里」
          Canvas(Modifier.fillMaxSize()) {
            val px = toPx(rect)
            val scrim = Color.Black.copy(alpha = 0.62f)
            drawRect(scrim, Offset(0f, 0f), Size(size.width, px.top))
            drawRect(scrim, Offset(0f, px.bottom), Size(size.width, size.height - px.bottom))
            drawRect(scrim, Offset(0f, px.top), Size(px.left, px.height))
            drawRect(scrim, Offset(px.right, px.top), Size(size.width - px.right, px.height))
            drawRect(Color(0xFFFFC94D), px.topLeft, px.size, style = Stroke(2.dp.toPx()))
          }

          // 移动层
          Box(
            Modifier
              .fillMaxSize()
              .pointerInput(bitmap) {
                var start = CropRect.FULL
                var accumulated = Offset.Zero
                detectDragGestures(
                  onDragStart = { start = rect; accumulated = Offset.Zero },
                  onDrag = { change, drag ->
                    change.consume()
                    accumulated += drag
                    onRectChange(applyDrag(handleMode, start, accumulated.x, accumulated.y))
                  },
                )
              }
          )

          // 四角把手
          val px = toPx(rect)
          listOf(
            MaskHandle.TL to Offset(px.left, px.top),
            MaskHandle.TR to Offset(px.right, px.top),
            MaskHandle.BL to Offset(px.left, px.bottom),
            MaskHandle.BR to Offset(px.right, px.bottom),
          ).forEach { (handle, center) ->
            Box(
              modifier = Modifier
                .size(MASK_HANDLE_SIZE)
                .offset {
                  androidx.compose.ui.unit.IntOffset(
                    (center.x - handlePx / 2f).roundToInt(),
                    (center.y - handlePx / 2f).roundToInt(),
                  )
                }
                .pointerInput(handle, bitmap) {
                  var start = CropRect.FULL
                  var accumulated = Offset.Zero
                  detectDragGestures(
                    onDragStart = { handleMode = handle; start = rect; accumulated = Offset.Zero },
                    onDrag = { change, drag ->
                      change.consume()
                      accumulated += drag
                      onRectChange(applyDrag(handle, start, accumulated.x, accumulated.y))
                    },
                  )
                },
              contentAlignment = Alignment.Center,
            ) {
              Box(
                Modifier
                  .size(18.dp)
                  .clip(CircleShape)
                  .background(Color(0xFFFFC94D)),
              )
            }
          }
        }
      }

      // ---------------- 底部指令 + 生成 ----------------
      Surface(color = Color(0xFF121216)) {
        Column(
          Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
          Text(
            "框 " + ((rect.width * imageW).roundToInt()) + "×" + ((rect.height * imageH).roundToInt()) +
              " · " + RegionEditPrompt.bboxToken(rect),
            color = Color(0xFF9A9AA6),
            style = MaterialTheme.typography.bodySmall,
          )
          Spacer(Modifier.height(8.dp))
          OutlinedTextField(
            value = instruction,
            onValueChange = onInstructionChange,
            placeholder = { Text("框内要改成什么？如：替换成花园", color = Color(0xFF7A7A86)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
          )
          if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
          }
          Spacer(Modifier.height(10.dp))
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF25252C))
                .clickable { onModelClick() }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
              Text("模型：$modelLabel ▾", color = Color.White, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(10.dp))
            Box(
              Modifier
                .weight(1f)
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFFFC94D))
                .clickable(enabled = !busy && instruction.isNotBlank()) { onGenerate() },
              contentAlignment = Alignment.Center,
            ) {
              Text(
                if (busy) "正在修改…" else "按框选区域修改",
                color = Color(0xFF241A00),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
              )
            }
          }
        }
      }
    }
  }
}

private fun maskFitRect(containerW: Float, containerH: Float, imgW: Float, imgH: Float): Rect {
  if (containerW <= 0f || containerH <= 0f) return Rect.Zero
  val scale = min(containerW / imgW, containerH / imgH)
  val w = imgW * scale
  val h = imgH * scale
  val left = (containerW - w) / 2f
  val top = (containerH - h) / 2f
  return Rect(left, top, left + w, top + h)
}
