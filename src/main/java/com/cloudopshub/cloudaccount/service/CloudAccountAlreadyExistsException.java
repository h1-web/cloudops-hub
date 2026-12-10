package com.cloudopshub.cloudaccount.service;

public class CloudAccountAlreadyExistsException extends RuntimeException {
	public CloudAccountAlreadyExistsException(Throwable cause) {
		super("Cloud account already exists in the tenant", cause);
	}
}
