package com.mailpilot.common.web.autoconfigure;

import com.mailpilot.common.web.error.GlobalExceptionHandler;
import com.mailpilot.common.web.query.PageQueryArgumentResolver;
import com.mailpilot.common.web.query.PageQueryParser;
import com.mailpilot.common.web.trace.CorrelationIdFilter;
import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Picked up automatically by every service that depends on common-web. */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(MailPilotWebProperties.class)
public class MailPilotWebAutoConfiguration {

    /** Runs first so every later filter and log line has the correlation id. */
    public static final int CORRELATION_FILTER_ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler mailpilotGlobalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    public FilterRegistrationBean<CorrelationIdFilter> mailpilotCorrelationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> reg = new FilterRegistrationBean<>(new CorrelationIdFilter());
        reg.setOrder(CORRELATION_FILTER_ORDER);
        return reg;
    }

    @Bean
    @ConditionalOnMissingBean
    public PageQueryParser mailpilotPageQueryParser(MailPilotWebProperties props) {
        return new PageQueryParser(props.defaultPageSize(), props.maxPageSize());
    }

    @Bean
    public WebMvcConfigurer mailpilotPageQueryWebMvcConfigurer(PageQueryParser parser) {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                resolvers.add(new PageQueryArgumentResolver(parser));
            }
        };
    }
}
