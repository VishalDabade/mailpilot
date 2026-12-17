package com.mailpilot.common.web.query;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Lets controllers declare {@code @QuerySpec(...) PageQuery query} as a parameter. */
public class PageQueryArgumentResolver implements HandlerMethodArgumentResolver {

    private final PageQueryParser parser;

    public PageQueryArgumentResolver(PageQueryParser parser) {
        this.parser = parser;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return PageQuery.class.equals(parameter.getParameterType());
    }

    @Override
    public PageQuery resolveArgument(
            MethodParameter parameter,
            ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest,
            WebDataBinderFactory binderFactory) {
        return parser.parse(webRequest.getParameterMap(), parameter.getParameterAnnotation(QuerySpec.class));
    }
}
