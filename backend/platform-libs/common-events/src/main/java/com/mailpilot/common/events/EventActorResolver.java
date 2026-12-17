package com.mailpilot.common.events;

import java.util.Optional;
import java.util.UUID;

/**
 * Who caused an event. common-audit provides the implementation (its {@code ActorContext}); without
 * it events carry no actor. Kept as an SPI so common-events does not depend on common-audit.
 */
@FunctionalInterface
public interface EventActorResolver {

    Optional<UUID> currentActor();
}
