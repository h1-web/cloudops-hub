package com.cloudopshub.audit.service;

import java.util.List;

import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.audit.mapper.AuditLogMapper.AuditLogRow;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogQueryService {
	private final TenantMemberService members;
	private final AuditLogMapper mapper;

	public AuditLogQueryService(TenantMemberService members, AuditLogMapper mapper) {
		this.members = members;
		this.mapper = mapper;
	}

	@Transactional(readOnly = true)
	public AuditLogPage list(long tenantId, long callerId, Long beforeId, int limit) {
		members.requireTenantAdmin(tenantId, callerId);
		List<AuditLogRow> rows = mapper.selectTenantPage(tenantId, beforeId, limit + 1);
		if (rows.size() <= limit) {
			return new AuditLogPage(rows, null);
		}
		return new AuditLogPage(rows.subList(0, limit), rows.get(limit - 1).id());
	}

	public record AuditLogPage(List<AuditLogRow> items, Long nextId) {
	}
}
