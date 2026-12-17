package com.mailpilot.common.web.query;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Whitelist for a {@link PageQuery} parameter. Fields not listed here are rejected with
 * {@code 400 INVALID_QUERY}, so clients can never sort or filter on unindexed or sensitive columns.
 *
 * <pre>
 * public ApiResponse&lt;List&lt;ContactDto&gt;&gt; list(
 *     &#64;QuerySpec(sortable = {"email", "createdAt"}, filterable = {"status", "listId"},
 *                defaultSort = "createdAt,desc") PageQuery query)
 * </pre>
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface QuerySpec {

    String[] sortable() default {};

    String[] filterable() default {};

    /** Applied when the request has no {@code sort}, e.g. {@code "createdAt,desc"}. */
    String defaultSort() default "";

    /** Whether {@code q} (free-text search) is accepted. */
    boolean searchable() default false;
}
