package com.convx.music.lyrics

import com.convx.netease.NeteaseSession
import com.convx.netease.neteaseLyricsToRichSync
import kotlinx.coroutines.CancellationException

/**
 * NetEase word-by-word (YRC) lyrics. The track id is the NetEase song id,
 * so local files must be skipped ([requiresVideoId] = true).
 */
object NeteaseLyricsProvider : LyricsProvider {
    override val id = "NetEaseCloudMusic"
    override val displayName = "网易云音乐"
    override val requiresVideoId = true

    override suspend fun getLyrics(
        id: String,
        title: String,
        artist: String,
        duration: Int,
        album: String?,
    ): Result<String> = try {
        val songId = id.toLongOrNull()
            ?: throw NoSuchElementException("Not a NetEase song id: $id")
        val lyrics = NeteaseSession.api.lyrics(songId)
        val converted = neteaseLyricsToRichSync(lyrics)
            ?: throw NoSuchElementException("No lyrics found")
        Result.success(converted)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}
