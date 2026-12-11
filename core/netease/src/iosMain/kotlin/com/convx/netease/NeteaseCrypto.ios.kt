package com.convx.netease

/** iOS targets are not part of the first-stage Android build. */
actual object NeteaseCrypto {
    actual fun aesCbcEncryptBase64(plainText: String, key: String, iv: String): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")

    actual fun aesEcbEncryptHex(plainText: String, key: String): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")

    actual fun rsaEncryptHex(text: String): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")

    actual fun md5Hex(text: String): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")

    actual fun randomSecretKey(length: Int): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")

    actual fun randomHex(bytes: Int): String =
        throw UnsupportedOperationException("NetEase crypto is not implemented on iOS yet")
}
