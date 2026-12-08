package com.cloudopshub.tenant.dto;

import java.util.List;

import com.cloudopshub.tenant.entity.Tenant;

public record MyTenantsResponse(List<Item> items) {
	public static MyTenantsResponse from(List<Tenant> tenants) {
		return new MyTenantsResponse(tenants.stream()
				.map(tenant -> new Item(Long.toString(tenant.getId()), tenant.getCode(), tenant.getDisplayName()))
				.toList());
	}

	public record Item(String tenantId, String code, String displayName) {
	}
}
