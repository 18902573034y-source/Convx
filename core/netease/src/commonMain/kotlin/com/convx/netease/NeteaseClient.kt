package com.convx.netease

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Parameters
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Minimal NetEase Cloud Music protocol client (weapi + eapi channels).
 *
 * Session state (login cookie + a stable device id generated on first use)
 * is held in memory here and persisted by the account repository through the
 * platform secure store. The device id must stay stable across launches to
 * avoid tripping NetEase risk control.
 */
class NeteaseClient(
    private val httpClient: HttpClient = HttpClient(),
) {
    @Volatile
    var cookie: String? = null

    @Volatile
    var deviceId: String? = null

    val isLoggedIn: Boolean
        get() = cookie?.contains("MUSIC_U") == true

    private val json = Json { ignoreUnknownKeys = true }

    /** POST a weapi endpoint, e.g. path = "cloudsearch/get/web". */
    suspend fun weapi(path: String, params: JsonObject): JsonObject {
        val csrf = cookieValue("__csrf").orEmpty()
        val payload = buildJsonObject {
            params.forEach { (key, value) -> put(key, value) }
            put("csrf_token", csrf)
        }
        val secretKey = NeteaseCrypto.randomSecretKey(16)
        val firstPass = NeteaseCrypto.aesCbcEncryptBase64(payload.toString(), PRESET_KEY, IV)
        val encryptedParams = NeteaseCrypto.aesCbcEncryptBase64(firstPass, secretKey, IV)
        val encSecKey = NeteaseCrypto.rsaEncryptHex(secretKey)
        val response = httpClient.post("$BASE_URL/weapi/$path?csrf_token=$csrf") {
            header(HttpHeaders.UserAgent, USER_AGENT)
            header(HttpHeaders.Referrer, "$BASE_URL/")
            cookieHeader()?.let { header(HttpHeaders.Cookie, it) }
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("params", encryptedParams)
                        append("encSecKey", encSecKey)
                    },
                ),
            )
        }
        captureCookies(response.headers.getAll(HttpHeaders.SetCookie))
        return json.parseToJsonElement(response.bodyAsText()) as? JsonObject
            ?: throw NeteaseException("Empty weapi response for $path")
    }

    /** POST an eapi endpoint, e.g. path = "song/enhance/player/url/v1". */
    suspend fun eapi(path: String, params: JsonObject): JsonObject {
        val apiPath = "/api/$path"
        val payload = buildJsonObject {
            params.forEach { (key, value) -> put(key, value) }
            put("header", eapiHeader())
        }
        val text = payload.toString()
        val digest = NeteaseCrypto.md5Hex("nobody${apiPath}use${text}md5forencrypt")
        val data = "$apiPath-36cd479b6b5-$text-36cd479b6b5-$digest"
        val encryptedParams = NeteaseCrypto.aesEcbEncryptHex(data, EAPI_KEY)
        val response = httpClient.post("$BASE_URL/eapi/$path") {
            header(HttpHeaders.UserAgent, USER_AGENT)
            cookieHeader()?.let { header(HttpHeaders.Cookie, it) }
            setBody(
                FormDataContent(
                    Parameters.build { append("params", encryptedParams) },
                ),
            )
        }
        captureCookies(response.headers.getAll(HttpHeaders.SetCookie))
        return json.parseToJsonElement(response.bodyAsText()) as? JsonObject
            ?: throw NeteaseException("Empty eapi response for $path")
    }

    private fun eapiHeader(): JsonObject = buildJsonObject {
        put("os", "android")
        put("appver", "8.20.30")
        put("versioncode", "8020030")
        put("buildver", "0")
        put("resolution", "1080x2400")
        put("deviceId", deviceId ?: NeteaseCrypto.randomHex(16).also { deviceId = it })
        put("requestId", NeteaseCrypto.randomHex(8))
    }

    private fun cookieHeader(): String? {
        val base = cookie?.takeIf { it.isNotBlank() }
        val device = deviceId
        val parts = listOfNotNull(
            base,
            device?.let { "deviceId=$it" },
            "os=android",
            "appver=8.20.30",
        )
        return parts.joinToString("; ").takeIf { it.isNotBlank() }
    }

    private fun captureCookies(setCookieHeaders: List<String>?) {
        if (setCookieHeaders.isNullOrEmpty()) return
        val current = parseCookies(cookie)
        var changed = false
        for (header in setCookieHeaders) {
            val pair = header.substringBefore(';').trim()
            val name = pair.substringBefore('=', missingDelimiterValue = "")
            val value = pair.substringAfter('=', missingDelimiterValue = "")
            if (name.isNotEmpty() && value.isNotEmpty() && current[name] != value) {
                current[name] = value
                changed = true
            }
        }
        if (changed) {
            cookie = current.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
    }

    fun cookieValue(name: String): String? = parseCookies(cookie)[name]

    companion object {
        const val BASE_URL = "https://music.163.com"
        private const val PRESET_KEY = "0CoJUm6Qyw8W8jud"
        private const val EAPI_KEY = "e82ckenh8dichen8"
        private const val IV = "0102030405060708"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 11; vivo) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        fun parseCookies(raw: String?): MutableMap<String, String> {
            val map = linkedMapOf<String, String>()
            raw?.split(';')?.forEach { part ->
                val trimmed = part.trim()
                val name = trimmed.substringBefore('=', missingDelimiterValue = "")
                val value = trimmed.substringAfter('=', missingDelimiterValue = "")
                if (name.isNotEmpty() && value.isNotEmpty()) map[name] = value
            }
            return map
        }
    }
}

class NeteaseException(message: String) : Exception(message)
