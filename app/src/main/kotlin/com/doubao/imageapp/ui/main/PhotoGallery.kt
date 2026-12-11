package com.doubao.imageapp.ui.main

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「查看全部照片」：按系统规范申请照片权限后，直接读 MediaStore 展示全部图片。
 *
 * 系统 Photo Picker 不需要权限，但部分厂商实现只给出媒体库的一个子集；
 * 拿到 READ_MEDIA_IMAGES 后由应用自己列相册，才能真正看到全部照片。
 * Android 14+ 同时申请 READ_MEDIA_VISUAL_USER_SELECTED，系统会给出
 * 「允许访问所有照片 / 仅选择照片 / 不允许」的标准三选一弹窗。
 */
enum class PhotoAccess { FULL, PARTIAL, DENIED }

fun photoPermissions(): Array<String> = when {
  Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
    Manifest.permission.READ_MEDIA_IMAGES,
    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
  )
  Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
    arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
  else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

/** 读实时权限状态而非回调结果，才能区分 Android 14 的「仅允许选定照片」 */
fun photoAccess(context: Context): PhotoAccess {
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    if (granted(context, Manifest.permission.READ_MEDIA_IMAGES)) return PhotoAccess.FULL
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
      granted(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    ) return PhotoAccess.PARTIAL
    return PhotoAccess.DENIED
  }
  return if (granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)) {
    PhotoAccess.FULL
  } else {
    PhotoAccess.DENIED
  }
}

private fun granted(context: Context, permission: String): Boolean =
  ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

data class GalleryPhoto(val uri: Uri, val name: String, val dateAdded: Long)

/** 按加入时间倒序列出媒体库全部图片；部分授权时系统只会返回用户选定的那些 */
fun queryGalleryPhotos(context: Context): List<GalleryPhoto> {
  val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
  } else {
    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
  }
  val projection = arrayOf(
    MediaStore.Images.Media._ID,
    MediaStore.Images.Media.DISPLAY_NAME,
    MediaStore.Images.Media.DATE_ADDED,
  )
  val result = mutableListOf<GalleryPhoto>()
  runCatching {
    context.contentResolver.query(
      collection,
      projection,
      null,
      null,
      "${MediaStore.Images.Media.DATE_ADDED} DESC",
    )?.use { cursor ->
      val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
      val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
      val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
      while (cursor.moveToNext()) {
        result += GalleryPhoto(
          uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol)),
          name = cursor.getString(nameCol).orEmpty(),
          dateAdded = cursor.getLong(dateCol),
        )
      }
    }
  }
  return result
}

private suspend fun loadGalleryThumbnail(context: Context, uri: Uri): ImageBitmap? =
  withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      runCatching { context.contentResolver.loadThumbnail(uri, Size(320, 320), null) }
        .getOrNull()?.let { return@withContext it.asImageBitmap() }
    }
    runCatching {
      context.contentResolver.openInputStream(uri)?.use { input ->
        BitmapFactory.decodeStream(
          input,
          null,
          BitmapFactory.Options().apply { inSampleSize = 4 },
        )?.asImageBitmap()
      }
    }.getOrNull()
  }

@Composable
fun PhotoGalleryScreen(
  access: PhotoAccess,
  onPick: (Uri) -> Unit,
  onBack: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val context = LocalContext.current
  BackHandler { onBack() }

  val photos by produceState(initialValue = emptyList<GalleryPhoto>(), context, access) {
    value = withContext(Dispatchers.IO) { queryGalleryPhotos(context) }
  }

  Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
      Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Box(
          modifier = Modifier.size(44.dp)
            .clip(RoundedCornerShape(50))
            .clickable { onBack() },
          contentAlignment = Alignment.Center,
        ) {
          Text("‹", fontSize = 30.sp, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
          "选择照片",
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.weight(1f),
        )
        Text(
          "共 ${photos.size} 张",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(end = 14.dp),
        )
      }

      // Android 14「仅允许选定照片」：只能看到用户勾选的少数几张，引导去系统设置放开
      if (access == PhotoAccess.PARTIAL) {
        Surface(
          color = MaterialTheme.colorScheme.tertiaryContainer,
          shape = RoundedCornerShape(16.dp),
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              "当前仅能查看你选定的照片。到系统设置改为「允许访问所有照片」即可看到全部。",
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenSettings) { Text("去设置") }
          }
        }
      }

      if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text(
            "没有读取到照片",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        LazyVerticalGrid(
          columns = GridCells.Fixed(3),
          modifier = Modifier.fillMaxSize().navigationBarsPadding(),
          contentPadding = PaddingValues(2.dp),
          horizontalArrangement = Arrangement.spacedBy(2.dp),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          items(photos, key = { it.uri.toString() }) { photo ->
            GalleryTile(photo) { onPick(photo.uri) }
          }
        }
      }
    }
  }
}

@Composable
private fun GalleryTile(photo: GalleryPhoto, onClick: () -> Unit) {
  val context = LocalContext.current
  var thumbnail by remember(photo.uri) { mutableStateOf<ImageBitmap?>(null) }
  LaunchedEffect(photo.uri) { thumbnail = loadGalleryThumbnail(context, photo.uri) }

  Box(
    modifier = Modifier
      .aspectRatio(1f)
      .clip(RoundedCornerShape(6.dp))
      .background(MaterialTheme.colorScheme.surfaceContainer)
      .clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    thumbnail?.let {
      Image(
        bitmap = it,
        contentDescription = photo.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}
