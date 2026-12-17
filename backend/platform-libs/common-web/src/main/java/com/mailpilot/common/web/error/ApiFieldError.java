package com.mailpilot.common.web.error;

public record ApiFieldError(String field, String code, String message) {}
