package com.cloudopshub.tenant.service;

public class TenantLastAdminRequiredException extends RuntimeException {
	public TenantLastAdminRequiredException() {
		super("A tenant must keep at least one administrator");
	}
}
