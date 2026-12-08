package com.dwixlabs.remotecontroller.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        DeviceEntity::class,
        PairingSessionEntity::class,
        ConnectionHistoryEntity::class,
        CommandEntity::class,
        DeviceNotificationEntity::class,
        LocationPointEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class DwixDatabase : RoomDatabase() {
    abstract fun deviceDao(): DeviceDao
    abstract fun pairingSessionDao(): PairingSessionDao
    abstract fun commandDao(): CommandDao
    abstract fun notificationDao(): NotificationDao
    abstract fun locationDao(): LocationDao
}
