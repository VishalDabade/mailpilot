package com.mailpilot.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Bookkeeping field left out of the audit trail (for example a user's last sign-in time, which changes
 * on every sign-in). A change touching only such fields produces no audit event. Use sparingly: business
 * data is always audited; sign-in activity belongs to the login history.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface NotAudited {}
