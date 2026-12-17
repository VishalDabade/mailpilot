package com.mailpilot.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.mailpilot.common.web.trace.TraceIds;
import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Standard success envelope (ADR 0004).
 *
 * <pre>
 * { "data": ..., "meta": { page info, lists only }, "traceId": "..." }
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(T data, PageMeta meta, String traceId) {

    public static <T> ApiResponse<T> of(T data) {
        return new ApiResponse<>(data, null, TraceIds.current());
    }

    public static <T> ApiResponse<List<T>> page(Page<T> page) {
        return new ApiResponse<>(page.getContent(), PageMeta.from(page), TraceIds.current());
    }

    public static <T> ApiResponse<List<T>> list(List<T> items, PageMeta meta) {
        return new ApiResponse<>(items, meta, TraceIds.current());
    }
}
