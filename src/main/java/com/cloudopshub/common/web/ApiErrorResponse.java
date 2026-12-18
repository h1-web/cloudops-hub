package com.cloudopshub.common.web;

/** The single error body shared by REST controllers and security handlers. */
public record ApiErrorResponse(String code, String message) {
}
