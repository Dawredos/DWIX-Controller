package com.dwixlabs.remotecontroller.di

import android.content.Context
import androidx.room.Room
import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.database.DwixDatabase
import com.dwixlabs.remotecontroller.core.database.LocationDao
import com.dwixlabs.remotecontroller.core.database.NotificationDao
import com.dwixlabs.remotecontroller.core.database.RemoteMediaDao
import com.dwixlabs.remotecontroller.data.repository.AuthRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.CommandRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.DeviceRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.LocationRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.NotificationRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.PreferencesRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.RemoteMediaRepositoryImpl
import com.dwixlabs.remotecontroller.data.repository.RemoteSessionRepositoryImpl
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.LocationRepository
import com.dwixlabs.remotecontroller.domain.repository.NotificationRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteMediaRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteSessionRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()

    @Provides
    @Singleton
    fun provideDwixDatabase(@ApplicationContext context: Context): DwixDatabase =
        Room.databaseBuilder(
            context,
            DwixDatabase::class.java,
            "dwix_remote_controller.db",
        )
            // Database hanya cache dari relay; aman dibuat ulang saat skema berubah.
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideDeviceDao(db: DwixDatabase): DeviceDao = db.deviceDao()

    @Provides
    fun provideCommandDao(db: DwixDatabase): CommandDao = db.commandDao()

    @Provides
    fun provideNotificationDao(db: DwixDatabase): NotificationDao = db.notificationDao()

    @Provides
    fun provideLocationDao(db: DwixDatabase): LocationDao = db.locationDao()

    @Provides
    fun provideRemoteMediaDao(db: DwixDatabase): RemoteMediaDao = db.remoteMediaDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindAuthRepository(impl: AuthRepositoryImpl): AuthRepository

    @Binds
    @Singleton
    abstract fun bindDeviceRepository(impl: DeviceRepositoryImpl): DeviceRepository

    @Binds
    @Singleton
    abstract fun bindCommandRepository(impl: CommandRepositoryImpl): CommandRepository

    @Binds
    @Singleton
    abstract fun bindNotificationRepository(impl: NotificationRepositoryImpl): NotificationRepository

    @Binds
    @Singleton
    abstract fun bindLocationRepository(impl: LocationRepositoryImpl): LocationRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(impl: PreferencesRepositoryImpl): PreferencesRepository

    @Binds
    @Singleton
    abstract fun bindRemoteMediaRepository(impl: RemoteMediaRepositoryImpl): RemoteMediaRepository

    @Binds
    @Singleton
    abstract fun bindRemoteSessionRepository(impl: RemoteSessionRepositoryImpl): RemoteSessionRepository
}
