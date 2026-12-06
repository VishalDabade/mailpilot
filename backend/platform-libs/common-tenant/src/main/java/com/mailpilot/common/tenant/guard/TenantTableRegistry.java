package com.mailpilot.common.tenant.guard;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Names of tenant-owned tables in this service's database. Filled at startup from the JPA entities
 * that carry {@code @TenantId}, plus {@code mailpilot.tenant.guard.extra-tables} for tables that are
 * only reached through hand-written SQL.
 */
public class TenantTableRegistry {

    private volatile Set<String> tables = Set.of();

    public Set<String> tables() {
        return tables;
    }

    public synchronized void addAll(Collection<String> names) {
        Set<String> merged = new java.util.HashSet<>(tables);
        names.stream().map(TenantTableRegistry::normalise).forEach(merged::add);
        tables = Set.copyOf(merged);
    }

    /** Lower case, no quotes, no schema prefix. */
    static String normalise(String name) {
        String plain = name.replace("`", "").replace("\"", "").strip().toLowerCase(Locale.ROOT);
        int dot = plain.lastIndexOf('.');
        return dot < 0 ? plain : plain.substring(dot + 1);
    }

    @Override
    public String toString() {
        return tables.stream().sorted().collect(Collectors.joining(", ", "[", "]"));
    }
}
