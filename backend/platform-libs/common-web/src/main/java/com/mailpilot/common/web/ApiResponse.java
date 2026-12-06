package com.mailpilot.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.data.domain.Page;

/**
 * Success envelope for every API response: {@code {data, meta, traceId}} (plan section 10.1).
 *
 * @param data the payload
 * @param meta pagination details, only for paged results
 * @param traceId correlation id of the request
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(T data, PageMeta meta, String traceId) {

    public static <T> ApiResponse<T> of(T data) {
        return new ApiResponse<>(data, null, TraceIds.current());
    }

    public static <T> ApiResponse<List<T>> page(Page<T> page) {
        return new ApiResponse<>(page.getContent(), PageMeta.from(page), TraceIds.current());
    }
}
