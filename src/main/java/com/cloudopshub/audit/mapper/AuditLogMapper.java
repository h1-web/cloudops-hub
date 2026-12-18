package com.cloudopshub.audit.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.ActorType;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import com.cloudopshub.audit.entity.AuditLog;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AuditLogMapper {
	@Insert("""
			INSERT INTO audit_log (tenant_id, occurred_at, actor_type, actor_user_id, action, target_type,
			                       target_id, outcome, reason_code, requested_by_user_id, execution_number)
			VALUES (#{tenantId}, UTC_TIMESTAMP(6), #{actorType}, #{actorUserId,jdbcType=BIGINT}, #{action},
			        #{targetType}, #{targetId}, #{outcome}, #{reasonCode,jdbcType=VARCHAR},
			        #{requestedByUserId,jdbcType=BIGINT}, #{executionNumber})
			""")
	int insert(AuditLog auditLog);

	@Select("""
			<script>
			SELECT id, tenant_id AS tenantId, occurred_at AS occurredAt, actor_type AS actorType,
			       actor_user_id AS actorUserId, action, target_type AS targetType, target_id AS targetId,
			       requested_by_user_id AS requestedByUserId, execution_number AS executionNumber,
			       outcome, reason_code AS reasonCode
			FROM audit_log
			WHERE tenant_id = #{tenantId}
			<if test="action != null">
			  AND action = #{action}
			</if>
			<if test="outcome != null">
			  AND outcome = #{outcome}
			</if>
			<if test="targetType != null">
			  AND target_type = #{targetType}
			</if>
			<if test="occurredFrom != null">
			  AND occurred_at &gt;= #{occurredFrom}
			</if>
			<if test="occurredTo != null">
			  AND occurred_at &lt;= #{occurredTo}
			</if>
			<if test="beforeId != null">
			  AND id &lt; #{beforeId}
			</if>
			ORDER BY id DESC
			LIMIT #{rowLimit}
			</script>
			""")
	List<AuditLogRow> selectTenantPage(@Param("tenantId") long tenantId, @Param("beforeId") Long beforeId,
			@Param("action") Action action, @Param("outcome") Outcome outcome, @Param("targetType") TargetType targetType,
			@Param("occurredFrom") LocalDateTime occurredFrom, @Param("occurredTo") LocalDateTime occurredTo,
			@Param("rowLimit") int rowLimit);

	record AuditLogRow(long id, long tenantId, LocalDateTime occurredAt, ActorType actorType, Long actorUserId,
			Action action, TargetType targetType, long targetId, Long requestedByUserId, int executionNumber,
			Outcome outcome, FailureReason reasonCode) {
	}
}
