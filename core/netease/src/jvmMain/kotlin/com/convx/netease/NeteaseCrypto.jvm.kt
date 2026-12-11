package com.convx.netease

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

actual object NeteaseCrypto {
    // NetEase weapi RSA public key (same constants used by every public client).
    private val rsaModulus = BigInteger(
        "00e0b509f6259df8642dbc35662901477df22677ec152b5ff68ace615bb7b725152b3ab17a876aea8a5aa76d2e417629ec4ee341f56135fccf695280104e0312ecbda92557c93870114af6c9d05c4f7f0c3685b7a46bee255932575cce10b424d813cfe4875d3e82047b97ddef52741d546b8e289dc6935b3ece0462db0a22b8e7",
        16,
    )
    private val rsaExponent = BigInteger("010001", 16)
    private val random = SecureRandom()
    private const val SECRET_ALPHABET =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

    actual fun aesCbcEncryptBase64(plainText: String, key: String, iv: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.encodeToByteArray(), "AES"),
            IvParameterSpec(iv.encodeToByteArray()),
        )
        return Base64.getEncoder().encodeToString(cipher.doFinal(plainText.encodeToByteArray()))
    }

    actual fun aesEcbEncryptHex(plainText: String, key: String): String {
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.encodeToByteArray(), "AES"))
        return cipher.doFinal(plainText.encodeToByteArray()).toHex(uppercase = true)
    }

    actual fun rsaEncryptHex(text: String): String {
        val reversed = text.reversed()
        val padded = ByteArray(128)
        val bytes = reversed.encodeToByteArray()
        bytes.copyInto(padded, destinationOffset = 128 - bytes.size)
        val result = BigInteger(1, padded).modPow(rsaExponent, rsaModulus)
        return result.toString(16).padStart(256, '0')
    }

    actual fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.encodeToByteArray()).toHex(uppercase = false)

    actual fun randomSecretKey(length: Int): String = buildString(length) {
        repeat(length) { append(SECRET_ALPHABET[random.nextInt(SECRET_ALPHABET.length)]) }
    }

    actual fun randomHex(bytes: Int): String {
        val buffer = ByteArray(bytes)
        random.nextBytes(buffer)
        return buffer.toHex(uppercase = false)
    }

    private fun ByteArray.toHex(uppercase: Boolean): String {
        val digits = if (uppercase) "0123456789ABCDEF" else "0123456789abcdef"
        return buildString(size * 2) {
            for (byte in this@toHex) {
                val value = byte.toInt() and 0xFF
                append(digits[value shr 4])
                append(digits[value and 0x0F])
            }
        }
    }
}
