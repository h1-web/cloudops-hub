package com.cloudopshub.inventory.dto;

import java.time.ZoneOffset;
import java.util.List;

import com.cloudopshub.inventory.service.CloudResourceQueryService.ResourcePage;

public record CloudResourcePageResponse(List<Item> items, String nextCursor) {
	public static CloudResourcePageResponse from(ResourcePage page) {
		List<Item> items = page.items().stream()
				.map(row -> new Item(Long.toString(row.tenantId()), Long.toString(row.resourceId()),
						Long.toString(row.cloudAccountId()), row.accountDisplayName(), row.resourceType(),
						row.externalResourceId(), row.displayName(), row.region(), row.status(),
						row.lastSeenAt().toInstant(ZoneOffset.UTC).toString()))
				.toList();
		return new CloudResourcePageResponse(items, page.nextId() == null ? null : Long.toString(page.nextId()));
	}

	public record Item(String tenantId, String resourceId, String cloudAccountId, String accountDisplayName,
			String resourceType, String externalResourceId, String displayName, String region, String status,
			String lastSeenAt) {
	}
}
