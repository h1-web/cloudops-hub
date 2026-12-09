package com.cloudopshub.tenant.dto;

import com.cloudopshub.tenant.entity.TenantRole;

public record AddTenantMemberResponse(String tenantId, String username, TenantRole role) {
}
