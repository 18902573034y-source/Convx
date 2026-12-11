package com.music.innertube

import com.convx.music.playback.AudioStreamResolver
import com.convx.netease.neteaseDataModule
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * Legacy entry point kept for existing call sites; all bindings now resolve
 * to the NetEase implementations. The web PoToken provider is unused.
 */
fun innertubeDataModule(
    webPoTokenProvider: InnertubeWebPoTokenProvider = NoOpInnertubeWebPoTokenProvider,
    streamResolverDecorator: (AudioStreamResolver) -> AudioStreamResolver = { it },
): Module = module {
    includes(neteaseDataModule(streamResolverDecorator))
    single<InnertubeRepository> { YouTube }
    single<InnertubeWebPoTokenProvider> { webPoTokenProvider }
}
