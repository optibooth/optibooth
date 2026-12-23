package de.optibooth.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import de.optibooth.camera.CameraProvider
import de.optibooth.camera.DemoCameraProvider
import de.optibooth.core.DispatcherProvider
import javax.inject.Singleton

/** Debug builds only: adds the image-folder camera ([DemoCameraProvider]) to the camera list. */
@Module
@InstallIn(SingletonComponent::class)
object DemoCameraModule {
    @Provides
    @IntoSet
    @Singleton
    fun provideDemoCameraProvider(
        @ApplicationContext context: Context,
        dispatchers: DispatcherProvider
    ): CameraProvider = DemoCameraProvider(context, dispatchers)
}
