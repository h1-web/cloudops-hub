package com.cloudopshub.cloudaccount.service;

public class CloudAccountNotFoundException extends RuntimeException {
	public CloudAccountNotFoundException() {
		super("Cloud account was not found in this tenant");
	}
}
