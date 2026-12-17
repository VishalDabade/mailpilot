package com.mailpilot.common.audit.autoconfigure;

import com.mailpilot.common.audit.actor.ActorContext;
import com.mailpilot.common.audit.actor.ActorFilter;
import com.mailpilot.common.audit.event.AuditEventListener;
import com.mailpilot.common.audit.event.AuditEventPublisher;
import com.mailpilot.common.audit.event.OutboxAuditEventPublisher;
import com.mailpilot.common.events.EventActorResolver;
import com.mailpilot.common.events.EventPublisher;
import com.mailpilot.common.events.autoconfigure.MailPilotEventsAutoConfiguration;
import com.mailpilot.common.web.autoconfigure.MailPilotWebAutoConfiguration;
import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.domain.AuditorAware;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Audit wiring. Services must NOT add their own {@code @EnableJpaAuditing}; this enables it with the
 * MailPilot actor and UTC clock.
 */
// before events: its actor resolver and clock must exist when common-events checks for missing beans
@AutoConfiguration(
        after = {HibernateJpaAutoConfiguration.class, MailPilotWebAutoConfiguration.class},
        before = MailPilotEventsAutoConfiguration.class)
@EnableJpaAuditing(auditorAwareRef = "mailpilotAuditorAware", dateTimeProviderRef = "mailpilotAuditDateTimeProvider")
public class MailPilotAuditAutoConfiguration {

    /** After the correlation-id filter, before Spring Security. */
    public static final int ACTOR_FILTER_ORDER = MailPilotWebAutoConfiguration.CORRELATION_FILTER_ORDER + 20;

    @Bean
    @ConditionalOnMissingBean
    public Clock mailpilotClock() {
        return Clock.systemUTC();
    }

    @Bean
    public AuditorAware<UUID> mailpilotAuditorAware() {
        return () -> Optional.of(ActorContext.currentOrSystem());
    }

    @Bean
    public DateTimeProvider mailpilotAuditDateTimeProvider(Clock clock) {
        return () -> Optional.of(Instant.now(clock));
    }

    /** Audit events go to the transactional outbox, so they are never lost or recorded for rolled-back work. */
    @Bean
    @ConditionalOnMissingBean
    public AuditEventPublisher auditEventPublisher(EventPublisher events) {
        return new OutboxAuditEventPublisher(events);
    }

    /** Events (audit and domain) carry the user who caused them. */
    @Bean
    public EventActorResolver mailpilotEventActorResolver() {
        return ActorContext::current;
    }

    /** Attaches the audit listener to every Hibernate SessionFactory once it exists. */
    @Bean
    public SmartInitializingSingleton auditEventListenerRegistrar(
            ObjectProvider<EntityManagerFactory> emfs, AuditEventPublisher publisher, Clock clock) {
        return () -> {
            AuditEventListener listener = new AuditEventListener(publisher, clock);
            emfs.orderedStream().forEach(emf -> {
                EventListenerRegistry registry = emf.unwrap(SessionFactoryImplementor.class)
                        .getServiceRegistry()
                        .getService(EventListenerRegistry.class);
                registry.appendListeners(EventType.POST_INSERT, listener);
                registry.appendListeners(EventType.POST_UPDATE, listener);
                registry.appendListeners(EventType.POST_DELETE, listener);
            });
        };
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    static class WebAuditConfiguration {

        @Bean
        public FilterRegistrationBean<ActorFilter> actorFilter() {
            FilterRegistrationBean<ActorFilter> reg = new FilterRegistrationBean<>(new ActorFilter());
            reg.setOrder(ACTOR_FILTER_ORDER);
            return reg;
        }
    }
}
