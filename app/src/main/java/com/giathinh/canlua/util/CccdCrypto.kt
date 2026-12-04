package com.giathinh.canlua.util

import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/**
 * Tiện ích mã hóa bảo vệ số CCCD người dùng.
 *
 * Kiến trúc Hybrid:
 * - V3 (Chuẩn hiện tại): AES/GCM/NoPadding (AEAD, IV 12 bytes, tag 128-bit) với khóa 256-bit
 *   phái sinh bằng PBKDF2WithHmacSHA256 (210.000 iterations, salt riêng V3) theo UID người dùng.
 *   Định dạng lưu trữ: "v3:<Base64_IV>:<Base64_Ciphertext>". Fail-closed khi mã hóa/giải mã lỗi.
 * - V2 (Backward compatibility): AES/CBC/PKCS5Padding (1000 iterations, salt V2), giải mã đồng bộ
 *   và nâng cấp lên V3 khi mã hóa lại.
 * - V1 (Legacy Fallback): Tự động nhận diện và giải mã dữ liệu cũ được mã hóa bằng khóa tĩnh trước đây,
 *   chỉ trả về nguyên bản cho chuỗi thô không có tiền tố phiên bản.
 */
object CccdCrypto {
    private const val ALGORITHM_V3 = "AES/GCM/NoPadding"
    private const val ALGORITHM_V2 = "AES/CBC/PKCS5Padding"
    private const val PREFIX_V3 = "v3:"
    private const val PREFIX_V2 = "v2:"
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val V3_ITERATION_COUNT = 210_000
    private const val V2_ITERATION_COUNT = 1000
    private const val KEY_LENGTH = 256
    private const val V3_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val MAX_UNWRAP_DEPTH = 16
    private const val DEFAULT_SEED = "CanLua_Default_User_Seed_2026"

    private val APP_SALT_V3 = "CanLua2026_SecureRiceCccdSalt_V3".toByteArray(Charsets.UTF_8)
    private val APP_SALT_V2 = "CanLua2026_SecureRiceCccdSalt_V2".toByteArray(Charsets.UTF_8)

    private val secureRandom = SecureRandom()
    private val v3KeyCache = ConcurrentHashMap<String, SecretKeySpec>()
    private val v2KeyCache = ConcurrentHashMap<String, SecretKeySpec>()

    // Legacy Key & IV spec dùng để fallback giải mã dữ liệu cũ
    private val legacyKeySpec: SecretKeySpec
    private val legacyIvSpec: IvParameterSpec

    init {
        val decodedKey = Base64.decode("Q2FuTHVhQXBwQ2NjZEtleTIwMjZTZWN1cmVLZXlLZXk=")
        legacyKeySpec = SecretKeySpec(decodedKey, "AES")
        val decodedIv = Base64.decode("Q2FuTHVhQXBwSXYyMDI2IQ==")
        legacyIvSpec = IvParameterSpec(decodedIv)
    }

    private fun deriveKey(
        uid: String?,
        salt: ByteArray,
        iterations: Int,
        cache: ConcurrentHashMap<String, SecretKeySpec>
    ): SecretKeySpec {
        val seed = if (uid.isNullOrBlank()) DEFAULT_SEED else uid
        return cache.computeIfAbsent(seed) {
            val keySpec = PBEKeySpec(seed.toCharArray(), salt, iterations, KEY_LENGTH)
            try {
                val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
                val keyBytes = factory.generateSecret(keySpec).encoded
                SecretKeySpec(keyBytes, "AES")
            } finally {
                keySpec.clearPassword()
            }
        }
    }

    /**
     * Mã hóa số CCCD sang định dạng V3 (AES-GCM AEAD) với Random IV 12 bytes.
     * Idempotent cho cả "v3:" và "v2:": giải mã trước khi mã hóa lại sang "v3:",
     * và trả về nguyên bản nếu ciphertext đã có tiền tố không thể giải mã bằng UID hiện tại.
     * Fail-closed: ném IllegalStateException nếu thao tác cipher thất bại.
     */
    fun encrypt(plainText: String?, uid: String? = null): String? {
        if (plainText.isNullOrBlank()) return plainText
        val normalizedPlain = resolvePlainTextForEncryption(plainText, uid) ?: return plainText
        return encryptV3(normalizedPlain, uid)
    }

    private fun resolvePlainTextForEncryption(plainText: String, uid: String?): String? {
        if (!plainText.startsWith(PREFIX_V3) && !plainText.startsWith(PREFIX_V2)) {
            return plainText
        }
        val unwrapped = decrypt(plainText, uid)
        val cannotUnwrap = unwrapped.isNullOrBlank() ||
            unwrapped.startsWith(PREFIX_V3) ||
            unwrapped.startsWith(PREFIX_V2)
        return if (cannotUnwrap) null else unwrapped
    }

    private fun encryptV3(plainText: String, uid: String?): String {
        return try {
            val key = deriveKey(uid, APP_SALT_V3, V3_ITERATION_COUNT, v3KeyCache)
            val iv = ByteArray(V3_IV_LENGTH_BYTES).apply { secureRandom.nextBytes(this) }
            val cipher = Cipher.getInstance(ALGORITHM_V3)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val ivB64 = Base64.encode(iv)
            val cipherB64 = Base64.encode(encryptedBytes)
            "$PREFIX_V3$ivB64:$cipherB64"
        } catch (e: Exception) {
            throw IllegalStateException("Failed to encrypt CCCD with AES-GCM v3", e)
        }
    }

    /**
     * Giải mã chuỗi CCCD.
     * Hỗ trợ V3 (AES-GCM, fail-closed trả về "" khi bị giả mạo/sai khóa),
     * V2 (bóc tách nhiều lớp AES-CBC), và V1 Legacy fallback cho chuỗi không có tiền tố.
     */
    fun decrypt(cipherText: String?, uid: String? = null): String? {
        if (cipherText.isNullOrBlank()) return cipherText
        return when {
            cipherText.startsWith(PREFIX_V3) -> decryptV3(cipherText, uid)
            cipherText.startsWith(PREFIX_V2) -> decryptV2(cipherText, uid)
            else -> decryptV1Legacy(cipherText)
        }
    }

    private fun decryptV3(cipherText: String, uid: String?): String {
        val parts = cipherText.substring(PREFIX_V3.length).split(":")
        if (parts.size != 2) return ""
        val (iv, encryptedBytes) = try {
            Base64.decode(parts[0]) to Base64.decode(parts[1])
        } catch (_: IllegalArgumentException) {
            return ""
        }
        if (iv.size != V3_IV_LENGTH_BYTES) return ""
        return decryptAesGcm(iv, encryptedBytes, uid).orEmpty()
    }

    private fun decryptAesGcm(iv: ByteArray, encryptedBytes: ByteArray, uid: String?): String? {
        return try {
            val key = deriveKey(uid, APP_SALT_V3, V3_ITERATION_COUNT, v3KeyCache)
            val cipher = Cipher.getInstance(ALGORITHM_V3)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptV2(cipherText: String, uid: String?): String {
        var current: String = cipherText
        var depth = 0
        while (current.startsWith(PREFIX_V2) && depth < MAX_UNWRAP_DEPTH) {
            val next = decryptV2Once(current, uid)?.takeIf { it != current } ?: break
            current = next
            depth++
        }
        if (depth > 0 && !current.startsWith(PREFIX_V2)) {
            return if (current.startsWith(PREFIX_V3)) decryptV3(current, uid) else current
        }
        return ""
    }

    private fun decryptV2Once(cipherText: String, uid: String?): String? {
        if (!cipherText.startsWith(PREFIX_V2)) return null
        val parts = cipherText.substring(PREFIX_V2.length).split(":")
        if (parts.size != 2) return null
        val (iv, encryptedBytes) = try {
            Base64.decode(parts[0]) to Base64.decode(parts[1])
        } catch (_: Exception) {
            return null
        }
        return decryptAesCbc(iv, encryptedBytes, uid)
            ?: if (!uid.isNullOrBlank()) decryptAesCbc(iv, encryptedBytes, null) else null
    }

    private fun decryptAesCbc(iv: ByteArray, encryptedBytes: ByteArray, uid: String?): String? {
        return try {
            val key = deriveKey(uid, APP_SALT_V2, V2_ITERATION_COUNT, v2KeyCache)
            val cipher = Cipher.getInstance(ALGORITHM_V2)
            cipher.init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
            String(cipher.doFinal(encryptedBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private fun decryptV1Legacy(cipherText: String): String {
        return try {
            val cipher = Cipher.getInstance(ALGORITHM_V2)
            cipher.init(Cipher.DECRYPT_MODE, legacyKeySpec, legacyIvSpec)
            val decodedBytes = Base64.decode(cipherText)
            val decryptedBytes = cipher.doFinal(decodedBytes)
            String(decryptedBytes, Charsets.UTF_8)
        } catch (_: Exception) {
            cipherText // Trả về text gốc nếu là chuỗi thô chưa từng mã hóa
        }
    }
}
