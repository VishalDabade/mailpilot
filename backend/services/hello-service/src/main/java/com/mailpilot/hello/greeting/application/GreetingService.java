package com.mailpilot.hello.greeting.application;

import com.mailpilot.common.audit.AuditRecorder;
import com.mailpilot.common.events.OutboxEventPublisher;
import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.hello.greeting.domain.Greeting;
import com.mailpilot.hello.greeting.domain.GreetingRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Use cases for greetings. Tenant filtering is automatic (Hibernate {@code @TenantId}). */
@Service
public class GreetingService {

    /** Domain event published when a greeting is created (sample of the outbox pattern). */
    public static final String GREETING_CREATED = "GreetingCreated";

    private final GreetingRepository greetings;
    private final OutboxEventPublisher events;
    private final AuditRecorder audit;

    public GreetingService(GreetingRepository greetings, OutboxEventPublisher events, AuditRecorder audit) {
        this.greetings = greetings;
        this.events = events;
        this.audit = audit;
    }

    @Transactional
    public GreetingView create(String message) {
        Greeting greeting = greetings.save(new Greeting(message.strip()));
        events.publish(GREETING_CREATED, 1, "Greeting", greeting.getId(), new GreetingCreated(greeting.getId()));
        audit.record(
                "hello.greeting.created",
                "Greeting",
                greeting.getId(),
                java.util.Map.of("message", greeting.getMessage()));
        return GreetingView.of(greeting);
    }

    /** Payload of {@link #GREETING_CREATED}: ids only, consumers fetch more if they need it. */
    public record GreetingCreated(UUID greetingId) {}

    @Transactional(readOnly = true)
    public Page<GreetingView> list(Pageable pageable) {
        return greetings.findAll(pageable).map(GreetingView::of);
    }

    @Transactional(readOnly = true)
    public GreetingView get(UUID id) {
        return greetings
                .findById(id)
                .map(GreetingView::of)
                .orElseThrow(() -> new NotFoundException("Greeting not found."));
    }

    public record GreetingView(UUID id, String message, Instant createdAt, Long version) {
        static GreetingView of(Greeting g) {
            return new GreetingView(g.getId(), g.getMessage(), g.getCreatedAt(), g.getVersion());
        }
    }
}
