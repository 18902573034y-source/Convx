package com.convx.netease

import com.convx.music.account.MusicAccountRepository
import com.convx.music.account.SecureSessionStore
import com.convx.music.catalog.MusicCatalogRepository
import com.convx.music.library.MusicLibraryRemoteDataSource
import com.convx.music.library.MusicPlaylistRemoteDataSource
import com.convx.music.playback.AudioStreamResolver
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

/**
 * NetEase replacements for the InnerTube data bindings. The host app must
 * also provide a [SecureSessionStore] binding for session persistence.
 */
fun neteaseDataModule(
    streamResolverDecorator: (AudioStreamResolver) -> AudioStreamResolver = { it },
) = module {
    single { NeteaseSession.client }
    single { NeteaseSession.api }
    singleOf(::NeteaseAudioStreamResolver)
    single<AudioStreamResolver> { streamResolverDecorator(get<NeteaseAudioStreamResolver>()) }
    singleOf(::NeteaseMusicCatalogRepository) { bind<MusicCatalogRepository>() }
    singleOf(::NeteaseMusicLibraryDataSource) { bind<MusicLibraryRemoteDataSource>() }
    singleOf(::NeteaseMusicPlaylistDataSource) { bind<MusicPlaylistRemoteDataSource>() }
    singleOf(::NeteaseMusicAccountRepository) { bind<MusicAccountRepository>() }
}
