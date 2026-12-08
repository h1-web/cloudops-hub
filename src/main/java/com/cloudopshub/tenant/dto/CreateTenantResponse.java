package com.cloudopshub.tenant.dto;

import com.cloudopshub.tenant.entity.Tenant;

public record CreateTenantResponse(String tenantId, String code, String displayName) {
	public static CreateTenantResponse from(Tenant tenant) {
		return new CreateTenantResponse(Long.toString(tenant.getId()), tenant.getCode(), tenant.getDisplayName());
	}
}
