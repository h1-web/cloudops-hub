package com.cloudopshub.inventory.dto;

public record CloudResourceListRequest(String cloudAccountId, String region, String status, String limit,
		String beforeId) {
}
