package com.mailpilot.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The caller needs at least one of these permissions (docs/architecture/permission-catalog.md),
 * otherwise 403 PERMISSION_DENIED. On a controller class it applies to every endpoint; a method-level
 * annotation replaces the class-level one.
 *
 * <pre>
 * &#64;RequiresPermission("audience.contact.view")
 * &#64;GetMapping("/{id}") ...
 * </pre>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequiresPermission {

    /** Any one of these grants access. */
    String[] value();
}
