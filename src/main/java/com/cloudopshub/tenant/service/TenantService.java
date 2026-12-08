package com.cloudopshub.tenant.service;

import java.sql.SQLException;
import java.util.Locale;
import java.util.regex.Pattern;

import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {
	private static final int MYSQL_DUPLICATE_ENTRY = 1062;
	private static final Pattern TENANT_CODE_KEY = Pattern.compile("'(?:[^']+\\.)?uk_tenant_code'\\s*$");

	private final TenantMapper tenantMapper;
	private final TenantMemberService tenantMemberService;

	public TenantService(TenantMapper tenantMapper, TenantMemberService tenantMemberService) {
		this.tenantMapper = tenantMapper;
		this.tenantMemberService = tenantMemberService;
	}

	@Transactional
	public Tenant createTenant(String code, String displayName, long creatorUserId) {
		Tenant tenant = new Tenant();
		tenant.setCode(code.toLowerCase(Locale.ROOT));
		tenant.setDisplayName(displayName);
		try {
			tenantMapper.insert(tenant);
		} catch (DuplicateKeyException exception) {
			if (isTenantCodeConflict(exception)) {
				throw new TenantCodeConflictException(exception);
			}
			throw exception;
		}
		tenantMemberService.addMember(tenant.getId(), creatorUserId, TenantRole.ADMIN);
		return tenant;
	}

	private static boolean isTenantCodeConflict(DuplicateKeyException exception) {
		return exception.getMostSpecificCause() instanceof SQLException cause
				&& cause.getErrorCode() == MYSQL_DUPLICATE_ENTRY
				&& cause.getMessage() != null
				&& TENANT_CODE_KEY.matcher(cause.getMessage()).find();
	}
}
