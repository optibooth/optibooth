package de.optibooth.di

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.net.wifi.WifiManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import de.optibooth.audio.AndroidSoundFeedbackPlayer
import de.optibooth.audio.SoundFeedback
import de.optibooth.camera.CameraController
import de.optibooth.camera.CameraProvider
import de.optibooth.camera.CameraRepository
import de.optibooth.camera.DeviceAvailabilityMonitor
import de.optibooth.render.frame.FramePreviewStore
import de.optibooth.camera.OnboardCameraProvider
import de.optibooth.render.OverlayRenderer
import de.optibooth.camera.UsbCameraProvider
import de.optibooth.settings.SettingsRepository
import de.optibooth.settings.SettingsStore
import de.optibooth.settings.optiboothDataStore
import de.optibooth.share.AppHotspotController
import de.optibooth.share.ConnectivityLanNetworkMonitor
import de.optibooth.share.GuestHotspot
import de.optibooth.share.GuestLabels
import de.optibooth.share.LanNetworkMonitor
import de.optibooth.share.LocalNameResponder
import de.optibooth.share.LocalPhotoServer
import de.optibooth.share.ShareKeyStore
import de.optibooth.share.WebAssets
import de.optibooth.collage.CollageService
import de.optibooth.storage.PhotoLibrary
import de.optibooth.storage.PhotoStorage
import java.io.File
import javax.inject.Singleton
import de.optibooth.core.Clock
import de.optibooth.core.DefaultDispatcherProvider
import de.optibooth.core.DispatcherProvider
import de.optibooth.share.PhotoServerFactory

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = DefaultDispatcherProvider

    @Provides
    fun provideClock(): Clock = Clock.System

    @Provides
    @Singleton
    fun provideSettingsRepository(@ApplicationContext context: Context): SettingsRepository =
        SettingsStore(context.optiboothDataStore)

    @Provides
    @Singleton
    fun provideOverlayRenderer(@ApplicationContext context: Context): OverlayRenderer =
        OverlayRenderer(context)

    @Provides
    @Singleton
    fun provideFramePreviewStore(overlayRenderer: OverlayRenderer): FramePreviewStore =
        overlayRenderer

    @Provides
    @IntoSet
    @Singleton
    fun provideUsbCameraProvider(@ApplicationContext context: Context): CameraProvider =
        UsbCameraProvider(context)

    @Provides
    @IntoSet
    @Singleton
    fun provideFrontOnboardCameraProvider(@ApplicationContext context: Context): CameraProvider =
        OnboardCameraProvider(context, CameraCharacteristics.LENS_FACING_FRONT)

    @Provides
    @IntoSet
    @Singleton
    fun provideBackOnboardCameraProvider(@ApplicationContext context: Context): CameraProvider =
        OnboardCameraProvider(context, CameraCharacteristics.LENS_FACING_BACK)

    /** Single owner of the photos directory and all derived copies. */
    @Provides
    @Singleton
    fun providePhotoStorage(@ApplicationContext context: Context): PhotoStorage = PhotoStorage(context)

    /** USB camera first: default fallback order. */
    @Provides
    @Singleton
    fun provideOrderedCameraProviders(providers: Set<@JvmSuppressWildcards CameraProvider>): List<CameraProvider> =
        // Set multibindings have no defined order: the explicit priority decides (first = fallback).
        providers.sortedWith(compareBy({ it.info.priority }, { it.info.id }))

    @Provides
    @Singleton
    fun provideDeviceAvailabilityMonitor(
        @ApplicationContext context: Context,
        providers: List<@JvmSuppressWildcards CameraProvider>
    ): DeviceAvailabilityMonitor = DeviceAvailabilityMonitor(context, providers)

    @Provides
    @Singleton
    fun provideCameraRepository(
        @ApplicationContext context: Context,
        providers: List<@JvmSuppressWildcards CameraProvider>,
        storage: PhotoStorage,
        deviceAvailability: DeviceAvailabilityMonitor,
        overlayRenderer: OverlayRenderer,
        dispatchers: DispatcherProvider
    ): CameraRepository = CameraRepository(
        context = context,
        providers = providers,
        storage = storage,
        overlayRenderer = overlayRenderer,
        dispatchers = dispatchers,
        liveViewWatchdog = true,
        deviceAvailability = deviceAvailability
    )

    // One CameraRepository behind the three focused interfaces; consumers ask only for theirs.
    @Provides
    fun provideCameraController(repository: CameraRepository): CameraController = repository

    @Provides
    fun providePhotoLibrary(repository: CameraRepository): PhotoLibrary = repository

    @Provides
    fun provideCollageService(repository: CameraRepository): CollageService = repository

    @Provides
    @Singleton
    fun provideEventProfiles(@ApplicationContext context: Context): de.optibooth.settings.EventProfileRepository =
        de.optibooth.settings.EventProfileStore(context)

    @Provides
    fun provideDiagnostics(@ApplicationContext context: Context): de.optibooth.diagnostics.Diagnostics =
        de.optibooth.diagnostics.CrashLogDiagnostics(context)

    @Provides
    fun provideDocumentIo(@ApplicationContext context: Context): de.optibooth.settings.DocumentIo =
        de.optibooth.settings.ContentResolverDocumentIo(context)

    @Provides
    @Singleton
    fun provideGuestHotspot(@ApplicationContext context: Context): GuestHotspot = AppHotspotController(context)

    @Provides
    fun provideLanNetworkMonitor(@ApplicationContext context: Context): LanNetworkMonitor =
        ConnectivityLanNetworkMonitor(context)

    @Provides
    fun provideSoundFeedback(): SoundFeedback = AndroidSoundFeedbackPlayer()

    @Provides
    @Singleton
    fun provideLocalPhotoServer(
        @ApplicationContext context: Context,
        storage: PhotoStorage,
        overlayRenderer: OverlayRenderer
    ): LocalPhotoServer = LocalPhotoServer(
        photosDir = storage::photosDir,
        singlesDir = storage.sources::sourcesDir,
        isSingleListed = storage.sources::isInUse,
        thumbCacheDir = storage.shareThumbsDir,
        overlayRenderer = overlayRenderer,
        webAssets = WebAssets.fromAssetManager(context.assets),
        photoSetsFile = File(context.noBackupFilesDir, "photo_sets.json"),
        keyStore = ShareKeyStore(File(context.noBackupFilesDir, "share_keys.json")),
        guestLabel = GuestLabels(context)::get,
        boothName = LocalNameResponder {
            context.getSystemService(WifiManager::class.java)?.createMulticastLock("booth-name")?.let { lock ->
                lock.setReferenceCounted(false)
                lock.acquire()
                AutoCloseable { lock.release() }
            }
        }
    )

    @Provides
    @Singleton
    fun providePhotoServerFactory(server: LocalPhotoServer): PhotoServerFactory =
        PhotoServerFactory { onFramesUpdated, getActiveFrameId ->
            server.registerCallbacks(onFramesUpdated, getActiveFrameId)
            server
        }
}
