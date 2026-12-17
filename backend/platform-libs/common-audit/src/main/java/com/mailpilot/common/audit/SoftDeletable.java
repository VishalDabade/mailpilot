package com.mailpilot.common.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The entity is soft-deleted ({@code deleted_at} set) instead of removed. Also annotate the entity
 * with {@code @SQLRestriction("deleted_at is null")} so normal queries hide deleted rows; restore
 * screens read them with a reviewed native query.
 *
 * <pre>
 * &#64;Entity &#64;SoftDeletable &#64;SQLRestriction("deleted_at is null")
 * public class Contact extends AuditedEntity { ... }
 * </pre>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface SoftDeletable {}
