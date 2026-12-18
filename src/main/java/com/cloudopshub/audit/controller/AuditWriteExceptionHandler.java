package com.cloudopshub.audit.controller;

import com.cloudopshub.audit.service.AuditWriteException;
import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class AuditWriteExceptionHandler {
	@ExceptionHandler(AuditWriteException.class)
	ResponseEntity<ApiErrorResponse> auditWriteFailed() {
		return ApiResponses.error(HttpStatus.INTERNAL_SERVER_ERROR, "AUDIT_WRITE_FAILED", "操作暂时无法完成");
	}
}
