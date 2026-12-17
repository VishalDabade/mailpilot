package com.mailpilot.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Personal or confidential field (PAN, Aadhaar, bank account, salary, …). Audit events record that
 * it changed, but its values are replaced by {@code "***"}, so audit storage never holds raw PII.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Sensitive {}
