package com.mailpilot.gateway;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

/**
 * Plan features at the edge (module 5.6): a company's people and API keys get {@code 403
 * FEATURE_NOT_IN_PLAN} on paths of a feature their plan does not include. The services still check
 * their own limits; this only keeps whole features out.
 *
 * <p>Applies to TENANT and API tokens that carry a {@code features} claim. A token without it was
 * issued before platform-service announced the plan; it is short-lived, so it passes rather than
 * locking the company out.
 */
@Component
public class FeatureGateFilter implements GlobalFilter, Ordered {

    static final String CODE = "FEATURE_NOT_IN_PLAN";

    private record Gate(PathPattern pattern, String feature) {}

    private final List<Gate> gates;
    private final GatewayErrors errors;

    public FeatureGateFilter(GatewayProperties properties, GatewayErrors errors) {
        this.errors = errors;
        PathPatternParser parser = new PathPatternParser();
        this.gates = properties.featureGates().stream()
                .map(g -> new Gate(parser.parse(g.path()), g.feature()))
                .toList();
    }

    @Override
    public int getOrder() {
        return -90; // after IdentityHeaderFilter
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        PathContainer path = exchange.getRequest().getPath().pathWithinApplication();
        Optional<Gate> gate =
                gates.stream().filter(g -> g.pattern().matches(path)).findFirst();
        if (gate.isEmpty()) {
            return chain.filter(exchange);
        }
        String feature = gate.get().feature();
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(p -> !allowed(((JwtAuthenticationToken) p).getToken(), feature))
                .defaultIfEmpty(false)
                .flatMap(denied -> denied
                        ? errors.write(
                                exchange,
                                HttpStatus.FORBIDDEN,
                                CODE,
                                "Your plan does not include this feature. Upgrade the plan to use it.")
                        : chain.filter(exchange));
    }

    static boolean allowed(Jwt jwt, String feature) {
        String type = jwt.getClaimAsString("user_type");
        if (!"TENANT".equals(type) && !"API".equals(type)) {
            return true; // MailPilot staff and services are not limited by a company's plan
        }
        Object features = jwt.getClaims().get("features");
        if (!(features instanceof Collection<?> c)) {
            return true;
        }
        return c.stream().map(String::valueOf).anyMatch(feature::equals);
    }
}
