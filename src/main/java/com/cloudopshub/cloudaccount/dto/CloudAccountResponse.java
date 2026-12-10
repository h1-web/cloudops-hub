package com.cloudopshub.cloudaccount.dto;

import java.time.ZoneOffset;

import com.cloudopshub.cloudaccount.entity.CloudAccount;

public record CloudAccountResponse(String tenantId, String cloudAccountId, String provider, String externalAccountId,
		String displayName, String createdAt) {
	public static CloudAccountResponse from(CloudAccount account) {
		return new CloudAccountResponse(Long.toString(account.getTenantId()), Long.toString(account.getId()),
				account.getProvider(), account.getExternalAccountId(), account.getDisplayName(),
				account.getCreatedAt().toInstant(ZoneOffset.UTC).toString());
	}
}
