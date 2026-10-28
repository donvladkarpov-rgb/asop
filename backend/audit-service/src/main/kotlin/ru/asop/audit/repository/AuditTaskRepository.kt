package ru.asop.audit.repository

import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.repository.Query
import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditTaskDeltaDto
import ru.asop.audit.model.AuditTaskEntity
import java.util.UUID

@Repository
interface AuditTaskRepository : ReactiveCrudRepository<AuditTaskEntity, UUID> {

    fun findByDeletedAtIsNull(): Flux<AuditTaskEntity>

    fun findByAssignedAuditServiceIdAndDeletedAtIsNull(
        assignedAuditServiceId: UUID,
        pageable: Pageable? = null
    ): Flux<AuditTaskEntity>

    fun findByAssignedAuditServiceIdAndStatusAndDeletedAtIsNull(
        assignedAuditServiceId: UUID,
        status: String,
        pageable: Pageable? = null
    ): Flux<AuditTaskEntity>

    fun findByCarrierIdAndDeletedAtIsNull(carrierId: UUID): Flux<AuditTaskEntity>

    @Query(
        """
        SELECT 
            t.task_id AS task_id,
            t.task_number AS task_number,
            t.issuer_type AS issuer_type,
            t.organizer_id AS organizer_id,
            t.carrier_id AS carrier_id,
            t.assigned_audit_service_id AS assigned_audit_service_id,
            t.route_id AS route_id,
            COALESCE((
                SELECT jsonb_agg(p.path_id ORDER BY p.path_id)
                FROM asop_audit_task_paths p
                WHERE p.task_id = t.task_id
            ), '[]'::jsonb)::text AS path_ids,
            t.task_start_date AS task_start_date,
            t.task_end_date AS task_end_date,
            t.status AS status,
            t.description AS description,
            t.created_at AS created_at,
            t.updated_at AS updated_at,
            t.deleted_at AS deleted_at,
            t.version AS version
        FROM asop_audit_tasks t
        WHERE (:versionSince IS NULL OR t.version > :versionSince)
          AND (:includeDeleted = TRUE OR t.deleted_at IS NULL)
        ORDER BY t.version
        LIMIT :limit
        """
    )
    fun findDelta(
        versionSince: Long?,
        includeDeleted: Boolean,
        limit: Int
    ): Flux<AuditTaskDeltaDto>

    @Query(
        """
        SELECT 
            t.task_id AS task_id,
            t.task_number AS task_number,
            t.issuer_type AS issuer_type,
            t.organizer_id AS organizer_id,
            t.carrier_id AS carrier_id,
            t.assigned_audit_service_id AS assigned_audit_service_id,
            t.route_id AS route_id,
            COALESCE((
                SELECT jsonb_agg(p.path_id ORDER BY p.path_id)
                FROM asop_audit_task_paths p
                WHERE p.task_id = t.task_id
            ), '[]'::jsonb)::text AS path_ids,
            t.task_start_date AS task_start_date,
            t.task_end_date AS task_end_date,
            t.status AS status,
            t.description AS description,
            t.created_at AS created_at,
            t.updated_at AS updated_at,
            t.deleted_at AS deleted_at,
            t.version AS version
        FROM asop_audit_tasks t
        WHERE t.task_id = :taskId
        """
    )
    fun findByIdWithPaths(taskId: UUID): Mono<AuditTaskDeltaDto>
}
