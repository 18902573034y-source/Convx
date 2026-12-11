package com.convx.music.utils

import android.content.Context
import com.convx.music.canvas.CanvasArtwork

/**
 * Spotify Canvas was removed in the NetEase conversion. Kept as a no-op so
 * canvas callers fall through to other artwork sources unchanged.
 */
object SpotifyCanvasLookup {
    suspend fun getBySongArtist(context: Context, song: String, artist: String): CanvasArtwork? =
        null
}
