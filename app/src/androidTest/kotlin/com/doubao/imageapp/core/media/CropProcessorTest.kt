package com.doubao.imageapp.core.media

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 回归测试：任意角度旋转不能回收调用方的位图。
 *
 * 背景：之前 [CropProcessor.rotate] 内部 recycle 了入参，而 ViewModel 传入的正是它长期持有的
 * 基础预览图，导致拖动角度滑杆第二次就崩在
 * `Canvas: trying to use a recycled bitmap`。
 */
@RunWith(AndroidJUnit4::class)
class CropProcessorTest {

  private val context = InstrumentationRegistry.getInstrumentation().targetContext

  private fun makeBitmap(w: Int = 400, h: Int = 300): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(Color.rgb(30, 60, 120))
    return bmp
  }

  @Test
  fun rotate_doesNotRecycleInput() {
    val processor = CropProcessor(context)
    val base = makeBitmap()

    val first = processor.rotate(base, 30f)

    assertFalse("源位图不能被回收", base.isRecycled)
    assertNotSame("必须返回新对象", base, first)

    // 关键回归点：基于同一个 base 再转一次
    val second = processor.rotate(base, 45f)
    assertFalse("第二次旋转后源位图仍必须可用", base.isRecycled)
    assertTrue(second.width > 0 && second.height > 0)

    listOf(first, second).forEach { if (!it.isRecycled) it.recycle() }
    base.recycle()
  }

  @Test
  fun rotate_sameAngleTwice_isStable() {
    val processor = CropProcessor(context)
    val base = makeBitmap()
    repeat(5) {
      val out = processor.rotate(base, 90f)
      assertEquals("90° 旋转应交换宽高", base.height, out.width)
      out.recycle()
      assertFalse(base.isRecycled)
    }
    base.recycle()
  }

  @Test
  fun rotate_zeroDegrees_returnsIndependentCopy() {
    val processor = CropProcessor(context)
    val base = makeBitmap()
    val out = processor.rotate(base, 0f)
    assertNotSame("0° 也要返回独立对象，避免调用方误判所有权", base, out)
    assertFalse(base.isRecycled)
    out.recycle()
    base.recycle()
  }

  @Test
  fun rotate_arbitraryAngle_growsBoundingBox() {
    val processor = CropProcessor(context)
    val base = makeBitmap(400, 300)
    val out = processor.rotate(base, 15f)
    // 旋转后外接矩形必然比原图大
    assertTrue("外接矩形应大于原图", out.width >= base.width && out.height > base.height)
    assertFalse(base.isRecycled)
    out.recycle()
    base.recycle()
  }
}
