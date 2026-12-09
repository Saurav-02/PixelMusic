package com.saurav.pixelmusic.di

import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.edition.EditionUiBridge
import com.saurav.pixelmusic.edition.YtmEditionHooks
import com.saurav.pixelmusic.edition.YtmEditionUiBridge
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class EditionModule {
    @Binds
    @Singleton
    abstract fun bindEditionHooks(impl: YtmEditionHooks): EditionHooks

    @Binds
    @Singleton
    abstract fun bindEditionUiBridge(impl: YtmEditionUiBridge): EditionUiBridge
}
