package com.music.innertube

import com.music.innertube.models.response.PlayerResponse

/**
 * Stub replacing the NewPipe extractor in the NetEase build. NetEase stream
 * URLs arrive ready to play, so no signature deobfuscation is ever needed.
 */
object NewPipeExtractor {
    fun getSignatureTimestamp(videoId: String): Result<Int> =
        Result.failure(UnsupportedOperationException("NetEase build: no signature timestamp"))

    suspend fun getStreamUrl(
        format: PlayerResponse.StreamingData.Format,
        videoId: String,
    ): String? = format.url

    suspend fun newPipePlayer(videoId: String): List<Pair<Int, String>> = emptyList()
}
