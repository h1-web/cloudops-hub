package com.cloudopshub.tenant.dto;

import com.cloudopshub.tenant.entity.TenantRole;

public record MyTenantRoleResponse(long tenantId, TenantRole role) {
}
