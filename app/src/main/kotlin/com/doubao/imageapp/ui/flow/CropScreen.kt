package com.doubao.imageapp.ui.flow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.doubao.imageapp.core.media.CropRect
import kotlin.math.min
import kotlin.math.roundToInt

private val HANDLE_SIZE = 56.dp
private const val MIN_SIZE = 0.10f
private val CONTENT_PAD = 40.dp

private data class AspectPreset(val label: String, val ratio: Float?)

private val ASPECTS = listOf(
  AspectPreset("自由", null),
  AspectPreset("1:1", 1f),
  AspectPreset("4:3", 4f / 3f),
  AspectPreset("3:4", 3f / 4f),
  AspectPreset("16:9", 16f / 9f),
  AspectPreset("原图", -1f),
)

private enum class Handle { MOVE, TL, TR, BL, BR }

/**
 * 裁切 + 旋转编辑页。
 *
 * [bitmap] 由 ViewModel 提供且**已按当前角度转好**，这里只在正立的图上画裁切框。
 * 手势分两层：整块「移动层」负责拖动框，四个角的「把手」负责缩放——比把逻辑全塞进
 * 一个 pointerInput 里做命中测试可靠得多（真机上更好拖）。
 */
@Composable
fun CropScreen(
  bitmap: ImageBitmap?,
  sourceWidth: Int = 0,
  sourceHeight: Int = 0,
  initialRect: CropRect = CropRect.FULL,
  fineAngle: Float = 0f,
  safeRect: CropRect = CropRect.FULL,
  onFineAngleChange: (Float) -> Unit = {},
  onRotateLeft: () -> Unit,
  onRotateRight: () -> Unit,
  onCancel: () -> Unit,
  onConfirm: (CropRect) -> Unit,
) {
  var rect by remember(bitmap, safeRect, initialRect) {
    mutableStateOf(if (safeRect == CropRect.FULL) initialRect.clamped() else safeRect)
  }
  var presetIndex by remember(bitmap, safeRect) { mutableStateOf(0) }

  // 裁切过程中的返回键 = 取消裁切，避免直接退出导致"点了就跑"
  BackHandler(enabled = true) { onCancel() }

  // 显式向系统声明：整块裁切区域不参与左右边缘返回手势（OEM 更可靠）
  val view = androidx.compose.ui.platform.LocalView.current
  androidx.compose.runtime.DisposableEffect(Unit) {
    view.setOnApplyWindowInsetsListener { _, insets -> insets }
    onDispose {
      view.systemGestureExclusionRects = emptyList()
      view.setOnApplyWindowInsetsListener(null)
    }
  }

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
          "取消",
          color = Color(0xFFB9B9C2),
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.clickable { onCancel() }.padding(horizontal = 10.dp, vertical = 8.dp),
        )
        Text(
          "裁切旋转",
          color = Color.White,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.weight(1f),
          textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Text(
          "完成",
          color = MaterialTheme.colorScheme.primary,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.clickable { onConfirm(rect) }.padding(horizontal = 10.dp, vertical = 8.dp),
        )
      }

      // ---------------- 画布 ----------------
      BoxWithConstraints(
        Modifier
          .weight(1f)
          .fillMaxWidth()
          .padding(horizontal = CONTENT_PAD, vertical = 12.dp)
          // 让这片区域不参与系统「左右边缘滑动返回」，否则拖四角很容易被系统手势抢走
          .systemGestureExclusion(),
        contentAlignment = Alignment.Center,
      ) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val imgRect = remember(boxW, boxH, imageW, imageH) { fitRect(boxW, boxH, imageW, imageH) }
        val handlePx = with(density) { HANDLE_SIZE.toPx() }

        fun toPx(r: CropRect) = Rect(
          imgRect.left + r.left * imgRect.width,
          imgRect.top + r.top * imgRect.height,
          imgRect.left + r.right * imgRect.width,
          imgRect.top + r.bottom * imgRect.height,
        )

        fun aspectValue(): Float? {
          val p = ASPECTS[presetIndex].ratio ?: return null
          return if (p < 0f) imageW / imageH else p
        }

        /** 归一化空间里，保持目标比例并夹到 [0,1] */
        fun lockAspect(r: CropRect, anchorRight: Boolean, anchorBottom: Boolean): CropRect {
          val target = aspectValue() ?: return r.clamped()
          val an = target / (imageW / imageH)
          var w = r.width
          var h = w / an
          if (h > 1f) { h = 1f; w = h * an }
          if (w > 1f) { w = 1f; h = w / an }
          val right = if (anchorRight) r.right.coerceIn(w, 1f) else (r.left + w).coerceIn(w, 1f)
          val bottom = if (anchorBottom) r.bottom.coerceIn(h, 1f) else (r.top + h).coerceIn(h, 1f)
          val left = (right - w).coerceIn(0f, 1f - w)
          val top = (bottom - h).coerceIn(0f, 1f - h)
          return CropRect(left, top, left + w, top + h)
        }

        fun applyDrag(handle: Handle, start: CropRect, drag: Offset): CropRect {
          val dx = drag.x / imgRect.width
          val dy = drag.y / imgRect.height
          val r = when (handle) {
            Handle.MOVE -> CropRect(
              (start.left + dx).coerceIn(0f, 1f - start.width),
              (start.top + dy).coerceIn(0f, 1f - start.height),
              (start.left + dx).coerceIn(0f, 1f - start.width) + start.width,
              (start.top + dy).coerceIn(0f, 1f - start.height) + start.height,
            )
            Handle.TL -> CropRect(
              (start.left + dx).coerceIn(0f, start.right - MIN_SIZE),
              (start.top + dy).coerceIn(0f, start.bottom - MIN_SIZE),
              start.right, start.bottom,
            )
            Handle.TR -> CropRect(
              start.left,
              (start.top + dy).coerceIn(0f, start.bottom - MIN_SIZE),
              (start.right + dx).coerceIn(start.left + MIN_SIZE, 1f),
              start.bottom,
            )
            Handle.BL -> CropRect(
              (start.left + dx).coerceIn(0f, start.right - MIN_SIZE),
              start.top,
              start.right,
              (start.bottom + dy).coerceIn(start.top + MIN_SIZE, 1f),
            )
            Handle.BR -> CropRect(
              start.left,
              start.top,
              (start.right + dx).coerceIn(start.left + MIN_SIZE, 1f),
              (start.bottom + dy).coerceIn(start.top + MIN_SIZE, 1f),
            )
          }
          return when (handle) {
            Handle.MOVE -> r
            Handle.TL -> lockAspect(r, anchorRight = true, anchorBottom = true)
            Handle.TR -> lockAspect(r, anchorRight = false, anchorBottom = true)
            Handle.BL -> lockAspect(r, anchorRight = true, anchorBottom = false)
            Handle.BR -> lockAspect(r, anchorRight = false, anchorBottom = false)
          }
        }

        Box(Modifier.fillMaxSize()) {
          if (bitmap != null) {
            Image(
              bitmap = bitmap,
              contentDescription = "待裁切图片",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          }

          // 遮罩 + 边框 + 三分线（纯绘制，不接手势）
          Canvas(Modifier.fillMaxSize()) {
            val px = toPx(rect)
            val scrim = Color.Black.copy(alpha = 0.58f)
            drawRect(scrim, Offset(0f, 0f), Size(size.width, px.top))
            drawRect(scrim, Offset(0f, px.bottom), Size(size.width, size.height - px.bottom))
            drawRect(scrim, Offset(0f, px.top), Size(px.left, px.height))
            drawRect(scrim, Offset(px.right, px.top), Size(size.width - px.right, px.height))
            drawRect(Color.White, px.topLeft, px.size, style = Stroke(1.5.dp.toPx()))
            val thin = Color.White.copy(alpha = 0.32f)
            for (i in 1..2) {
              val x = px.left + px.width * i / 3f
              drawLine(thin, Offset(x, px.top), Offset(x, px.bottom), 1.dp.toPx())
              val y = px.top + px.height * i / 3f
              drawLine(thin, Offset(px.left, y), Offset(px.right, y), 1.dp.toPx())
            }
            // 四角 L 形标记
            val arm = 22.dp.toPx()
            val thick = 3.5.dp.toPx()
            listOf(
              Offset(px.left, px.top) to Offset(1f, 1f),
              Offset(px.right, px.top) to Offset(-1f, 1f),
              Offset(px.left, px.bottom) to Offset(1f, -1f),
              Offset(px.right, px.bottom) to Offset(-1f, -1f),
            ).forEach { (corner, dir) ->
              drawLine(Color.White, corner, Offset(corner.x + arm * dir.x, corner.y), thick)
              drawLine(Color.White, corner, Offset(corner.x, corner.y + arm * dir.y), thick)
            }
          }

          // 移动层：整个画布可拖（框内移动）；放在把手下层
          Box(
            Modifier
              .fillMaxSize()
              .pointerInput(bitmap, presetIndex) {
                var start = CropRect.FULL
                var accumulated = Offset.Zero
                detectDragGestures(
                  onDragStart = {
                    start = rect
                    accumulated = Offset.Zero
                  },
                  onDrag = { change, drag ->
                    change.consume()
                    accumulated += drag
                    rect = applyDrag(Handle.MOVE, start, accumulated)
                  },
                )
              }
          )

          // 四个角把手：独立的小方块，命中率高，真机好拖
          val px = toPx(rect)
          listOf(
            Handle.TL to Offset(px.left, px.top),
            Handle.TR to Offset(px.right, px.top),
            Handle.BL to Offset(px.left, px.bottom),
            Handle.BR to Offset(px.right, px.bottom),
          ).forEach { (handle, center) ->
            Box(
              modifier = Modifier
                .offset {
                  IntOffset(
                    (center.x - handlePx / 2f).roundToInt(),
                    (center.y - handlePx / 2f).roundToInt(),
                  )
                }
                .size(HANDLE_SIZE)
                .pointerInput(handle, bitmap, presetIndex) {
                  var start = CropRect.FULL
                  var accumulated = Offset.Zero
                  detectDragGestures(
                    onDragStart = {
                    start = rect
                    accumulated = Offset.Zero
                  },
                  onDrag = { change, drag ->
                    change.consume()
                    accumulated += drag
                    rect = applyDrag(handle, start, accumulated)
                  },
                  )
                },
              contentAlignment = Alignment.Center,
            ) {
              Box(
                Modifier
                  .size(16.dp)
                  .clip(CircleShape)
                  .background(Color.White.copy(alpha = 0.001f)),
              )
            }
          }
        }
      }

      // ---------------- 底部工具 ----------------
      Column(
        Modifier
          .fillMaxWidth()
          .background(Color(0xFF0C0C0F))
          .navigationBarsPadding()
          .padding(horizontal = 14.dp, vertical = 10.dp),
      ) {
        Row(
          Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ASPECTS.forEachIndexed { i, p ->
            val selected = i == presetIndex
            Box(
              Modifier
                .clip(RoundedCornerShape(50))
                .background(if (selected) Color.White else Color(0xFF25252C))
                .clickable {
                  presetIndex = i
                  rect = if (i == 0) rect.clamped() else aspectFullRect(p, imageW, imageH)
                }
                .padding(horizontal = 15.dp, vertical = 7.dp)
            ) {
              Text(
                p.label,
                color = if (selected) Color(0xFF111114) else Color(0xFFB9B9C2),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
              )
            }
          }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          RotateButton("↺ 左转", onRotateLeft)
          RotateButton("↻ 右转", onRotateRight)
          RotateButton("归零") { onFineAngleChange(0f) }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            "矫正",
            color = Color(0xFFB9B9C2),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(34.dp),
          )
          Slider(
            value = fineAngle,
            onValueChange = { onFineAngleChange(kotlin.math.round(it)) },
            valueRange = -45f..45f,
            steps = 89,
            colors = SliderDefaults.colors(
              thumbColor = MaterialTheme.colorScheme.primary,
              activeTrackColor = MaterialTheme.colorScheme.primary,
              inactiveTrackColor = Color(0xFF3A3A44),
            ),
            modifier = Modifier.weight(1f),
          )
          Text(
            "${fineAngle.roundToInt()}°",
            color = Color(0xFFB9B9C2),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(38.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
          )
        }
        Text(
          "框 " + ((rect.width * imageW).roundToInt()) + "×" + ((rect.height * imageH).roundToInt()) +
            " @(" + (rect.left * 100).roundToInt() + "," + (rect.top * 100).roundToInt() + "%)" +
            " · " + ASPECTS[presetIndex].label,
          color = Color(0xFF9A9AA6),
          style = MaterialTheme.typography.bodySmall,
        )
      }
    }
  }
}

@Composable
private fun RotateButton(text: String, onClick: () -> Unit) {
  Box(
    Modifier
      .clip(RoundedCornerShape(14.dp))
      .background(Color(0xFF25252C))
      .clickable { onClick() }
      .padding(horizontal = 14.dp, vertical = 9.dp)
  ) {
    Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
  }
}

private fun fitRect(containerW: Float, containerH: Float, imgW: Float, imgH: Float): Rect {
  if (containerW <= 0f || containerH <= 0f) return Rect.Zero
  val scale = min(containerW / imgW, containerH / imgH)
  val w = imgW * scale
  val h = imgH * scale
  val left = (containerW - w) / 2f
  val top = (containerH - h) / 2f
  return Rect(left, top, left + w, top + h)
}

/** 某比例下铺满的最大框（归一化） */
private fun aspectFullRect(preset: AspectPreset, imgW: Float, imgH: Float): CropRect {
  val ratio = preset.ratio ?: return CropRect.FULL
  val target = if (ratio < 0f) imgW / imgH else ratio
  val an = target / (imgW / imgH)
  return if (an >= 1f) {
    val h = 1f / an
    CropRect(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
  } else {
    val w = an
    CropRect((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
  }
}
