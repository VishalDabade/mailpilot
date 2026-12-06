package com.mailpilot.common.tenant;

import com.mailpilot.common.tenant.guard.TenantGuardDataSource;
import com.mailpilot.common.tenant.guard.TenantGuardStatementInspector;
import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import com.mailpilot.common.tenant.guard.TenantTableScanner;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.hibernate.cfg.AvailableSettings;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Tenant isolation in the data layer (plan 11.3): Hibernate {@code @TenantId} resolver, and the SQL
 * tenant guard on both Hibernate statements and hand-written JDBC.
 */
@AutoConfiguration(before = HibernateJpaAutoConfiguration.class)
@ConditionalOnClass(name = "org.hibernate.SessionFactory")
@EnableConfigurationProperties(TenantGuardProperties.class)
public class TenantAutoConfiguration {

    @Bean
    TenantIdentifierResolver mailpilotTenantIdentifierResolver() {
        return new TenantIdentifierResolver();
    }

    @Bean
    HibernatePropertiesCustomizer mailpilotTenantHibernateCustomizer(TenantIdentifierResolver resolver) {
        return props -> props.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, resolver);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "mailpilot.tenant.guard.enabled", matchIfMissing = true)
    static class SqlTenantGuardConfiguration {

        @Bean
        TenantTableRegistry mailpilotTenantTableRegistry() {
            return new TenantTableRegistry();
        }

        @Bean
        HibernatePropertiesCustomizer mailpilotTenantGuardHibernateCustomizer(TenantTableRegistry registry) {
            return props ->
                    props.put(AvailableSettings.STATEMENT_INSPECTOR, new TenantGuardStatementInspector(registry));
        }

        @Bean
        TenantTableScanner mailpilotTenantTableScanner(
                ObjectProvider<EntityManagerFactory> emfs,
                TenantTableRegistry registry,
                TenantGuardProperties properties) {
            return new TenantTableScanner(emfs, registry, properties.extraTables());
        }

        /** Static so it is registered before the DataSource is created. */
        @Bean
        static BeanPostProcessor mailpilotTenantGuardDataSourceWrapper(ObjectProvider<TenantTableRegistry> registry) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof DataSource dataSource && !(bean instanceof TenantGuardDataSource)) {
                        return new TenantGuardDataSource(dataSource, registry.getObject());
                    }
                    return bean;
                }
            };
        }
    }
}
