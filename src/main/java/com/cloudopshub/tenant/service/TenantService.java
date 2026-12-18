package com.cloudopshub.tenant.service;

import java.util.Locale;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.common.persistence.MySqlDuplicateKey;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {
	private final TenantMapper tenantMapper;
	private final TenantMemberService tenantMemberService;
	private final AuditLogWriter audit;

	public TenantService(TenantMapper tenantMapper, TenantMemberService tenantMemberService, AuditLogWriter audit) {
		this.tenantMapper = tenantMapper;
		this.tenantMemberService = tenantMemberService;
		this.audit = audit;
	}

	@Transactional
	public Tenant createTenant(String code, String displayName, long creatorUserId) {
		Tenant tenant = new Tenant();
		tenant.setCode(code.toLowerCase(Locale.ROOT));
		tenant.setDisplayName(displayName);
		try {
			tenantMapper.insert(tenant);
		} catch (DuplicateKeyException exception) {
			if (MySqlDuplicateKey.matches(exception, "uk_tenant_code")) {
				throw new TenantCodeConflictException(exception);
			}
			throw exception;
		}
		tenantMemberService.addMember(tenant.getId(), creatorUserId, TenantRole.ADMIN);
		audit.append(AuditEvent.tenantCreated(tenant.getId(), creatorUserId));
		return tenant;
	}
}
