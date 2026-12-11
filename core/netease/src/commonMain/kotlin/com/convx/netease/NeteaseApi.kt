package com.convx.netease

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** NetEase domain models (provider-internal; mapped to app models elsewhere). */
data class NeteaseSong(
    val id: Long,
    val title: String,
    val artists: List<NeteaseArtistRef>,
    val album: NeteaseAlbumRef?,
    val durationMs: Long,
    val coverUrl: String?,
    val fee: Int = 0,
)

data class NeteaseArtistRef(val id: Long, val name: String)

data class NeteaseAlbumRef(val id: Long, val name: String, val coverUrl: String? = null)

data class NeteasePlaylist(
    val id: Long,
    val title: String,
    val coverUrl: String?,
    val trackCount: Int,
    val creatorName: String?,
    val creatorId: Long?,
    val description: String?,
    val isMine: Boolean = false,
)

data class NeteaseAlbum(
    val id: Long,
    val title: String,
    val coverUrl: String?,
    val artists: List<NeteaseArtistRef>,
    val publishYear: Int?,
    val trackCount: Int?,
    val description: String?,
)

data class NeteaseArtist(
    val id: Long,
    val name: String,
    val coverUrl: String?,
    val description: String?,
)

data class NeteaseAccount(
    val userId: Long,
    val nickname: String,
    val avatarUrl: String?,
)

data class NeteaseStream(
    val url: String,
    val bitrate: Int,
    val type: String,
    val durationMs: Long?,
)

data class NeteaseLyrics(
    /** Word-by-word YRC text when available. */
    val yrc: String?,
    /** Line-synced LRC text. */
    val lrc: String?,
    /** Translated LRC text. */
    val translatedLrc: String?,
)

enum class QrLoginStatus(val code: Int) {
    EXPIRED(800),
    WAITING_SCAN(801),
    WAITING_CONFIRM(802),
    SUCCESS(803),
    UNKNOWN(-1),
    ;

    companion object {
        fun fromCode(code: Int): QrLoginStatus =
            entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Endpoint layer on top of [NeteaseClient]. All ids are NetEase numeric ids. */
class NeteaseApi(private val client: NeteaseClient) {

    // ---- QR login ----

    suspend fun qrLoginKey(): String {
        val response = client.weapi(
            "login/qrcode/unikey",
            buildJsonObject { put("type", 1) },
        )
        return response.string("unikey")
            ?: throw NeteaseException("QR login key missing")
    }

    fun qrLoginUrl(key: String): String =
        "${NeteaseClient.BASE_URL}/login?codekey=$key"

    suspend fun qrLoginCheck(key: String): QrLoginStatus {
        val response = client.weapi(
            "login/qrcode/client/login",
            buildJsonObject {
                put("key", key)
                put("type", 1)
            },
        )
        val code = response.int("code") ?: -1
        if (code == QrLoginStatus.SUCCESS.code) {
            // The session cookie arrives via Set-Cookie and is captured by the client.
            response.string("cookie")?.let { raw ->
                val merged = NeteaseClient.parseCookies(client.cookie)
                merged.putAll(NeteaseClient.parseCookies(raw.replace(";;", ";")))
                client.cookie = merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
        }
        return QrLoginStatus.fromCode(code)
    }

    suspend fun account(): NeteaseAccount? {
        if (!client.isLoggedIn) return null
        val response = client.weapi("nuser/account/get", buildJsonObject { })
        val profile = response.obj("profile") ?: return null
        val userId = profile.long("userId") ?: return null
        return NeteaseAccount(
            userId = userId,
            nickname = profile.string("nickname").orEmpty(),
            avatarUrl = profile.string("avatarUrl"),
        )
    }

    suspend fun logout() {
        runCatching { client.weapi("logout", buildJsonObject { }) }
        client.cookie = null
    }

    // ---- Search ----

    suspend fun searchSongs(query: String, limit: Int = 30, offset: Int = 0): List<NeteaseSong> {
        val result = cloudSearch(query, type = 1, limit = limit, offset = offset)
        return result.array("songs").mapNotNull { it.asObject()?.toSong() }
    }

    suspend fun searchPlaylists(query: String, limit: Int = 30, offset: Int = 0): List<NeteasePlaylist> {
        val result = cloudSearch(query, type = 1000, limit = limit, offset = offset)
        return result.array("playlists").mapNotNull { it.asObject()?.toPlaylist() }
    }

    suspend fun searchAlbums(query: String, limit: Int = 30, offset: Int = 0): List<NeteaseAlbum> {
        val result = cloudSearch(query, type = 10, limit = limit, offset = offset)
        return result.array("albums").mapNotNull { it.asObject()?.toAlbum() }
    }

    suspend fun searchArtists(query: String, limit: Int = 30, offset: Int = 0): List<NeteaseArtist> {
        val result = cloudSearch(query, type = 100, limit = limit, offset = offset)
        return result.array("artists").mapNotNull { it.asObject()?.toArtist() }
    }

    suspend fun searchSuggestions(query: String): List<String> {
        val response = client.weapi(
            "search/suggest/web",
            buildJsonObject { put("s", query) },
        )
        val result = response.obj("result") ?: return emptyList()
        val songs = result.array("songs").mapNotNull { it.asObject()?.string("name") }
        val artists = result.array("artists").mapNotNull { it.asObject()?.string("name") }
        return (songs + artists).distinct()
    }

    private suspend fun cloudSearch(query: String, type: Int, limit: Int, offset: Int): JsonObject {
        val response = client.weapi(
            "cloudsearch/get/web",
            buildJsonObject {
                put("s", query)
                put("type", type)
                put("limit", limit)
                put("offset", offset)
                put("total", true)
            },
        )
        return response.obj("result") ?: JsonObject(emptyMap())
    }

    // ---- Playlists / library ----

    suspend fun userPlaylists(userId: Long, limit: Int = 100, offset: Int = 0): List<NeteasePlaylist> {
        val response = client.weapi(
            "user/playlist",
            buildJsonObject {
                put("uid", userId)
                put("limit", limit)
                put("offset", offset)
            },
        )
        return response.array("playlist").mapNotNull { item ->
            item.asObject()?.toPlaylist()?.copy(
                isMine = item.asObject()?.obj("creator")?.long("userId") == userId,
            )
        }
    }

    suspend fun likedSongIds(userId: Long): List<Long> {
        val response = client.weapi(
            "song/like/get",
            buildJsonObject { put("uid", userId) },
        )
        return response.array("ids").mapNotNull { (it as? JsonPrimitive)?.longOrNull }
    }

    data class PlaylistDetail(
        val playlist: NeteasePlaylist,
        val songs: List<NeteaseSong>,
        val totalTrackCount: Int,
    )

    suspend fun playlistDetail(playlistId: Long, trackLimit: Int = 1000): PlaylistDetail {
        val response = client.weapi(
            "v6/playlist/detail",
            buildJsonObject {
                put("id", playlistId)
                put("n", 100000)
                put("s", 8)
            },
        )
        val playlistJson = response.obj("playlist")
            ?: throw NeteaseException("Playlist $playlistId not found")
        val playlist = playlistJson.toPlaylist()
            ?: throw NeteaseException("Playlist $playlistId malformed")
        val trackIds = playlistJson.array("trackIds")
            .mapNotNull { it.asObject()?.long("id") }
        val embedded = playlistJson.array("tracks").mapNotNull { it.asObject()?.toSong() }
        val songs = when {
            trackIds.size <= embedded.size -> embedded
            else -> songDetails(trackIds.take(trackLimit))
        }
        return PlaylistDetail(
            playlist = playlist,
            songs = songs,
            totalTrackCount = playlistJson.int("trackCount") ?: trackIds.size,
        )
    }

    suspend fun songDetails(ids: List<Long>): List<NeteaseSong> {
        if (ids.isEmpty()) return emptyList()
        val byId = mutableMapOf<Long, NeteaseSong>()
        for (chunk in ids.chunked(500)) {
            val response = client.weapi(
                "v3/song/detail",
                buildJsonObject {
                    put("c", chunk.joinToString(",", prefix = "[", postfix = "]") { "{\"id\":$it}" })
                },
            )
            response.array("songs").mapNotNull { it.asObject()?.toSong() }
                .forEach { byId[it.id] = it }
        }
        return ids.mapNotNull { byId[it] }
    }

    suspend fun albumDetail(albumId: Long): Pair<NeteaseAlbum, List<NeteaseSong>> {
        val response = client.weapi(
            "v1/album/$albumId",
            buildJsonObject { },
        )
        val albumJson = response.obj("album")
            ?: throw NeteaseException("Album $albumId not found")
        val album = albumJson.toAlbum()
            ?: throw NeteaseException("Album $albumId malformed")
        val songs = response.array("songs").mapNotNull { it.asObject()?.toSong() }
        return album to songs
    }

    suspend fun artistDetail(artistId: Long): Pair<NeteaseArtist, List<NeteaseSong>> {
        val response = client.weapi(
            "v1/artist/$artistId",
            buildJsonObject { },
        )
        val artistJson = response.obj("artist")
            ?: throw NeteaseException("Artist $artistId not found")
        val artist = artistJson.toArtist()
            ?: throw NeteaseException("Artist $artistId malformed")
        val songs = response.array("hotSongs").mapNotNull { it.asObject()?.toSong() }
        return artist to songs
    }

    suspend fun recommendedPlaylists(limit: Int = 30): List<NeteasePlaylist> {
        val response = client.weapi(
            "personalized/playlist",
            buildJsonObject {
                put("limit", limit)
                put("total", true)
                put("n", 1000)
            },
        )
        return response.array("result").mapNotNull { it.asObject()?.toPlaylist() }
    }

    suspend fun dailyRecommendSongs(): List<NeteaseSong> {
        val response = client.weapi(
            "v3/discovery/recommend/songs",
            buildJsonObject { },
        )
        val data = response.obj("data") ?: return emptyList()
        return data.array("dailySongs").mapNotNull { it.asObject()?.toSong() }
    }

    suspend fun toplists(): List<NeteasePlaylist> {
        val response = client.weapi("toplist", buildJsonObject { })
        return response.array("list").mapNotNull { it.asObject()?.toPlaylist() }
    }

    // ---- Playback ----

    /**
     * Resolve a playable URL, stepping down quality levels until one returns
     * a URL the account is entitled to. Returns null when nothing is playable.
     */
    suspend fun songStream(songId: Long): NeteaseStream? {
        for (level in QUALITY_LEVELS) {
            val response = runCatching {
                client.weapi(
                    "song/enhance/player/url/v1",
                    buildJsonObject {
                        putJsonArray("ids") { add(JsonPrimitive(songId)) }
                        put("level", level)
                        put("encodeType", "flac")
                    },
                )
            }.getOrNull() ?: continue
            val data = response.array("data").firstOrNull()?.asObject() ?: continue
            val url = data.string("url")?.takeIf { it.isNotBlank() } ?: continue
            return NeteaseStream(
                url = url,
                bitrate = data.int("br") ?: 0,
                type = data.string("type") ?: "mp3",
                durationMs = data.long("time"),
            )
        }
        return null
    }

    // ---- Lyrics ----

    suspend fun lyrics(songId: Long): NeteaseLyrics {
        val response = client.weapi(
            "song/lyric",
            buildJsonObject {
                put("id", songId)
                put("lv", -1)
                put("kv", -1)
                put("tv", -1)
                put("rv", -1)
                put("yv", -1)
                put("ytv", -1)
                put("yrv", -1)
            },
        )
        return NeteaseLyrics(
            yrc = response.obj("yrc")?.string("lyric"),
            lrc = response.obj("lrc")?.string("lyric"),
            translatedLrc = response.obj("tlyric")?.string("lyric"),
        )
    }

    // ---- Write operations ----

    suspend fun likeSong(songId: Long, like: Boolean): Boolean {
        val response = client.weapi(
            "radio/like",
            buildJsonObject {
                put("trackId", songId)
                put("like", like)
                put("time", 25)
                put("alg", "itembased")
            },
        )
        return response.int("code") == 200
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long): Boolean {
        val response = client.weapi(
            "playlist/manipulate/tracks",
            buildJsonObject {
                put("op", "add")
                put("pid", playlistId)
                put("trackIds", "[$songId]")
                put("imme", true)
            },
        )
        return response.int("code") == 200
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long): Boolean {
        val response = client.weapi(
            "playlist/manipulate/tracks",
            buildJsonObject {
                put("op", "del")
                put("pid", playlistId)
                put("trackIds", "[$songId]")
                put("imme", true)
            },
        )
        return response.int("code") == 200
    }

    suspend fun createPlaylist(title: String): Long? {
        val response = client.weapi(
            "playlist/create",
            buildJsonObject {
                put("name", title)
                put("privacy", 0)
                put("type", "NORMAL")
            },
        )
        return response.long("id") ?: response.obj("playlist")?.long("id")
    }

    suspend fun deletePlaylist(playlistId: Long): Boolean {
        val response = client.weapi(
            "playlist/delete",
            buildJsonObject { put("ids", "[$playlistId]") },
        )
        return response.int("code") == 200
    }

    suspend fun renamePlaylist(playlistId: Long, name: String): Boolean {
        val response = client.weapi(
            "playlist/name/update",
            buildJsonObject {
                put("id", playlistId)
                put("name", name)
            },
        )
        return response.int("code") == 200
    }

    suspend fun subscribePlaylist(playlistId: Long, subscribe: Boolean): Boolean {
        val response = client.weapi(
            if (subscribe) "playlist/subscribe" else "playlist/unsubscribe",
            buildJsonObject { put("id", playlistId) },
        )
        return response.int("code") == 200
    }

    companion object {
        private val QUALITY_LEVELS = listOf(
            "jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh", "higher", "standard",
        )
    }
}

// ---- JSON helpers ----

internal fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.longOrNull
        ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

internal fun JsonObject.int(key: String): Int? = long(key)?.toInt()

internal fun JsonObject.obj(key: String): JsonObject? =
    runCatching { this[key]?.jsonObject }.getOrNull()

internal fun JsonObject.array(key: String): JsonArray =
    runCatching { this[key]?.jsonArray }.getOrNull() ?: JsonArray(emptyList())

internal fun kotlinx.serialization.json.JsonElement.asObject(): JsonObject? =
    runCatching { jsonObject }.getOrNull()

internal fun JsonObject.toSong(): NeteaseSong? {
    val id = long("id") ?: return null
    val albumJson = obj("al") ?: obj("album")
    val artistsJson = array("ar").ifEmpty { array("artists") }
    return NeteaseSong(
        id = id,
        title = string("name").orEmpty(),
        artists = artistsJson.mapNotNull { element ->
            val artist = element.asObject() ?: return@mapNotNull null
            NeteaseArtistRef(
                id = artist.long("id") ?: 0L,
                name = artist.string("name").orEmpty(),
            )
        },
        album = albumJson?.let {
            NeteaseAlbumRef(
                id = it.long("id") ?: 0L,
                name = it.string("name").orEmpty(),
                coverUrl = it.string("picUrl"),
            )
        },
        durationMs = long("dt") ?: long("duration") ?: 0L,
        coverUrl = albumJson?.string("picUrl"),
        fee = int("fee") ?: 0,
    )
}

internal fun JsonObject.toPlaylist(): NeteasePlaylist? {
    val id = long("id") ?: return null
    val creator = obj("creator")
    return NeteasePlaylist(
        id = id,
        title = string("name").orEmpty(),
        coverUrl = string("coverImgUrl") ?: string("picUrl"),
        trackCount = int("trackCount") ?: 0,
        creatorName = creator?.string("nickname"),
        creatorId = creator?.long("userId"),
        description = string("description"),
    )
}

internal fun JsonObject.toAlbum(): NeteaseAlbum? {
    val id = long("id") ?: return null
    val publishTime = long("publishTime")
    return NeteaseAlbum(
        id = id,
        title = string("name").orEmpty(),
        coverUrl = string("picUrl") ?: string("blurPicUrl"),
        artists = array("artists").mapNotNull { element ->
            val artist = element.asObject() ?: return@mapNotNull null
            NeteaseArtistRef(
                id = artist.long("id") ?: 0L,
                name = artist.string("name").orEmpty(),
            )
        }.ifEmpty {
            obj("artist")?.let {
                listOf(NeteaseArtistRef(it.long("id") ?: 0L, it.string("name").orEmpty()))
            } ?: emptyList()
        },
        publishYear = publishTime?.let { epochMsToYear(it) },
        trackCount = int("size") ?: int("trackCount"),
        description = string("description"),
    )
}

internal fun JsonObject.toArtist(): NeteaseArtist? {
    val id = long("id") ?: return null
    return NeteaseArtist(
        id = id,
        name = string("name").orEmpty(),
        coverUrl = string("picUrl") ?: string("img1v1Url") ?: string("cover"),
        description = string("briefDesc"),
    )
}

private fun epochMsToYear(epochMs: Long): Int {
    // Civil-from-days algorithm; avoids platform date APIs in common code.
    val days = (epochMs / 86_400_000L) + 719_468L
    val era = if (days >= 0) days else days - 146_096L
    val eraDiv = era / 146_097L
    val doe = days - eraDiv * 146_097L
    val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
    val year = yoe + eraDiv * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val month = if (mp < 10L) mp + 3L else mp - 9L
    return (if (month <= 2L) year + 1L else year).toInt()
}
