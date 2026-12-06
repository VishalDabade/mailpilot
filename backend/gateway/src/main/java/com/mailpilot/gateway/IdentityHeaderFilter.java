package com.mailpilot.gateway;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Reference {@code IdentityHeaderFilter} + {@code TokenIdentityFilter}: removes identity headers sent
 * by the client, then sets {@code X-User-Id} / {@code X-Tenant-Id} from the validated token.
 * {@code X-Workspace-Id} is passed on only if the workspace is in the token's {@code ws} claim.
 */
@Component
public class IdentityHeaderFilter implements GlobalFilter, Ordered {

    static final String USER = "X-User-Id";
    static final String TENANT = "X-Tenant-Id";
    static final String WORKSPACE = "X-Workspace-Id";

    private final GatewayErrors errors;

    public IdentityHeaderFilter(GatewayErrors errors) {
        this.errors = errors;
    }

    @Override
    public int getOrder() {
        return -100;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String workspace = exchange.getRequest().getHeaders().getFirst(WORKSPACE);
        ServerHttpRequest stripped = exchange.getRequest()
                .mutate()
                .headers(h -> {
                    h.remove(USER);
                    h.remove(TENANT);
                    h.remove(WORKSPACE);
                })
                .build();
        ServerWebExchange clean = exchange.mutate().request(stripped).build();

        // Resolve the token to a value first. Never use switchIfEmpty on the Mono<Void> of the chain:
        // it completes empty, which would run the chain a second time.
        return exchange.getPrincipal()
                .filter(JwtAuthenticationToken.class::isInstance)
                .map(p -> Optional.of(((JwtAuthenticationToken) p).getToken()))
                .defaultIfEmpty(Optional.empty())
                .flatMap(jwt ->
                        jwt.isPresent() ? withIdentity(clean, chain, jwt.get(), workspace) : chain.filter(clean));
    }

    private Mono<Void> withIdentity(ServerWebExchange exchange, GatewayFilterChain chain, Jwt jwt, String workspace) {
        if (workspace != null && !workspaces(jwt).contains(workspace)) {
            return errors.write(
                    exchange,
                    HttpStatus.FORBIDDEN,
                    "WORKSPACE_ACCESS_DENIED",
                    "You do not have access to this workspace.");
        }
        ServerHttpRequest request = exchange.getRequest()
                .mutate()
                .headers(h -> {
                    h.set(USER, jwt.getSubject());
                    String tenant = jwt.getClaimAsString("tenant_id");
                    if (tenant != null) {
                        h.set(TENANT, tenant);
                    }
                    if (workspace != null) {
                        h.set(WORKSPACE, workspace);
                    }
                })
                .build();
        return chain.filter(exchange.mutate().request(request).build());
    }

    private static List<String> workspaces(Jwt jwt) {
        Object ws = jwt.getClaims().get("ws");
        if (ws instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
