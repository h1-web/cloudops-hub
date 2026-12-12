package com.cloudopshub.audit.service;

public class AuditWriteException extends RuntimeException {
	public AuditWriteException(Throwable cause) {
		super("Audit log write failed", cause);
	}
}
