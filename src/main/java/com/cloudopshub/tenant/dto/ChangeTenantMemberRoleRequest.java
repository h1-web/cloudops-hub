package com.cloudopshub.tenant.dto;

import com.cloudopshub.tenant.entity.TenantRole;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

public record ChangeTenantMemberRoleRequest(@NotNull TenantRole role) {
	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static ChangeTenantMemberRoleRequest fromJson(JsonNode input) {
		var role = input.path("role");
		if (!role.isString()) {
			return new ChangeTenantMemberRoleRequest(null);
		}
		try {
			return new ChangeTenantMemberRoleRequest(TenantRole.valueOf(role.stringValue()));
		} catch (IllegalArgumentException exception) {
			return new ChangeTenantMemberRoleRequest(null);
		}
	}
}
