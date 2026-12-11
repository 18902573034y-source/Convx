package com.convx.netease

/**
 * Shared NetEase session. The account repository owns persistence and writes
 * the restored cookie/device id in here; every other consumer (catalog,
 * playback, lyrics) reads through the same client so login state is global.
 */
object NeteaseSession {
    val client: NeteaseClient = NeteaseClient()
    val api: NeteaseApi = NeteaseApi(client)
}

const val NETEASE_PROVIDER = "netease_cloud_music"

/**
 * Convert NetEase YRC word-by-word lyrics to ConvX rich-sync LRC format:
 * `[mm:ss.mmm]<mm:ss.mmm|mm:ss.mmm>word...` with no spaces injected between
 * CJK characters. Falls back to plain LRC when YRC is absent.
 *
 * YRC line format: `[startMs,durationMs](wordStartMs,wordDurationMs,0)word...`
 * Credit lines are JSON objects and are skipped.
 */
fun neteaseLyricsToRichSync(lyrics: NeteaseLyrics): String? {
    val yrc = lyrics.yrc?.takeIf { it.isNotBlank() }
    if (yrc != null) {
        val converted = convertYrc(yrc)
        if (converted.isNotBlank()) return converted
    }
    return lyrics.lrc?.takeIf { it.isNotBlank() }
}

private val yrcLineRegex = Regex("""^\[(\d+),(\d+)](.*)$""")
private val yrcWordRegex = Regex("""\((\d+),(\d+),\d+\)([^()]*)""")

internal fun convertYrc(yrc: String): String {
    val out = StringBuilder()
    for (rawLine in yrc.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("{")) continue
        val match = yrcLineRegex.matchEntire(line) ?: continue
        val lineStartMs = match.groupValues[1].toLong()
        val body = match.groupValues[3]
        val words = yrcWordRegex.findAll(body).toList()
        if (words.isEmpty()) {
            val text = body.trim()
            if (text.isNotEmpty()) {
                out.append('[').append(formatTimestamp(lineStartMs)).append(']')
                    .append(text).append('\n')
            }
            continue
        }
        out.append('[').append(formatTimestamp(lineStartMs)).append(']')
        for (word in words) {
            val startMs = word.groupValues[1].toLong()
            val durationMs = word.groupValues[2].toLong()
            val text = word.groupValues[3]
            if (text.isEmpty()) continue
            out.append('<')
                .append(formatTimestamp(startMs))
                .append('|')
                .append(formatTimestamp(startMs + durationMs))
                .append('>')
                .append(text)
        }
        out.append('\n')
    }
    return out.toString().trim()
}

private fun formatTimestamp(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val millis = ms % 1000
    return minutes.toString().padStart(2, '0') + ":" +
        seconds.toString().padStart(2, '0') + "." +
        millis.toString().padStart(3, '0')
}
