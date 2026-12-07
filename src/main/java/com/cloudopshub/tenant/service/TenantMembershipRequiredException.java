package com.cloudopshub.tenant.service;

public class TenantMembershipRequiredException extends RuntimeException {

	public TenantMembershipRequiredException() {
		super("Tenant membership is required");
	}
}
