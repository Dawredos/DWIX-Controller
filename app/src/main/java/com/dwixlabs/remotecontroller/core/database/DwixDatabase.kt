package com.dwixlabs.remotecontroller.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        DeviceEntity::class,
        ConnectionHistoryEntity::class,
        CommandEntity::class,
        DeviceNotificationEntity::class,
        LocationPointEntity::class,
        RemoteMediaEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class DwixDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun commandDao(): CommandDao
    abstract fun notificationDao(): NotificationDao
    abstract fun locationDao(): LocationDao
    abstract fun remoteMediaDao(): RemoteMediaDao
}
