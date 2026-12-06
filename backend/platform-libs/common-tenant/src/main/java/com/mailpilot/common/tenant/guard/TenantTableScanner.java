package com.mailpilot.common.tenant.guard;

import jakarta.persistence.EntityManagerFactory;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.TenantId;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.persister.entity.AbstractEntityPersister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;

/** Registers the table of every JPA entity with a {@code @TenantId} field once the context is ready. */
public class TenantTableScanner implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger(TenantTableScanner.class);

    private final ObjectProvider<EntityManagerFactory> entityManagerFactories;
    private final TenantTableRegistry registry;
    private final List<String> extraTables;

    public TenantTableScanner(
            ObjectProvider<EntityManagerFactory> entityManagerFactories,
            TenantTableRegistry registry,
            List<String> extraTables) {
        this.entityManagerFactories = entityManagerFactories;
        this.registry = registry;
        this.extraTables = extraTables;
    }

    @Override
    public void afterSingletonsInstantiated() {
        List<String> tables = new ArrayList<>(extraTables);
        entityManagerFactories.orderedStream().forEach(emf -> emf.unwrap(SessionFactoryImplementor.class)
                .getMappingMetamodel()
                .forEachEntityDescriptor(persister -> {
                    if (hasTenantId(persister.getMappedClass()) && persister instanceof AbstractEntityPersister aep) {
                        tables.add(aep.getTableName());
                    }
                }));
        registry.addAll(tables);
        log.info("SQL tenant guard active for tables {}", registry);
    }

    static boolean hasTenantId(Class<?> type) {
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field field : c.getDeclaredFields()) {
                if (field.isAnnotationPresent(TenantId.class)) {
                    return true;
                }
            }
        }
        return false;
    }
}
