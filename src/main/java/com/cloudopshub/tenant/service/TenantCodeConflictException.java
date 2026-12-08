package com.cloudopshub.tenant.service;

public class TenantCodeConflictException extends RuntimeException {
	public TenantCodeConflictException(Throwable cause) {
		super("Tenant code already exists", cause);
	}
}
