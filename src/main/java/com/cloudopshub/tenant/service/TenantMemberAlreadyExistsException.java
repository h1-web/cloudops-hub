package com.cloudopshub.tenant.service;

public class TenantMemberAlreadyExistsException extends RuntimeException {

	public TenantMemberAlreadyExistsException(long tenantId, long userId, Throwable cause) {
		super("User %d is already a member of tenant %d".formatted(userId, tenantId), cause);
	}
}
