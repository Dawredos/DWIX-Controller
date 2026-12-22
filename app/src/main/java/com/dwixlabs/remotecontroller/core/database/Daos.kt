package com.dwixlabs.remotecontroller.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices WHERE ownerUid = :ownerUid ORDER BY pairedAt DESC")
    fun observeDevices(ownerUid: String): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices WHERE deviceId = :deviceId LIMIT 1")
    fun observeDevice(deviceId: String): Flow<DeviceEntity?>

    @Query("SELECT * FROM devices WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getDevice(deviceId: String): DeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: DeviceEntity)

    @Query("UPDATE devices SET customName = :customName WHERE deviceId = :deviceId")
    suspend fun updateCustomName(deviceId: String, customName: String)

    @Query("UPDATE devices SET authorizationState = :state, isOnline = 0 WHERE deviceId = :deviceId")
    suspend fun updateAuthorizationState(deviceId: String, state: String)

    @Query("UPDATE devices SET isOnline = 0 WHERE isOnline = 1")
    suspend fun markAllOffline()

    @Query("UPDATE devices SET isOnline = 0 WHERE deviceId = :deviceId")
    suspend fun markOffline(deviceId: String)

    @Query("DELETE FROM devices WHERE deviceId = :deviceId")
    suspend fun deleteDevice(deviceId: String)

    @Query("SELECT * FROM connection_history WHERE deviceId = :deviceId ORDER BY timestamp DESC")
    fun observeConnectionHistory(deviceId: String): Flow<List<ConnectionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConnectionEvent(entry: ConnectionHistoryEntity)

    @Query("DELETE FROM connection_history WHERE deviceId = :deviceId")
    suspend fun deleteConnectionHistory(deviceId: String)
}

@Dao
interface CommandDao {
    @Query("SELECT * FROM commands ORDER BY createdAt DESC")
    fun observeAllCommands(): Flow<List<CommandEntity>>

    @Query("SELECT * FROM commands WHERE targetDeviceId = :deviceId ORDER BY createdAt DESC")
    fun observeDeviceCommands(deviceId: String): Flow<List<CommandEntity>>

    @Query("SELECT * FROM commands WHERE commandId = :commandId LIMIT 1")
    suspend fun getCommand(commandId: String): CommandEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCommand(command: CommandEntity)

    @Query("UPDATE commands SET status = :status, updatedAt = :updatedAt WHERE commandId = :commandId")
    suspend fun updateStatus(commandId: String, status: String, updatedAt: Long)

    @Query("UPDATE commands SET status = 'EXPIRED', updatedAt = :nowMillis WHERE status IN ('PENDING', 'DELIVERED', 'ACCEPTED', 'EXECUTING') AND expiresAt <= :nowMillis")
    suspend fun markExpiredCommands(nowMillis: Long)

    @Query("DELETE FROM commands WHERE status IN ('COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED') AND updatedAt < :cutoffMillis")
    suspend fun pruneOldTerminalCommands(cutoffMillis: Long)
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM device_notifications ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<DeviceNotificationEntity>>

    @Query("SELECT * FROM device_notifications WHERE deviceId = :deviceId ORDER BY postedAt DESC")
    fun observeByDevice(deviceId: String): Flow<List<DeviceNotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(notifications: List<DeviceNotificationEntity>)

    @Query("UPDATE device_notifications SET isRead = 1 WHERE notificationId = :notificationId")
    suspend fun markAsRead(notificationId: String)

    @Query("UPDATE device_notifications SET isRead = 1 WHERE (:deviceId IS NULL OR deviceId = :deviceId)")
    suspend fun markAllAsRead(deviceId: String?)
}

@Dao
interface LocationDao {
    @Query("SELECT * FROM device_locations WHERE deviceId = :deviceId ORDER BY recordedAt DESC LIMIT 1")
    fun observeLatest(deviceId: String): Flow<LocationPointEntity?>

    @Query("SELECT * FROM device_locations WHERE deviceId = :deviceId ORDER BY recordedAt DESC")
    fun observeHistory(deviceId: String): Flow<List<LocationPointEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(locations: List<LocationPointEntity>)
}

@Dao
interface RemoteMediaDao {
    @Query("SELECT * FROM remote_media WHERE deviceId = :deviceId ORDER BY dateTakenMillis DESC")
    fun observeForDevice(deviceId: String): Flow<List<RemoteMediaEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: RemoteMediaEntity)

    /** Jalur thumbnail milik item yang melewati batas [keep] terbaru; dihapus sebelum barisnya dipangkas. */
    @Query(
        "SELECT thumbnailPath FROM remote_media WHERE deviceId = :deviceId AND bucketId = :bucketId AND thumbnailPath IS NOT NULL AND mediaKey NOT IN " +
            "(SELECT mediaKey FROM remote_media WHERE deviceId = :deviceId AND bucketId = :bucketId ORDER BY dateTakenMillis DESC LIMIT :keep)",
    )
    suspend fun overflowThumbnailPaths(deviceId: String, bucketId: String, keep: Int): List<String>

    /** Pangkas per album, bukan per perangkat, agar album besar tidak menggeser album lain. */
    @Query(
        "DELETE FROM remote_media WHERE deviceId = :deviceId AND bucketId = :bucketId AND mediaKey NOT IN " +
            "(SELECT mediaKey FROM remote_media WHERE deviceId = :deviceId AND bucketId = :bucketId ORDER BY dateTakenMillis DESC LIMIT :keep)",
    )
    suspend fun trim(deviceId: String, bucketId: String, keep: Int)
}
