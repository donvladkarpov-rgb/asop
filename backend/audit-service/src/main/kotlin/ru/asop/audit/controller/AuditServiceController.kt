package ru.asop.audit.controller

import org.springframework.data.r2dbc.core.R2dbcEntityTemplate
import org.springframework.data.relational.core.query.Criteria
import org.springframework.data.relational.core.query.Update
import org.springframework.http.ResponseEntity
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.audit.dto.request.AuditServiceCreateRequest
import ru.asop.api.audit.dto.request.AuditServiceUpdateRequest
import ru.asop.audit.config.DeltaSupport
import ru.asop.audit.model.AuditServiceEntity
import ru.asop.common.util.UuidUtils
import java.time.Instant
import java.util.UUID

/**
 * CRUD справочника КРС (ASOP_AUDIT_SERVICES) + дельта-синхронизация.
 */
@RestController
class AuditServiceController(
    private val template: R2dbcEntityTemplate,
    private val databaseClient: DatabaseClient
) {

    @GetMapping("/api/v1/audit-services")
    fun list(
        @RequestParam(required = false) regionId: UUID?,
        @RequestParam(required = false) carrierId: UUID?
    ): Flux<AuditServiceEntity> {
        val conditions = mutableListOf("s.deleted_at IS NULL")
        val params = mutableMapOf<String, Any>()
        if (regionId != null) {
            conditions.add(
                """
                (
                  (s.issuer_type = 'ORGANIZER' AND EXISTS (
                      SELECT 1 FROM ASOP_ORGANIZER_TERRITORIES ot
                      JOIN ASOP_TERRITORIES t ON ot.territory_id = t.territory_id
                      WHERE ot.organizer_id = s.organizer_id AND t.region_id = :regionId
                  ))
                  OR (s.issuer_type = 'CARRIER' AND EXISTS (
                      SELECT 1 FROM ASOP_CARRIERS c
                      WHERE c.carrier_id = s.carrier_id AND c.region_id = :regionId
                  ))
                )
                """.trimIndent()
            )
            params["regionId"] = regionId
        }
        if (carrierId != null) {
            conditions.add("s.issuer_type = 'CARRIER' AND s.carrier_id = :carrierId")
            params["carrierId"] = carrierId
        }
        val where = conditions.joinToString(" AND ")
        val sql = """
            SELECT s.audit_service_id, s.service_code, s.service_name, s.issuer_type,
                   s.organizer_id, s.carrier_id, s.is_active, s.created_at, s.updated_at, s.deleted_at, s.version
            FROM ASOP_AUDIT_SERVICES s
            WHERE $where
            ORDER BY s.service_name
        """.trimIndent()
        var spec = databaseClient.sql(sql)
        for ((k, v) in params) spec = spec.bind(k, v)
        return spec.map { row, _ ->
            AuditServiceEntity(
                auditServiceId = row.get("audit_service_id", UUID::class.java)!!,
                serviceCode = row.get("service_code", String::class.java)!!,
                serviceName = row.get("service_name", String::class.java)!!,
                issuerType = row.get("issuer_type", String::class.java)!!,
                organizerId = row.get("organizer_id", UUID::class.java),
                carrierId = row.get("carrier_id", UUID::class.java),
                isActive = row.get("is_active", Boolean::class.javaObjectType) ?: true,
                createdAt = row.get("created_at", Instant::class.java) ?: Instant.now(),
                updatedAt = row.get("updated_at", Instant::class.java) ?: Instant.now(),
                deletedAt = row.get("deleted_at", Instant::class.java),
                version = row.get("version", Long::class.javaObjectType)
            )
        }.all()
    }

    @GetMapping("/api/v1/audit-services/{id}")
    fun getById(@PathVariable id: UUID): Mono<ResponseEntity<AuditServiceEntity>> =
        template.select(AuditServiceEntity::class.java)
            .matching(org.springframework.data.relational.core.query.Query.query(Criteria.where("audit_service_id").`is`(id)))
            .one()
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())

    @PostMapping("/api/v1/audit-services")
    fun create(@RequestBody request: AuditServiceCreateRequest): Mono<AuditServiceEntity> {
        validateRequest(request.issuerType, request.organizerId, request.carrierId)
        val now = Instant.now()
        return nextVersion()
            .flatMap { version ->
                val e = AuditServiceEntity(
                    auditServiceId = UuidUtils.newId(),
                    serviceCode = request.serviceCode,
                    serviceName = request.serviceName,
                    issuerType = request.issuerType,
                    organizerId = if (request.issuerType == "ORGANIZER") request.organizerId else null,
                    carrierId = if (request.issuerType == "CARRIER") request.carrierId else null,
                    isActive = request.isActive,
                    createdAt = now,
                    updatedAt = now,
                    version = version
                )
                template.insert(e)
            }
    }

    private fun validateRequest(issuerType: String, organizerId: UUID?, carrierId: UUID?) {
        when (issuerType) {
            "ORGANIZER" -> require(organizerId != null) { "Для типа инициатора 'Организатор' необходимо выбрать организатора" }
            "CARRIER" -> require(carrierId != null) { "Для типа инициатора 'Перевозчик' необходимо выбрать перевозчика" }
            else -> throw IllegalArgumentException("Тип инициатора должен быть ORGANIZER или CARRIER")
        }
    }

    private fun nextVersion(): Mono<Long> =
        databaseClient.sql("SELECT nextval('asop_delta_version_seq')")
            .map { row -> row.get(0, Long::class.javaObjectType)!! }
            .first()

    @PutMapping("/api/v1/audit-services/{id}")
    fun update(@PathVariable id: UUID, @RequestBody request: AuditServiceUpdateRequest): Mono<ResponseEntity<AuditServiceEntity>> {
        val issuerType = request.issuerType ?: ""
        validateRequest(issuerType, request.organizerId, request.carrierId)
        return template.select(AuditServiceEntity::class.java)
            .matching(org.springframework.data.relational.core.query.Query.query(Criteria.where("audit_service_id").`is`(id)))
            .one()
            .flatMap { existing ->
                nextVersion().flatMap { version ->
                    val effectiveIssuerType = request.issuerType ?: existing.issuerType
                    val updated = existing.copy(
                        serviceCode = request.serviceCode ?: existing.serviceCode,
                        serviceName = request.serviceName ?: existing.serviceName,
                        issuerType = effectiveIssuerType,
                        organizerId = if (effectiveIssuerType == "ORGANIZER") (request.organizerId ?: existing.organizerId) else null,
                        carrierId = if (effectiveIssuerType == "CARRIER") (request.carrierId ?: existing.carrierId) else null,
                        isActive = request.isActive ?: existing.isActive,
                        updatedAt = Instant.now(),
                        version = version
                    )
                    template.update(updated).map { ResponseEntity.ok(it) }
                }
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    @DeleteMapping("/api/v1/audit-services/{id}")
    fun delete(@PathVariable id: UUID): Mono<ResponseEntity<Void>> {
        return template.select(AuditServiceEntity::class.java)
            .matching(org.springframework.data.relational.core.query.Query.query(Criteria.where("audit_service_id").`is`(id)))
            .one()
            .flatMap { existing ->
                nextVersion().flatMap { version ->
                    val updated = existing.copy(
                        deletedAt = Instant.now(),
                        updatedAt = Instant.now(),
                        version = version
                    )
                    template.update(updated).thenReturn(ResponseEntity.noContent().build<Void>())
                }
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    @GetMapping("/api/v1/audit-services/delta")
    fun listDelta(
        @RequestParam(required = false) versionSince: Long?,
        @RequestParam(required = false, defaultValue = "false") includeDeleted: Boolean,
        @RequestParam(required = false, defaultValue = "10000") limit: Int
    ): Flux<AuditServiceEntity> {
        return template.select(AuditServiceEntity::class.java)
            .matching(DeltaSupport.query(versionSince, includeDeleted, limit))
            .all()
    }
}