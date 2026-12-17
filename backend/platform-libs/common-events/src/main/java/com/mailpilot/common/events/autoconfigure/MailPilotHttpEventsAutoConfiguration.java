package com.mailpilot.common.events.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mailpilot.common.events.http.HttpEventForwarder;
import com.mailpilot.common.events.http.HttpEventsProperties;
import com.mailpilot.common.events.http.InboundEventController;
import com.mailpilot.common.events.outbox.InboundEventStore;
import com.mailpilot.common.events.outbox.OutboxTables;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/**
 * Event push between services over HTTP (coding standards 14.3). Sending: one outbox handler per
 * {@code mailpilot.events.http.subscriptions} entry. Receiving: {@code POST /internal/events} when
 * {@code mailpilot.events.http.receiver.enabled=true}.
 */
@AutoConfiguration(after = MailPilotEventsAutoConfiguration.class)
@EnableConfigurationProperties(HttpEventsProperties.class)
public class MailPilotHttpEventsAutoConfiguration {

    /** Registers an HttpEventForwarder bean per subscription, so the existing dispatcher picks each up. */
    @Bean
    public static BeanDefinitionRegistryPostProcessor httpEventForwarderRegistrar() {
        return new ForwarderRegistrar();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    @ConditionalOnProperty(name = "mailpilot.events.http.receiver.enabled", havingValue = "true")
    static class ReceiverConfiguration {

        @Bean
        public InboundEventStore inboundEventStore(
                JdbcTemplate jdbc, ObjectMapper mapper, Clock clock, OutboxTables tables) {
            return new InboundEventStore(jdbc, mapper, clock, tables);
        }

        @Bean
        public InboundEventController inboundEventController(
                HttpEventsProperties props, InboundEventStore store, ObjectMapper mapper, Clock clock) {
            if (props.receiver().secrets().isEmpty()) {
                throw new IllegalStateException(
                        "mailpilot.events.http.receiver.enabled=true needs mailpilot.events.http.receiver.secrets");
            }
            return new InboundEventController(props.receiver(), store, mapper, clock);
        }
    }

    static final class ForwarderRegistrar implements BeanDefinitionRegistryPostProcessor, EnvironmentAware {

        private Environment environment;

        @Override
        public void setEnvironment(Environment environment) {
            this.environment = environment;
        }

        @Override
        public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) {
            List<HttpEventsProperties.Subscription> subscriptions = Binder.get(environment)
                    .bind(
                            "mailpilot.events.http.subscriptions",
                            Bindable.listOf(HttpEventsProperties.Subscription.class))
                    .orElse(List.of());
            String source = environment.getProperty(
                    "mailpilot.events.source", environment.getProperty("spring.application.name", "unknown-service"));
            Duration connect = environment.getProperty(
                    "mailpilot.events.http.connect-timeout", Duration.class, Duration.ofSeconds(2));
            Duration read = environment.getProperty(
                    "mailpilot.events.http.read-timeout", Duration.class, Duration.ofSeconds(10));
            ConfigurableListableBeanFactory beans = (ConfigurableListableBeanFactory) registry;
            for (HttpEventsProperties.Subscription s : subscriptions) {
                RootBeanDefinition definition = new RootBeanDefinition(
                        HttpEventForwarder.class,
                        () -> new HttpEventForwarder(
                                s,
                                source,
                                restClient(connect, read),
                                beans.getBean(ObjectMapper.class),
                                beans.getBean(Clock.class)));
                registry.registerBeanDefinition("httpEventForwarder-" + s.name(), definition);
            }
        }

        @Override
        public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
            // nothing
        }

        private static RestClient restClient(Duration connect, Duration read) {
            JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(connect).build());
            factory.setReadTimeout(read);
            return RestClient.builder().requestFactory(factory).build();
        }
    }
}
