package com.cloudopshub.audit.controller;

import com.cloudopshub.audit.service.AuditWriteException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class AuditWriteExceptionHandler {
	@ExceptionHandler(AuditWriteException.class)
	ResponseEntity<ApiError> auditWriteFailed() {
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).cacheControl(CacheControl.noStore())
				.body(new ApiError("AUDIT_WRITE_FAILED", "操作暂时无法完成"));
	}

	private record ApiError(String code, String message) {
	}
}
