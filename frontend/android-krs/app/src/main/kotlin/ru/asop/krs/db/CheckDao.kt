package ru.asop.krs.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CheckEntity)

    @Query("SELECT * FROM checks WHERE synced = 0 ORDER BY checkedAt DESC")
    suspend fun getPending(): List<CheckEntity>

    @Query("SELECT * FROM checks ORDER BY checkedAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<CheckEntity>>

    @Query("UPDATE checks SET synced = 1 WHERE id = :id")
    suspend fun markSynced(id: String)
}

@Dao
interface TripSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TripSnapshotEntity)

    @Query("SELECT * FROM trip_snapshots WHERE tripId = :tripId LIMIT 1")
    suspend fun get(tripId: String): TripSnapshotEntity?

    @Query("DELETE FROM trip_snapshots WHERE tripId = :tripId")
    suspend fun delete(tripId: String)
}
