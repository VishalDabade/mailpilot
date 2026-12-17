package com.mailpilot.common.audit.event;

/** One changed field. Values are normalized to strings/numbers/booleans; sensitive ones are "***". */
public record FieldChange(Object before, Object after) {}
