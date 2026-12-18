package com.cloudopshub.tenant.dto;

import com.cloudopshub.tenant.entity.TenantRole;

public record TenantMemberRoleResponse(String tenantId, String userId, TenantRole role) {
}
