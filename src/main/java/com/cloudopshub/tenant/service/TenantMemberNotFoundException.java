package com.cloudopshub.tenant.service;

public class TenantMemberNotFoundException extends RuntimeException {
	public TenantMemberNotFoundException() {
		super("Tenant member was not found");
	}
}
