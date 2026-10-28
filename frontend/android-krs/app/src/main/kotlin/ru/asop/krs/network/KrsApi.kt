package ru.asop.krs.network

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import ru.asop.krs.data.AuditTask
import java.util.UUID

interface KrsApi {

    @GET("/api/v1/public/audit/tasks")
    suspend fun listMyTasks(
        @Query("status") status: String? = null
    ): Response<List<AuditTask>>

    @POST("/api/v1/public/audit/inspections")
    suspend fun uploadInspection(@Body request: InspectionRequest): Response<InspectionResponse>
}

data class InspectionRequest(
    val taskIds: List<UUID>,
    val controllerUserId: UUID,
    val pathId: UUID?,
    val pathName: String?,
    val passengersChecked: Int,
    val passengersPaid: Int,
    val passengersCompensated: Int,
    val passengersUnpaid: Int,
    val finesCount: Int,
    val totalAmount: Double,
    val details: List<PassengerCheckDetail>
)

data class PassengerCheckDetail(
    val cardId: UUID?,
    val uid: String?,
    val maskedPan: String?,
    val paymentType: String,
    val result: String,
    val amount: Double?,
    val benefitId: UUID?,
    val checkedAt: Long,
    val latitude: Double?,
    val longitude: Double?
)

data class InspectionResponse(
    val id: UUID,
    val taskIds: List<UUID>,
    val controllerUserId: UUID,
    val status: String
)
