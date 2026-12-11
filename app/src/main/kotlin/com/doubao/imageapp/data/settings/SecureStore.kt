package com.doubao.imageapp.data.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 仅用于 API Key 的加解密封装。
 *
 * 实现方式：AndroidKeyStore 生成不可导出的 AES-256 密钥，AES/GCM/NoPadding 加密，
 * 输出 `Base64(IV || ciphertext)`。**不使用** androidx.security:security-crypto（不在依赖里）。
 *
 * 约束：任何路径都不打印、不返回明文给日志；加密失败时返回空串，调用方据此选择不落盘。
 */
internal class SecureStore(private val keyAlias: String = DEFAULT_KEY_ALIAS) {

  /** 加密；失败（Keystore 不可用等）返回 "" */
  fun encrypt(plain: String): String {
    if (plain.isEmpty()) return ""
    return try {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, secretKey())
      val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
      val iv = cipher.iv
      val packed = ByteArray(iv.size + cipherText.size)
      System.arraycopy(iv, 0, packed, 0, iv.size)
      System.arraycopy(cipherText, 0, packed, iv.size, cipherText.size)
      Base64.encodeToString(packed, Base64.NO_WRAP)
    } catch (t: Throwable) {
      ""
    }
  }

  /** 解密；失败（密钥被清除、密文损坏）返回 "" */
  fun decrypt(encoded: String): String {
    if (encoded.isEmpty()) return ""
    return try {
      val packed = Base64.decode(encoded, Base64.NO_WRAP)
      if (packed.size <= IV_SIZE) {
        ""
      } else {
        val iv = packed.copyOfRange(0, IV_SIZE)
        val cipherText = packed.copyOfRange(IV_SIZE, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        String(cipher.doFinal(cipherText), Charsets.UTF_8)
      }
    } catch (t: Throwable) {
      ""
    }
  }

  private fun secretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      keyAlias,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(KEY_SIZE_BITS)
      .setRandomizedEncryptionRequired(true)
      .build()
    generator.init(spec)
    return generator.generateKey()
  }

  private companion object {
    const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val DEFAULT_KEY_ALIAS = "doubao_image_app_api_key_v1"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_SIZE_BITS = 256
    const val IV_SIZE = 12
    const val TAG_BITS = 128
  }
}
