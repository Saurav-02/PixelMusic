package com.saurav.pixelmusic.di

import com.saurav.pixelmusic.edition.EditionHooks
import com.saurav.pixelmusic.edition.EditionUiBridge
import com.saurav.pixelmusic.edition.OfflineEditionHooks
import com.saurav.pixelmusic.edition.OfflineEditionUiBridge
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
    abstract fun bindEditionHooks(impl: OfflineEditionHooks): EditionHooks

    @Binds
    @Singleton
    abstract fun bindEditionUiBridge(impl: OfflineEditionUiBridge): EditionUiBridge
}
