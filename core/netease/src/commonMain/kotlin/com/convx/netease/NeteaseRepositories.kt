package com.convx.netease

import com.convx.music.account.MusicAccount
import com.convx.music.account.MusicAccountError
import com.convx.music.account.MusicAccountRepository
import com.convx.music.account.MusicAccountResult
import com.convx.music.account.MusicAccountState
import com.convx.music.account.MusicSignInResult
import com.convx.music.account.SecureSessionStore
import com.convx.music.catalog.CatalogAlbumPage
import com.convx.music.catalog.CatalogAlbumReference
import com.convx.music.catalog.CatalogArtist
import com.convx.music.catalog.CatalogArtistPage
import com.convx.music.catalog.CatalogEntry
import com.convx.music.catalog.CatalogError
import com.convx.music.catalog.CatalogHomePage
import com.convx.music.catalog.CatalogId
import com.convx.music.catalog.CatalogLibraryCollection
import com.convx.music.catalog.CatalogLibraryPage
import com.convx.music.catalog.CatalogPlaylistPage
import com.convx.music.catalog.CatalogResult
import com.convx.music.catalog.CatalogSearchFilter
import com.convx.music.catalog.CatalogSearchPage
import com.convx.music.catalog.CatalogSearchSuggestions
import com.convx.music.catalog.CatalogSection
import com.convx.music.catalog.CatalogTrackPage
import com.convx.music.catalog.MusicCatalogRepository
import com.convx.music.library.MusicLibraryMutationError
import com.convx.music.library.MusicLibraryMutationResult
import com.convx.music.library.MusicLibraryRemoteDataSource
import com.convx.music.library.MusicPlaylistCreationResult
import com.convx.music.library.MusicPlaylistRemoteDataSource
import com.convx.music.playback.AudioStreamResolver
import com.convx.music.playback.PlaybackAudioStream
import com.convx.music.playback.PlaybackRequestTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private fun catalogId(value: Long): CatalogId = CatalogId(NETEASE_PROVIDER, value.toString())

private fun NeteaseSong.toCatalogTrack(): CatalogEntry.Track = CatalogEntry.Track(
    id = catalogId(id),
    title = title,
    artworkUrls = listOfNotNull(coverUrl),
    artists = artists.map { CatalogArtist(catalogId(it.id), it.name) },
    album = album?.let {
        CatalogAlbumReference(catalogId(it.id), it.name, listOfNotNull(it.coverUrl))
    },
    durationMillis = durationMs.takeIf { it > 0 },
    isExplicit = false,
    isVideo = false,
    isPlayable = true,
)

private fun NeteasePlaylist.toCatalogPlaylist(): CatalogEntry.Playlist = CatalogEntry.Playlist(
    id = catalogId(id),
    title = title,
    artworkUrls = listOfNotNull(coverUrl),
    description = description,
    trackCount = trackCount,
    isEditable = isMine,
    author = creatorName?.let { CatalogArtist(creatorId?.let(::catalogId), it) },
)

private fun NeteaseAlbum.toCatalogAlbum(): CatalogEntry.Album = CatalogEntry.Album(
    id = catalogId(id),
    title = title,
    artworkUrls = listOfNotNull(coverUrl),
    artists = artists.map { CatalogArtist(catalogId(it.id), it.name) },
    year = publishYear?.toString(),
    trackCount = trackCount,
)

private fun NeteaseArtist.toCatalogArtist(): CatalogEntry.Artist = CatalogEntry.Artist(
    id = catalogId(id),
    title = name,
    artworkUrls = listOfNotNull(coverUrl),
    subtitle = null,
    description = description,
)

private suspend fun <T> catalogCall(block: suspend () -> T): CatalogResult<T> = try {
    CatalogResult.Success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Exception) {
    CatalogResult.Failure(CatalogError.Unknown)
}

class NeteaseMusicCatalogRepository(
    private val api: NeteaseApi = NeteaseSession.api,
) : MusicCatalogRepository {

    override suspend fun searchSuggestions(
        query: String,
    ): CatalogResult<CatalogSearchSuggestions> = catalogCall {
        CatalogSearchSuggestions(queries = api.searchSuggestions(query))
    }

    override suspend fun home(continuationToken: String?): CatalogResult<CatalogHomePage> =
        catalogCall {
            val sections = mutableListOf<CatalogSection>()
            runCatching { api.dailyRecommendSongs() }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { songs ->
                    sections += CatalogSection(
                        id = "netease-daily",
                        title = "每日推荐",
                        entries = songs.map { it.toCatalogTrack() },
                    )
                }
            val playlists = api.recommendedPlaylists()
            if (playlists.isNotEmpty()) {
                sections += CatalogSection(
                    id = "netease-recommended-playlists",
                    title = "推荐歌单",
                    entries = playlists.map { it.toCatalogPlaylist() },
                )
            }
            CatalogHomePage(sections = sections)
        }

    override suspend fun explore(): CatalogResult<CatalogHomePage> = catalogCall {
        val playlists = api.recommendedPlaylists(limit = 50)
        CatalogHomePage(
            sections = listOf(
                CatalogSection(
                    id = "netease-explore",
                    title = "推荐歌单",
                    entries = playlists.map { it.toCatalogPlaylist() },
                ),
            ),
        )
    }

    override suspend fun charts(continuationToken: String?): CatalogResult<CatalogHomePage> =
        catalogCall {
            val lists = api.toplists()
            CatalogHomePage(
                sections = listOf(
                    CatalogSection(
                        id = "netease-charts",
                        title = "排行榜",
                        entries = lists.map { it.toCatalogPlaylist() },
                    ),
                ),
            )
        }

    override suspend fun browse(
        id: CatalogId,
        params: String?,
    ): CatalogResult<CatalogHomePage> = explore()

    override suspend fun search(
        query: String,
        filter: CatalogSearchFilter,
        continuationToken: String?,
    ): CatalogResult<CatalogSearchPage> = catalogCall {
        val offset = continuationToken?.toIntOrNull() ?: 0
        val pageSize = 30
        val sections = mutableListOf<CatalogSection>()
        when (filter) {
            CatalogSearchFilter.ALL -> {
                val songs = api.searchSongs(query, pageSize, offset)
                if (songs.isNotEmpty()) {
                    sections += CatalogSection(
                        id = "search-songs",
                        title = "歌曲",
                        entries = songs.map { it.toCatalogTrack() },
                    )
                }
                val playlists = api.searchPlaylists(query, pageSize, offset)
                if (playlists.isNotEmpty()) {
                    sections += CatalogSection(
                        id = "search-playlists",
                        title = "歌单",
                        entries = playlists.map { it.toCatalogPlaylist() },
                    )
                }
                val albums = api.searchAlbums(query, pageSize, offset)
                if (albums.isNotEmpty()) {
                    sections += CatalogSection(
                        id = "search-albums",
                        title = "专辑",
                        entries = albums.map { it.toCatalogAlbum() },
                    )
                }
                val artists = api.searchArtists(query, pageSize, offset)
                if (artists.isNotEmpty()) {
                    sections += CatalogSection(
                        id = "search-artists",
                        title = "艺人",
                        entries = artists.map { it.toCatalogArtist() },
                    )
                }
            }
            CatalogSearchFilter.TRACKS -> sections += CatalogSection(
                id = "search-songs",
                title = "歌曲",
                entries = api.searchSongs(query, pageSize, offset).map { it.toCatalogTrack() },
            )
            CatalogSearchFilter.PLAYLISTS -> sections += CatalogSection(
                id = "search-playlists",
                title = "歌单",
                entries = api.searchPlaylists(query, pageSize, offset)
                    .map { it.toCatalogPlaylist() },
            )
            CatalogSearchFilter.ALBUMS -> sections += CatalogSection(
                id = "search-albums",
                title = "专辑",
                entries = api.searchAlbums(query, pageSize, offset).map { it.toCatalogAlbum() },
            )
            CatalogSearchFilter.ARTISTS -> sections += CatalogSection(
                id = "search-artists",
                title = "艺人",
                entries = api.searchArtists(query, pageSize, offset)
                    .map { it.toCatalogArtist() },
            )
        }
        CatalogSearchPage(
            query = query,
            sections = sections.filter { it.entries.isNotEmpty() },
            continuationToken = (offset + pageSize).toString(),
        )
    }

    override suspend fun playlist(id: CatalogId): CatalogResult<CatalogPlaylistPage> {
        val playlistId = id.neteaseIdOrNull()
            ?: return CatalogResult.Failure(CatalogError.NotFound)
        return catalogCall {
            val detail = api.playlistDetail(playlistId)
            CatalogPlaylistPage(
                playlist = detail.playlist.toCatalogPlaylist(),
                tracks = detail.songs.map { it.toCatalogTrack() },
                continuationToken = null,
            )
        }
    }

    override suspend fun playlistContinuation(
        id: CatalogId,
        continuationToken: String,
    ): CatalogResult<CatalogTrackPage> =
        CatalogResult.Success(CatalogTrackPage(tracks = emptyList(), continuationToken = null))

    override suspend fun album(id: CatalogId): CatalogResult<CatalogAlbumPage> {
        val albumId = id.neteaseIdOrNull()
            ?: return CatalogResult.Failure(CatalogError.NotFound)
        return catalogCall {
            val (album, songs) = api.albumDetail(albumId)
            CatalogAlbumPage(
                album = album.toCatalogAlbum(),
                tracks = songs.map { it.toCatalogTrack() },
            )
        }
    }

    override suspend fun artist(id: CatalogId): CatalogResult<CatalogArtistPage> {
        val artistId = id.neteaseIdOrNull()
            ?: return CatalogResult.Failure(CatalogError.NotFound)
        return catalogCall {
            val (artist, songs) = api.artistDetail(artistId)
            CatalogArtistPage(
                artist = artist.toCatalogArtist(),
                sections = listOf(
                    CatalogSection(
                        id = "artist-hot",
                        title = "热门歌曲",
                        entries = songs.map { it.toCatalogTrack() },
                    ),
                ),
            )
        }
    }

    override suspend fun library(
        collection: CatalogLibraryCollection,
        continuationToken: String?,
    ): CatalogResult<CatalogLibraryPage> = catalogCall {
        val account = api.account()
            ?: throw NeteaseException("Not signed in")
        val entries: List<CatalogEntry> = when (collection) {
            CatalogLibraryCollection.LIKED_TRACKS -> {
                val ids = api.likedSongIds(account.userId)
                api.songDetails(ids).map { it.toCatalogTrack() }
            }
            else -> api.userPlaylists(account.userId).map { it.toCatalogPlaylist() }
        }
        CatalogLibraryPage(collection = collection, entries = entries)
    }

    private fun CatalogId.neteaseIdOrNull(): Long? =
        if (providerId == NETEASE_PROVIDER) value.toLongOrNull() else null
}

/**
 * Account repository backed by QR-code sign-in.
 *
 * The persisted session blob is `deviceId\ncookie`. The device id is
 * generated once on first launch and reused forever (risk control).
 * [completeWebSignIn] is repurposed: the sign-in screen passes the QR key
 * as [visitorData] after the user confirms in the NetEase app, or passes a
 * raw cookie directly.
 */
class NeteaseMusicAccountRepository(
    private val sessionStore: SecureSessionStore,
    private val client: NeteaseClient = NeteaseSession.client,
    private val api: NeteaseApi = NeteaseSession.api,
) : MusicAccountRepository {

    private val mutableState =
        MutableStateFlow<MusicAccountState>(MusicAccountState.SignedOut)
    override val state: StateFlow<MusicAccountState> = mutableState

    override suspend fun restore(): MusicAccountResult<Unit> {
        val stored = runCatching { sessionStore.read() }.getOrNull()
        if (stored.isNullOrBlank()) {
            ensureDeviceId()
            persist()
            return MusicAccountResult.Success(Unit)
        }
        val deviceId = stored.substringBefore('\n').takeIf { it.isNotBlank() }
        val cookie = stored.substringAfter('\n', missingDelimiterValue = "")
            .takeIf { it.isNotBlank() }
        client.deviceId = deviceId ?: NeteaseCrypto.randomHex(16)
        client.cookie = cookie
        refreshAccountState()
        return MusicAccountResult.Success(Unit)
    }

    override suspend fun completeWebSignIn(
        cookie: String,
        visitorData: String,
        pageDataSyncId: String?,
    ): MusicAccountResult<MusicSignInResult> {
        ensureDeviceId()
        if (cookie.isNotBlank()) {
            client.cookie = cookie
        }
        val account = runCatching { api.account() }.getOrNull()
            ?: return MusicAccountResult.Failure(MusicAccountError.InvalidCredentials)
        persist()
        val musicAccount = account.toMusicAccount()
        mutableState.value = MusicAccountState.SignedIn(musicAccount)
        return MusicAccountResult.Success(MusicSignInResult.Authenticated(musicAccount))
    }

    override suspend fun selectChannel(
        dataSyncId: String,
    ): MusicAccountResult<MusicAccount> {
        val account = runCatching { api.account() }.getOrNull()
            ?: return MusicAccountResult.Failure(MusicAccountError.Unauthorized)
        val musicAccount = account.toMusicAccount()
        mutableState.value = MusicAccountState.SignedIn(musicAccount)
        return MusicAccountResult.Success(musicAccount)
    }

    override suspend fun cancelSignIn() = Unit

    override suspend fun signOut(): MusicAccountResult<Unit> {
        runCatching { api.logout() }
        client.cookie = null
        persist()
        mutableState.value = MusicAccountState.SignedOut
        return MusicAccountResult.Success(Unit)
    }

    /** Start QR sign-in: returns the URL to render as a QR code. */
    suspend fun beginQrSignIn(): Result<Pair<String, String>> = runCatching {
        ensureDeviceId()
        val key = api.qrLoginKey()
        key to api.qrLoginUrl(key)
    }

    /** Poll QR sign-in once; on success the session is persisted. */
    suspend fun pollQrSignIn(key: String): QrLoginStatus {
        val status = api.qrLoginCheck(key)
        if (status == QrLoginStatus.SUCCESS) {
            persist()
            refreshAccountState()
        }
        return status
    }

    private suspend fun refreshAccountState() {
        val account = runCatching { api.account() }.getOrNull()
        mutableState.value = if (account != null) {
            MusicAccountState.SignedIn(account.toMusicAccount())
        } else {
            MusicAccountState.SignedOut
        }
    }

    private fun ensureDeviceId() {
        if (client.deviceId.isNullOrBlank()) {
            client.deviceId = NeteaseCrypto.randomHex(16)
        }
    }

    private suspend fun persist() {
        val blob = "${client.deviceId.orEmpty()}\n${client.cookie.orEmpty()}"
        runCatching { sessionStore.write(blob) }
    }

    private fun NeteaseAccount.toMusicAccount(): MusicAccount = MusicAccount(
        dataSyncId = userId.toString(),
        name = nickname,
        thumbnailUrl = avatarUrl,
    )
}

class NeteaseMusicLibraryDataSource(
    private val api: NeteaseApi = NeteaseSession.api,
) : MusicLibraryRemoteDataSource {
    override suspend fun setSongSaved(
        songId: String,
        isSaved: Boolean,
    ): MusicLibraryMutationResult {
        val id = songId.toLongOrNull()
            ?: return MusicLibraryMutationResult.Failure(MusicLibraryMutationError.REJECTED)
        val ok = runCatching { api.likeSong(id, isSaved) }.getOrDefault(false)
        return if (ok) {
            MusicLibraryMutationResult.Success
        } else {
            MusicLibraryMutationResult.Failure(MusicLibraryMutationError.REJECTED)
        }
    }
}

class NeteaseMusicPlaylistDataSource(
    private val api: NeteaseApi = NeteaseSession.api,
) : MusicPlaylistRemoteDataSource {
    override suspend fun addSongToPlaylist(
        playlistId: String,
        songId: String,
    ): MusicLibraryMutationResult {
        val pid = playlistId.toLongOrNull()
        val sid = songId.toLongOrNull()
        if (pid == null || sid == null) {
            return MusicLibraryMutationResult.Failure(MusicLibraryMutationError.REJECTED)
        }
        val ok = runCatching { api.addSongToPlaylist(pid, sid) }.getOrDefault(false)
        return if (ok) {
            MusicLibraryMutationResult.Success
        } else {
            MusicLibraryMutationResult.Failure(MusicLibraryMutationError.REJECTED)
        }
    }

    override suspend fun createPlaylist(title: String): MusicPlaylistCreationResult {
        val id = runCatching { api.createPlaylist(title) }.getOrNull()
            ?: return MusicPlaylistCreationResult.Failure(MusicLibraryMutationError.REJECTED)
        return MusicPlaylistCreationResult.Success(id.toString())
    }
}

class NeteaseAudioStreamResolver(
    private val api: NeteaseApi = NeteaseSession.api,
) : AudioStreamResolver {
    override suspend fun resolve(
        track: PlaybackRequestTrack,
    ): Result<PlaybackAudioStream> = runCatching {
        val songId = track.id.toLongOrNull()
            ?: throw NeteaseException("Not a NetEase track id: ${track.id}")
        val stream = api.songStream(songId)
            ?: throw NeteaseException("No playable stream for song $songId")
        PlaybackAudioStream(
            url = stream.url,
            mimeType = when (stream.type.lowercase()) {
                "flac" -> "audio/flac"
                "m4a", "aac" -> "audio/mp4"
                else -> "audio/mpeg"
            },
            durationMs = stream.durationMs ?: track.durationMs,
            bitrate = stream.bitrate,
        )
    }
}
