package ru.asop.carrier.service

import org.springframework.data.r2dbc.core.R2dbcEntityTemplate
import org.springframework.data.relational.core.query.Criteria
import org.springframework.data.relational.core.query.Query
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.stereotype.Service
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.carrier.dto.request.ContractCreateRequest
import ru.asop.api.carrier.dto.request.ContractUpdateRequest
import ru.asop.api.carrier.dto.response.ContractResponse
import ru.asop.carrier.model.ContractEntity
import ru.asop.carrier.repository.ContractRepository
import ru.asop.common.util.UuidUtils
import java.time.Instant
import java.util.UUID

@Service
class ContractService(
    private val template: R2dbcEntityTemplate,
    private val repository: ContractRepository,
    private val db: DatabaseClient
) {

    fun create(request: ContractCreateRequest): Mono<ContractResponse> {
        // CONTRACTOR_TYPE — с кем заключён договор перевозчика:
        //  ORGANIZER (перевозочный) / BANK (эквайринг, на него вешаются TID) → carrierId обязателен;
        //  CARDS_DISTRIBUTOR → cardsDistributorId обязателен;
        //  KRS → auditServiceId обязателен.
        val type = request.contractorType
            ?: return Mono.error(IllegalArgumentException("contractorType is required (ORGANIZER | BANK | CARDS_DISTRIBUTOR | KRS)"))
        when (type) {
            "ORGANIZER", "BANK" -> {
                if (request.carrierId == null) {
                    return Mono.error(IllegalArgumentException("carrierId is required for contractorType=$type"))
                }
                if (request.cardsDistributorId != null || request.auditServiceId != null) {
                    return Mono.error(IllegalArgumentException("cardsDistributorId and auditServiceId must be null for contractorType=$type"))
                }
            }
            "CARDS_DISTRIBUTOR" -> {
                if (request.cardsDistributorId == null) {
                    return Mono.error(IllegalArgumentException("cardsDistributorId is required for contractorType=CARDS_DISTRIBUTOR"))
                }
                if (request.carrierId != null || request.auditServiceId != null) {
                    return Mono.error(IllegalArgumentException("carrierId and auditServiceId must be null for contractorType=CARDS_DISTRIBUTOR"))
                }
            }
            "KRS" -> {
                if (request.auditServiceId == null) {
                    return Mono.error(IllegalArgumentException("auditServiceId is required for contractorType=KRS"))
                }
                if (request.carrierId != null || request.cardsDistributorId != null) {
                    return Mono.error(IllegalArgumentException("carrierId and cardsDistributorId must be null for contractorType=KRS"))
                }
            }
            else -> return Mono.error(IllegalArgumentException("Unknown contractorType='$type' (expected ORGANIZER | BANK | CARDS_DISTRIBUTOR | KRS)"))
        }
        val now = Instant.now()
        val entity = ContractEntity(
            contractId = UuidUtils.newId(),
            contractorType = request.contractorType,
            carrierId = request.carrierId,
            cardsDistributorId = request.cardsDistributorId,
            auditServiceId = request.auditServiceId,
            contractNumber = request.contractNumber,
            startDate = request.startDate,
            endDate = request.endDate,
            status = request.status,
            commissionPercent = request.commissionPercent,
            attributes = request.attributes,
            createdAt = now,
            updatedAt = now
        )
        return template.insert(entity).map { it.toResponse() }
    }

    fun update(id: UUID, request: ContractUpdateRequest): Mono<ContractResponse> {
        return repository.findById(id)
            .flatMap { existing ->
                val requestedType = request.contractorType ?: existing.contractorType
                val newCarrierId = if (request.clearCarrierId) null else (request.carrierId ?: existing.carrierId)
                val newDistributorId = if (request.clearCardsDistributorId) null else (request.cardsDistributorId ?: existing.cardsDistributorId)
                val newAuditServiceId = if (request.clearAuditServiceId) null else (request.auditServiceId ?: existing.auditServiceId)

                val nonNullLinks = listOfNotNull(newCarrierId, newDistributorId, newAuditServiceId)
                if (nonNullLinks.size > 1) {
                    return@flatMap Mono.error<ContractResponse>(IllegalArgumentException("Only one of carrierId, cardsDistributorId or auditServiceId can be set, not several"))
                }

                when (requestedType) {
                    "ORGANIZER", "BANK" -> if (newCarrierId == null) {
                        return@flatMap Mono.error<ContractResponse>(IllegalArgumentException("carrierId is required for contractorType=$requestedType"))
                    }
                    "CARDS_DISTRIBUTOR" -> if (newDistributorId == null) {
                        return@flatMap Mono.error<ContractResponse>(IllegalArgumentException("cardsDistributorId is required for contractorType=CARDS_DISTRIBUTOR"))
                    }
                    "KRS" -> if (newAuditServiceId == null) {
                        return@flatMap Mono.error<ContractResponse>(IllegalArgumentException("auditServiceId is required for contractorType=KRS"))
                    }
                }

                val updated = existing.copy(
                    contractorType = requestedType,
                    carrierId = newCarrierId,
                    cardsDistributorId = newDistributorId,
                    auditServiceId = newAuditServiceId,
                    contractNumber = request.contractNumber ?: existing.contractNumber,
                    startDate = request.startDate ?: existing.startDate,
                    endDate = request.endDate ?: existing.endDate,
                    status = request.status ?: existing.status,
                    commissionPercent = request.commissionPercent ?: existing.commissionPercent,
                    attributes = request.attributes ?: existing.attributes,
                    updatedAt = Instant.now()
                )
                repository.save(updated).map { it.toResponse() }
            }
            .switchIfEmpty(Mono.error(IllegalArgumentException("Contract not found: $id")))
    }

    fun findAll(
        carrierId: UUID? = null,
        cardsDistributorId: UUID? = null,
        auditServiceId: UUID? = null,
        contractorType: String? = null,
        regionId: UUID? = null
    ): Flux<ContractResponse> {
        // Глобальный фильтр web-admin: договор перевозчика / дистрибьютора карт / КРС.
        if (regionId != null) {
            return findAllWithRegion(carrierId, cardsDistributorId, auditServiceId, contractorType, regionId)
        }
        if (carrierId == null && cardsDistributorId == null && auditServiceId == null && contractorType == null) {
            return repository.findAll().map { it.toResponse() }
        }
        var criteria = Criteria.empty()
        if (carrierId != null) criteria = criteria.and(Criteria.where("carrier_id").`is`(carrierId))
        if (cardsDistributorId != null) criteria = criteria.and(Criteria.where("cards_distributor_id").`is`(cardsDistributorId))
        if (auditServiceId != null) criteria = criteria.and(Criteria.where("audit_service_id").`is`(auditServiceId))
        if (contractorType != null) criteria = criteria.and(Criteria.where("contractor_type").`is`(contractorType))
        return template.select(ContractEntity::class.java)
            .matching(Query.query(criteria))
            .all()
            .map { it.toResponse() }
    }

    private fun findAllWithRegion(
        carrierId: UUID?,
        cardsDistributorId: UUID?,
        auditServiceId: UUID?,
        contractorType: String?,
        regionId: UUID
    ): Flux<ContractResponse> {
        val conditions = mutableListOf<String>()
        val params = mutableMapOf<String, Any>("regionId" to regionId)
        if (carrierId != null) { conditions.add("c.carrier_id = :carrierId"); params["carrierId"] = carrierId }
        if (cardsDistributorId != null) { conditions.add("c.cards_distributor_id = :cardsDistributorId"); params["cardsDistributorId"] = cardsDistributorId }
        if (auditServiceId != null) { conditions.add("c.audit_service_id = :auditServiceId"); params["auditServiceId"] = auditServiceId }
        if (contractorType != null) { conditions.add("c.contractor_type = :contractorType"); params["contractorType"] = contractorType }
        conditions.add(
            """
            (
              (c.carrier_id IS NOT NULL AND EXISTS (
                  SELECT 1 FROM ASOP_CARRIERS cr WHERE cr.carrier_id = c.carrier_id AND cr.region_id = :regionId
              ))
              OR (c.cards_distributor_id IS NOT NULL AND EXISTS (
                  SELECT 1 FROM ASOP_CARDS_DISTRIBUTORS d WHERE d.cards_distributor_id = c.cards_distributor_id AND d.region_id = :regionId
              ))
              OR (c.audit_service_id IS NOT NULL AND EXISTS (
                  SELECT 1 FROM ASOP_AUDIT_SERVICES s WHERE s.audit_service_id = c.audit_service_id
                    AND (
                      (s.issuer_type = 'CARRIER' AND EXISTS (
                          SELECT 1 FROM ASOP_CARRIERS cr WHERE cr.carrier_id = s.carrier_id AND cr.region_id = :regionId
                      ))
                      OR (s.issuer_type = 'ORGANIZER' AND EXISTS (
                          SELECT 1 FROM ASOP_ORGANIZER_TERRITORIES ot
                          JOIN ASOP_TERRITORIES t ON ot.territory_id = t.territory_id
                          WHERE ot.organizer_id = s.organizer_id AND t.region_id = :regionId
                      ))
                    )
              ))
            )
            """.trimIndent()
        )
        val where = conditions.joinToString(" AND ")
        val sql = """
            SELECT c.contract_id, c.contractor_type, c.carrier_id, c.cards_distributor_id, c.audit_service_id,
                   c.contract_number, c.start_date, c.end_date, c.status, c.commission_percent, c.attributes,
                   c.created_at, c.updated_at, c.deleted_at, c.version
            FROM ASOP_CONTRACTS c
            WHERE $where
            ORDER BY c.contract_number
        """.trimIndent()
        var spec = db.sql(sql)
        for ((k, v) in params) spec = spec.bind(k, v)
        return spec.map { row, _ ->
            ContractEntity(
                contractId = row.get("contract_id", UUID::class.java)!!,
                contractorType = row.get("contractor_type", String::class.java),
                carrierId = row.get("carrier_id", UUID::class.java),
                cardsDistributorId = row.get("cards_distributor_id", UUID::class.java),
                auditServiceId = row.get("audit_service_id", UUID::class.java),
                contractNumber = row.get("contract_number", String::class.java) ?: "",
                startDate = row.get("start_date", java.time.LocalDate::class.java)!!,
                endDate = row.get("end_date", java.time.LocalDate::class.java),
                status = row.get("status", String::class.java) ?: "ACTIVE",
                commissionPercent = row.get("commission_percent", java.math.BigDecimal::class.java),
                attributes = row.get("attributes", String::class.java),
                createdAt = row.get("created_at", Instant::class.java) ?: Instant.now(),
                updatedAt = row.get("updated_at", Instant::class.java) ?: Instant.now(),
                deletedAt = row.get("deleted_at", Instant::class.java),
                version = row.get("version", Long::class.javaObjectType)
            )
        }.all().map { it.toResponse() }
    }

    fun getById(id: UUID): Mono<ContractResponse> =
        repository.findById(id)
            .map { it.toResponse() }
            .switchIfEmpty(Mono.error(IllegalArgumentException("Contract not found: $id")))

    fun delete(id: UUID): Mono<Void> =
        repository.deleteById(id)
}

private fun ContractEntity.toResponse() = ContractResponse(
    id = contractId,
    contractorType = contractorType,
    carrierId = carrierId,
    cardsDistributorId = cardsDistributorId,
    auditServiceId = auditServiceId,
    contractNumber = contractNumber,
    startDate = startDate,
    endDate = endDate,
    status = status,
    commissionPercent = commissionPercent,
    attributes = attributes,
    createdAt = createdAt,
    updatedAt = updatedAt
)
