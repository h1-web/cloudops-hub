package com.cloudopshub.audit.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.audit.mapper.AuditLogMapper.AuditLogRow;
import com.cloudopshub.common.observability.SyncMetrics;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogQueryService {
	private final TenantMemberService members;
	private final AuditLogMapper mapper;
	private final SyncMetrics metrics;

	public AuditLogQueryService(TenantMemberService members, AuditLogMapper mapper, SyncMetrics metrics) {
		this.members = members;
		this.mapper = mapper;
		this.metrics = metrics;
	}

	@Transactional(readOnly = true)
	public AuditLogPage list(long tenantId, long callerId, Long beforeId, int limit, AuditLogFilter filter) {
		members.requireTenantAdmin(tenantId, callerId);
		long startedAt = System.nanoTime();
		List<AuditLogRow> rows = mapper.selectTenantPage(tenantId, beforeId, filter.action(), filter.outcome(),
				filter.targetType(), filter.occurredFrom(), filter.occurredTo(), limit + 1);
		metrics.auditQuery(Duration.ofNanos(System.nanoTime() - startedAt));
		if (rows.size() <= limit) {
			return new AuditLogPage(rows, null);
		}
		return new AuditLogPage(rows.subList(0, limit), rows.get(limit - 1).id());
	}

	/** Optional AND filters. Every field is nullable; null means "not filtered". */
	public record AuditLogFilter(Action action, Outcome outcome, TargetType targetType,
			LocalDateTime occurredFrom, LocalDateTime occurredTo) {
		public static final AuditLogFilter NONE = new AuditLogFilter(null, null, null, null, null);
	}

	public record AuditLogPage(List<AuditLogRow> items, Long nextId) {
	}
}
