package ru.asop.krs.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "checks")
data class CheckEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val tripId: String,
    val cardId: String?,
    val uid: String?,
    val maskedPan: String?,
    val paymentType: String,
    val result: String,
    val amount: Double?,
    val benefitId: String?,
    val checkedAt: Long,
    val latitude: Double?,
    val longitude: Double?,
    val synced: Boolean = false
)

@Entity(tableName = "trip_snapshots")
data class TripSnapshotEntity(
    @PrimaryKey val tripId: String,
    val payloadJson: String,
    val receivedAt: Long
)
