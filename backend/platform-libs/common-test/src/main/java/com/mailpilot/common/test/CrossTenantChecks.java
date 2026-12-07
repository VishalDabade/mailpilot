package com.mailpilot.common.test;

import com.mailpilot.common.security.RequiresPermission;
import com.mailpilot.common.tenant.guard.TenantTableRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Building blocks of the cross-tenant suite (plan section 9, check 3; stage gate B-11). Each service's
 * suite lists every endpoint with how it is isolated, so a new endpoint fails the suite until someone
 * decides; and every table with a {@code tenant_id} column must be protected by the SQL tenant guard or
 * carry a written reason why not.
 */
public final class CrossTenantChecks {

    public static final String PLATFORM_PREFIX = "platform.";

    private CrossTenantChecks() {}

    /** One HTTP endpoint and the permission it requires (null when it needs only a signed-in caller). */
    public record Endpoint(String method, String path, String permission) {

        public String key() {
            return method + " " + path;
        }

        public boolean staffOnly() {
            return permission != null && permission.startsWith(PLATFORM_PREFIX);
        }

        /** The path with every {variable} replaced by a fresh random id. */
        public String samplePath() {
            return path.replaceAll("\\{[^}]+}", UUID.randomUUID().toString());
        }

        /** A request with the given bearer token; writes carry an empty JSON object. */
        public MockHttpServletRequestBuilder request(String path, String bearer) {
            MockHttpServletRequestBuilder b = MockMvcRequestBuilders.request(HttpMethod.valueOf(method), path)
                    .header("Authorization", bearer)
                    .accept(MediaType.APPLICATION_JSON);
            if (!"GET".equals(method) && !"DELETE".equals(method)) {
                b.contentType(MediaType.APPLICATION_JSON).content("{}");
            }
            return b;
        }
    }

    /** Every {@code /api/**} endpoint of the service, sorted. */
    public static List<Endpoint> endpoints(RequestMappingHandlerMapping mapping) {
        List<Endpoint> all = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e :
                mapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = e.getKey();
            String permission = permissionOf(e.getValue());
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String path : info.getPatternValues()) {
                if (!path.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod m : methods) {
                    all.add(new Endpoint(m.name(), path, permission));
                }
            }
        }
        all.sort(Comparator.comparing(Endpoint::path).thenComparing(Endpoint::method));
        return all;
    }

    /** Company permissions the service's endpoints ask for: what an all-powerful company admin holds. */
    public static String[] companyPermissions(List<Endpoint> endpoints) {
        return endpoints.stream()
                .map(Endpoint::permission)
                .filter(p -> p != null && !p.startsWith(PLATFORM_PREFIX))
                .distinct()
                .toArray(String[]::new);
    }

    /** Staff permissions the service's endpoints ask for. */
    public static String[] staffPermissions(List<Endpoint> endpoints) {
        return endpoints.stream()
                .map(Endpoint::permission)
                .filter(p -> p != null && p.startsWith(PLATFORM_PREFIX))
                .distinct()
                .toArray(String[]::new);
    }

    /**
     * Problems with table protection: a table with {@code tenant_id} that is neither guarded nor exempted,
     * or an exemption for a table that no longer needs one. Empty when all is well.
     */
    public static List<String> tableProtectionProblems(
            JdbcClient jdbc, TenantTableRegistry registry, Map<String, String> exemptions) {
        Set<String> withTenant = new TreeSet<>(jdbc.sql(
                        """
                SELECT LOWER(table_name) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND LOWER(column_name) = 'tenant_id'""")
                .query(String.class)
                .list());
        Set<String> guarded = registry.tables().stream()
                .map(t -> t.toLowerCase(java.util.Locale.ROOT))
                .collect(Collectors.toSet());
        List<String> problems = new ArrayList<>();
        for (String table : withTenant) {
            if (!guarded.contains(table) && !exemptions.containsKey(table)) {
                problems.add(table + ": has tenant_id but is neither guarded nor exempted with a reason");
            }
        }
        for (Map.Entry<String, String> e : exemptions.entrySet()) {
            if (!withTenant.contains(e.getKey())) {
                problems.add(e.getKey() + ": exempted, but it has no tenant_id column (remove the exemption)");
            } else if (guarded.contains(e.getKey())) {
                problems.add(e.getKey() + ": exempted, but it is guarded (remove the exemption)");
            } else if (e.getValue() == null || e.getValue().isBlank()) {
                problems.add(e.getKey() + ": exemption needs a reason");
            }
        }
        for (String table : guarded) {
            if (!withTenant.contains(table)) {
                problems.add(table + ": guarded, but has no tenant_id column");
            }
        }
        return problems;
    }

    private static String permissionOf(HandlerMethod handler) {
        RequiresPermission required =
                AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), RequiresPermission.class);
        if (required == null) {
            required = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), RequiresPermission.class);
        }
        return required == null ? null : required.value();
    }
}
