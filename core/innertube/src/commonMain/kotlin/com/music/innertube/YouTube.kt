package com.music.innertube

import com.convx.netease.NeteaseAlbum
import com.convx.netease.NeteaseApi
import com.convx.netease.NeteaseArtist
import com.convx.netease.NeteaseException
import com.convx.netease.NeteasePlaylist
import com.convx.netease.NeteaseSession
import com.convx.netease.NeteaseSong
import com.convx.netease.neteaseLyricsToRichSync
import com.music.innertube.models.AccountInfo
import com.music.innertube.models.Album
import com.music.innertube.models.AlbumItem
import com.music.innertube.models.Artist
import com.music.innertube.models.ArtistItem
import com.music.innertube.models.BrowseEndpoint
import com.music.innertube.models.MediaInfo
import com.music.innertube.models.PlaylistItem
import com.music.innertube.models.ResponseContext
import com.music.innertube.models.SearchSuggestions
import com.music.innertube.models.SongItem
import com.music.innertube.models.Thumbnails
import com.music.innertube.models.WatchEndpoint
import com.music.innertube.models.YouTubeClient
import com.music.innertube.models.YouTubeLocale
import com.music.innertube.models.comment.CommentRenderer
import com.music.innertube.models.comment.CommentThreadRenderer
import com.music.innertube.models.response.PlayerResponse
import com.music.innertube.pages.AlbumPage
import com.music.innertube.pages.ArtistItemsContinuationPage
import com.music.innertube.pages.ArtistItemsPage
import com.music.innertube.pages.ArtistPage
import com.music.innertube.pages.ArtistSection
import com.music.innertube.pages.BrowseResult
import com.music.innertube.pages.ChartsPage
import com.music.innertube.pages.ExplorePage
import com.music.innertube.pages.HistoryPage
import com.music.innertube.pages.HomePage
import com.music.innertube.pages.LibraryContinuationPage
import com.music.innertube.pages.LibraryPage
import com.music.innertube.pages.MoodAndGenres
import com.music.innertube.pages.NextResult
import com.music.innertube.pages.PlaylistContinuationPage
import com.music.innertube.pages.PlaylistPage
import com.music.innertube.pages.RelatedPage
import com.music.innertube.pages.SearchResult
import com.music.innertube.pages.SearchSummary
import com.music.innertube.pages.SearchSummaryPage

/**
 * NetEase-backed implementation behind the legacy YouTube facade.
 *
 * Plan A of the NetEase conversion: the model layer (SongItem etc.) and this
 * singleton keep their names so the UI stays untouched, while every call is
 * served by NetEase Cloud Music. Song/playlist/album/artist ids are NetEase
 * numeric ids in string form.
 */
open class YouTubeRepository(
    private val api: NeteaseApi = NeteaseSession.api,
) : InnertubeRepository {

    override var locale: YouTubeLocale = YouTubeLocale(gl = "CN", hl = "zh")
    override var visitorData: String? = null
    override var dataSyncId: String? = null

    override var cookie: String?
        get() = NeteaseSession.client.cookie
        set(value) {
            NeteaseSession.client.cookie = value
        }

    override var proxy: InnertubeProxySettings? = null
    override var proxyAuth: String? = null
    override var useLoginForBrowse: Boolean = true
    override var ipVersion: com.music.innertube.models.IpVersion =
        com.music.innertube.models.IpVersion.AUTO

    override suspend fun refreshVisitorData(): Result<String> = Result.success("")

    override suspend fun probeAudioStream(
        url: String,
        contentLength: Long?,
    ): AudioStreamProbeResult = AudioStreamProbeResult.RANGE_READABLE

    override fun clearGuestSession() {
        visitorData = null
        dataSyncId = null
    }

    // ---- Search ----

    override suspend fun searchSuggestions(query: String): Result<SearchSuggestions> =
        runCatching {
            SearchSuggestions(
                queries = api.searchSuggestions(query),
                recommendedItems = emptyList(),
            )
        }

    override suspend fun searchSummary(query: String): Result<SearchSummaryPage> =
        runCatching {
            val summaries = mutableListOf<SearchSummary>()
            api.searchSongs(query).takeIf { it.isNotEmpty() }?.let {
                summaries += SearchSummary("歌曲", it.map(NeteaseSong::toSongItem))
            }
            api.searchPlaylists(query).takeIf { it.isNotEmpty() }?.let {
                summaries += SearchSummary("歌单", it.map(NeteasePlaylist::toPlaylistItem))
            }
            api.searchAlbums(query).takeIf { it.isNotEmpty() }?.let {
                summaries += SearchSummary("专辑", it.map(NeteaseAlbum::toAlbumItem))
            }
            api.searchArtists(query).takeIf { it.isNotEmpty() }?.let {
                summaries += SearchSummary("艺人", it.map(NeteaseArtist::toArtistItem))
            }
            SearchSummaryPage(summaries)
        }

    override suspend fun search(query: String, filter: SearchFilter): Result<SearchResult> =
        runCatching {
            val items = when (filter) {
                SearchFilter.FILTER_ALBUM ->
                    api.searchAlbums(query).map(NeteaseAlbum::toAlbumItem)
                SearchFilter.FILTER_ARTIST ->
                    api.searchArtists(query).map(NeteaseArtist::toArtistItem)
                SearchFilter.FILTER_FEATURED_PLAYLIST,
                SearchFilter.FILTER_COMMUNITY_PLAYLIST,
                -> api.searchPlaylists(query).map(NeteasePlaylist::toPlaylistItem)
                else -> api.searchSongs(query).map(NeteaseSong::toSongItem)
            }
            SearchResult(items = items, continuation = null)
        }

    override suspend fun searchContinuation(continuation: String): Result<SearchResult> =
        Result.success(SearchResult(items = emptyList(), continuation = null))

    // ---- Detail pages ----

    override suspend fun album(browseId: String, withSongs: Boolean): Result<AlbumPage> =
        runCatching {
            val (album, songs) = api.albumDetail(browseId.toNeteaseId())
            AlbumPage(
                album = album.toAlbumItem(),
                songs = if (withSongs) songs.map(NeteaseSong::toSongItem) else emptyList(),
                otherVersions = emptyList(),
                description = album.description,
            )
        }

    override suspend fun albumSongs(
        playlistId: String,
        album: AlbumItem?,
    ): Result<List<SongItem>> = runCatching {
        val albumId = (album?.browseId ?: playlistId).toNeteaseId()
        api.albumDetail(albumId).second.map(NeteaseSong::toSongItem)
    }

    override suspend fun artist(browseId: String): Result<ArtistPage> = runCatching {
        val (artist, songs) = api.artistDetail(browseId.toNeteaseId())
        ArtistPage(
            artist = artist.toArtistItem(),
            sections = listOf(
                ArtistSection(
                    title = "热门歌曲",
                    items = songs.map(NeteaseSong::toSongItem),
                    moreEndpoint = null,
                ),
            ),
            description = artist.description,
            subscriberCountText = null,
        )
    }

    override suspend fun artistItems(endpoint: BrowseEndpoint): Result<ArtistItemsPage> =
        runCatching {
            val (_, songs) = api.artistDetail(endpoint.browseId.toNeteaseId())
            ArtistItemsPage(
                title = "热门歌曲",
                items = songs.map(NeteaseSong::toSongItem),
                continuation = null,
            )
        }

    override suspend fun artistItemsContinuation(
        continuation: String,
    ): Result<ArtistItemsContinuationPage> =
        Result.success(ArtistItemsContinuationPage(emptyList(), null))

    override suspend fun playlist(playlistId: String): Result<PlaylistPage> = runCatching {
        val detail = api.playlistDetail(playlistId.toNeteaseId())
        PlaylistPage(
            playlist = detail.playlist.toPlaylistItem(),
            songs = detail.songs.map(NeteaseSong::toSongItem),
            songsContinuation = null,
            continuation = null,
        )
    }

    override suspend fun playlistContinuation(
        continuation: String,
    ): Result<PlaylistContinuationPage> =
        Result.success(PlaylistContinuationPage(emptyList(), null))

    // ---- Home / explore / charts / library ----

    override suspend fun home(
        continuation: String?,
        params: String?,
        browseId: String,
    ): Result<HomePage> = runCatching {
        val sections = mutableListOf<HomePage.Section>()
        runCatching { api.dailyRecommendSongs() }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { songs ->
                sections += HomePage.Section(
                    title = "每日推荐",
                    label = null,
                    thumbnail = null,
                    endpoint = null,
                    items = songs.map(NeteaseSong::toSongItem),
                )
            }
        api.recommendedPlaylists().takeIf { it.isNotEmpty() }?.let { playlists ->
            sections += HomePage.Section(
                title = "推荐歌单",
                label = null,
                thumbnail = null,
                endpoint = null,
                items = playlists.map(NeteasePlaylist::toPlaylistItem),
            )
        }
        HomePage(chips = null, sections = sections, continuation = null)
    }

    override suspend fun explore(): Result<ExplorePage> = runCatching {
        ExplorePage(
            newReleaseAlbums = emptyList(),
            moodAndGenres = emptyList(),
        )
    }

    override suspend fun newReleaseAlbums(): Result<List<AlbumItem>> =
        Result.success(emptyList())

    override suspend fun moodAndGenres(): Result<List<MoodAndGenres>> =
        Result.success(emptyList())

    override suspend fun browse(browseId: String, params: String?): Result<BrowseResult> =
        runCatching {
            val playlists = api.recommendedPlaylists(limit = 50)
            BrowseResult(
                title = "推荐歌单",
                items = listOf(
                    BrowseResult.Item(
                        title = "推荐歌单",
                        items = playlists.map(NeteasePlaylist::toPlaylistItem),
                    ),
                ),
            )
        }

    override suspend fun library(browseId: String, tabIndex: Int): Result<LibraryPage> =
        runCatching {
            val account = api.account() ?: throw NeteaseException("Not signed in")
            val playlists = api.userPlaylists(account.userId)
            LibraryPage(
                items = playlists.map(NeteasePlaylist::toPlaylistItem),
                continuation = null,
            )
        }

    override suspend fun libraryContinuation(
        continuation: String,
    ): Result<LibraryContinuationPage> =
        Result.success(LibraryContinuationPage(emptyList(), null))

    override suspend fun libraryRecentActivity(): Result<LibraryPage> = library("", 0)

    override suspend fun getChartsPage(continuation: String?): Result<ChartsPage> =
        runCatching {
            val lists = api.toplists()
            ChartsPage(
                sections = listOf(
                    ChartsPage.ChartSection(
                        title = "排行榜",
                        items = lists.map(NeteasePlaylist::toPlaylistItem),
                        chartType = ChartsPage.ChartType.TOP,
                    ),
                ),
                continuation = null,
            )
        }

    override suspend fun musicHistory(): Result<HistoryPage> =
        Result.success(HistoryPage(sections = emptyList()))

    // ---- Write operations ----

    override suspend fun likeVideo(videoId: String, like: Boolean): Result<Unit> =
        runCatching {
            check(api.likeSong(videoId.toNeteaseId(), like)) { "Like failed" }
        }

    override suspend fun likePlaylist(playlistId: String, like: Boolean): Result<Unit> =
        runCatching {
            check(api.subscribePlaylist(playlistId.toNeteaseId(), like)) {
                "Subscribe playlist failed"
            }
        }

    override suspend fun subscribeChannel(channelId: String, subscribe: Boolean): Result<Unit> =
        Result.success(Unit)

    override suspend fun getChannelId(browseId: String): String = browseId

    override suspend fun addToPlaylist(playlistId: String, videoId: String): Result<Unit> =
        runCatching {
            check(api.addSongToPlaylist(playlistId.toNeteaseId(), videoId.toNeteaseId())) {
                "Add to playlist failed"
            }
        }

    override suspend fun addPlaylistToPlaylist(
        playlistId: String,
        addPlaylistId: String,
    ): Result<Unit> = runCatching {
        val detail = api.playlistDetail(addPlaylistId.toNeteaseId())
        for (song in detail.songs) {
            api.addSongToPlaylist(playlistId.toNeteaseId(), song.id)
        }
    }

    override suspend fun removeFromPlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String,
    ): Result<Unit> = runCatching {
        check(api.removeSongFromPlaylist(playlistId.toNeteaseId(), videoId.toNeteaseId())) {
            "Remove from playlist failed"
        }
    }

    override suspend fun moveSongPlaylist(
        playlistId: String,
        setVideoId: String,
        successorSetVideoId: String?,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun createPlaylist(title: String): String =
        api.createPlaylist(title)?.toString()
            ?: throw NeteaseException("Create playlist failed")

    override suspend fun renamePlaylist(playlistId: String, name: String): Result<Unit> =
        runCatching {
            check(api.renamePlaylist(playlistId.toNeteaseId(), name)) { "Rename failed" }
        }

    override suspend fun uploadCustomThumbnailLink(
        playlistId: String,
        image: ByteArray,
    ): Result<String?> = Result.success(null)

    override suspend fun removeThumbnailPlaylist(playlistId: String): Result<String?> =
        Result.success(null)

    override suspend fun deletePlaylist(playlistId: String): Result<Unit> = runCatching {
        check(api.deletePlaylist(playlistId.toNeteaseId())) { "Delete playlist failed" }
    }

    // ---- Playback ----

    override suspend fun player(
        videoId: String,
        playlistId: String?,
        client: YouTubeClient,
        signatureTimestamp: Int?,
        poToken: String?,
    ): Result<PlayerResponse> = runCatching {
        val songId = videoId.toNeteaseId()
        val stream = api.songStream(songId)
            ?: throw NeteaseException("No playable stream for song $songId")
        val song = runCatching { api.songDetails(listOf(songId)).firstOrNull() }.getOrNull()
        PlayerResponse(
            responseContext = ResponseContext(visitorData = null, serviceTrackingParams = null),
            playabilityStatus = PlayerResponse.PlayabilityStatus(status = "OK", reason = null),
            playerConfig = null,
            streamingData = PlayerResponse.StreamingData(
                formats = emptyList(),
                adaptiveFormats = listOf(
                    PlayerResponse.StreamingData.Format(
                        itag = 251,
                        url = stream.url,
                        mimeType = when (stream.type.lowercase()) {
                            "flac" -> "audio/flac"
                            "m4a", "aac" -> "audio/mp4"
                            else -> "audio/mpeg"
                        },
                        bitrate = stream.bitrate,
                        width = null,
                        height = null,
                        contentLength = null,
                        quality = "tiny",
                        fps = null,
                        qualityLabel = null,
                        averageBitrate = stream.bitrate,
                        audioQuality = "AUDIO_QUALITY_HIGH",
                        approxDurationMs = stream.durationMs?.toString(),
                        audioSampleRate = null,
                        audioChannels = 2,
                        loudnessDb = null,
                        lastModified = null,
                        signatureCipher = null,
                        cipher = null,
                        audioTrack = null,
                    ),
                ),
                expiresInSeconds = 3600,
            ),
            videoDetails = PlayerResponse.VideoDetails(
                videoId = videoId,
                title = song?.title,
                author = song?.artists?.joinToString(", ") { it.name },
                channelId = song?.artists?.firstOrNull()?.id?.toString().orEmpty(),
                lengthSeconds = ((stream.durationMs ?: song?.durationMs ?: 0L) / 1000).toString(),
                musicVideoType = "MUSIC_VIDEO_TYPE_ATV",
                viewCount = null,
                thumbnail = Thumbnails(thumbnails = emptyList()),
            ),
            playbackTracking = null,
        )
    }

    override suspend fun registerPlayback(
        playlistId: String?,
        playbackTracking: String,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun next(
        endpoint: WatchEndpoint,
        continuation: String?,
    ): Result<NextResult> = runCatching {
        val items = when {
            endpoint.playlistId != null ->
                api.playlistDetail(endpoint.playlistId.toNeteaseId()).songs
                    .map(NeteaseSong::toSongItem)
            endpoint.videoId != null ->
                api.songDetails(listOf(endpoint.videoId.toNeteaseId()))
                    .map(NeteaseSong::toSongItem)
            else -> emptyList()
        }
        NextResult(
            title = null,
            items = items,
            currentIndex = endpoint.index,
            lyricsEndpoint = endpoint.videoId?.let { BrowseEndpoint(browseId = it) },
            relatedEndpoint = null,
            continuation = null,
            endpoint = endpoint,
        )
    }

    override suspend fun lyrics(endpoint: BrowseEndpoint): Result<String?> = runCatching {
        val songId = endpoint.browseId.toNeteaseId()
        neteaseLyricsToRichSync(api.lyrics(songId))
    }

    override suspend fun related(endpoint: BrowseEndpoint): Result<RelatedPage> =
        Result.success(
            RelatedPage(
                songs = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
            ),
        )

    override suspend fun queue(
        videoIds: List<String>?,
        playlistId: String?,
    ): Result<List<SongItem>> = runCatching {
        when {
            !videoIds.isNullOrEmpty() ->
                api.songDetails(videoIds.map { it.toNeteaseId() })
                    .map(NeteaseSong::toSongItem)
            playlistId != null ->
                api.playlistDetail(playlistId.toNeteaseId()).songs
                    .map(NeteaseSong::toSongItem)
            else -> emptyList()
        }
    }

    override suspend fun transcript(videoId: String): Result<String> =
        Result.failure(NeteaseException("Transcript is not available for NetEase"))

    // ---- Account ----

    override suspend fun visitorData(): Result<String> = Result.success("")

    override suspend fun accountInfo(): Result<AccountInfo> = runCatching {
        val account = api.account() ?: throw NeteaseException("Not signed in")
        AccountInfo(
            name = account.nickname,
            email = null,
            channelHandle = null,
            thumbnailUrl = account.avatarUrl,
            dataSyncId = account.userId.toString(),
        )
    }

    override suspend fun getAccountChannels(): Result<List<AccountInfo>> =
        accountInfo().map { listOf(it) }

    override suspend fun feedback(tokens: List<String>): Result<Boolean> =
        Result.success(true)

    override suspend fun addSongToLibrary(videoId: String): Result<Boolean> =
        likeVideo(videoId, like = true).map { true }

    override suspend fun removeSongFromLibrary(videoId: String): Result<Boolean> =
        likeVideo(videoId, like = false).map { true }

    override suspend fun toggleSongLibrary(
        videoId: String,
        addToLibrary: Boolean,
    ): Result<Boolean> = likeVideo(videoId, like = addToLibrary).map { true }

    override suspend fun getMediaInfo(videoId: String): Result<MediaInfo> = runCatching {
        val song = api.songDetails(listOf(videoId.toNeteaseId())).firstOrNull()
            ?: throw NeteaseException("Song not found: $videoId")
        MediaInfo(
            videoId = videoId,
            title = song.title,
            author = song.artists.joinToString(", ") { it.name },
            authorId = song.artists.firstOrNull()?.id?.toString(),
            authorThumbnail = null,
            description = null,
            uploadDate = null,
            subscribers = null,
        )
    }

    suspend fun getNewPipeStreamUrls(videoId: String): List<Pair<Int, String>> {
        val stream = runCatching { api.songStream(videoId.toNeteaseId()) }.getOrNull()
            ?: return emptyList()
        return listOf(251 to stream.url)
    }

    suspend fun newPipePlayer(
        videoId: String,
        tempRes: PlayerResponse,
    ): PlayerResponse? = tempRes

    // ---- Comments (second stage; empty for now) ----

    override suspend fun comments(
        videoId: String,
    ): Result<Pair<List<CommentThreadRenderer>, String?>> =
        Result.success(emptyList<CommentThreadRenderer>() to null)

    override suspend fun commentContinuation(
        continuationToken: String,
    ): Result<Pair<List<CommentThreadRenderer>, String?>> =
        Result.success(emptyList<CommentThreadRenderer>() to null)

    override suspend fun commentReplies(
        replyToken: String,
    ): Result<Pair<List<CommentRenderer>, String?>> =
        Result.success(emptyList<CommentRenderer>() to null)
}

object YouTube : YouTubeRepository()

private fun String.toNeteaseId(): Long =
    removePrefix("VL").toLongOrNull()
        ?: throw NeteaseException("Not a NetEase id: $this")

private fun NeteaseSong.toSongItem(): SongItem = SongItem(
    id = id.toString(),
    title = title,
    artists = artists.map { Artist(name = it.name, id = it.id.toString()) },
    album = album?.let { Album(name = it.name, id = it.id.toString()) },
    duration = (durationMs / 1000).toInt().takeIf { it > 0 },
    musicVideoType = "MUSIC_VIDEO_TYPE_ATV",
    thumbnail = coverUrl.orEmpty(),
    explicit = false,
    endpoint = WatchEndpoint(videoId = id.toString()),
)

private fun NeteasePlaylist.toPlaylistItem(): PlaylistItem = PlaylistItem(
    id = id.toString(),
    title = title,
    author = creatorName?.let { Artist(name = it, id = creatorId?.toString()) },
    songCountText = "$trackCount 首",
    thumbnail = coverUrl,
    playEndpoint = WatchEndpoint(playlistId = id.toString()),
    shuffleEndpoint = null,
    radioEndpoint = null,
    isEditable = isMine,
)

private fun NeteaseAlbum.toAlbumItem(): AlbumItem = AlbumItem(
    browseId = id.toString(),
    playlistId = id.toString(),
    title = title,
    artists = artists.map { Artist(name = it.name, id = it.id.toString()) },
    year = publishYear,
    thumbnail = coverUrl.orEmpty(),
    description = description,
)

private fun NeteaseArtist.toArtistItem(): ArtistItem = ArtistItem(
    id = id.toString(),
    title = name,
    thumbnail = coverUrl,
    channelId = id.toString(),
    playEndpoint = null,
    shuffleEndpoint = null,
    radioEndpoint = null,
)
