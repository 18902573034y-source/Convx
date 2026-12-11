package com.convx.netease

/**
 * Platform crypto primitives needed by the NetEase weapi/eapi protocols.
 * Implemented with the JDK/Android standard library on JVM targets.
 */
expect object NeteaseCrypto {
    /** AES-128-CBC with PKCS5 padding, returns Base64 of the ciphertext. */
    fun aesCbcEncryptBase64(plainText: String, key: String, iv: String): String

    /** AES-128-ECB with PKCS5 padding, returns uppercase hex of the ciphertext. */
    fun aesEcbEncryptHex(plainText: String, key: String): String

    /** Textbook RSA (no padding) of the reversed secret key, returns lowercase hex. */
    fun rsaEncryptHex(text: String): String

    fun md5Hex(text: String): String

    /** Random alphanumeric string of [length] characters (weapi secret key). */
    fun randomSecretKey(length: Int): String

    /** Stable random hex string used as the persisted device identifier seed. */
    fun randomHex(bytes: Int): String
}
