package com.mailpilot.common.test;

import com.mailpilot.common.events.EventEnvelope;
import com.mailpilot.common.events.EventTransport;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** In-memory {@link EventTransport} for tests: records what the outbox relay sends, can simulate a broker outage. */
public class RecordingEventTransport implements EventTransport {

    private final List<EventEnvelope> sent = new CopyOnWriteArrayList<>();
    private volatile boolean brokerDown;

    @Override
    public void send(EventEnvelope envelope) {
        if (brokerDown) {
            throw new IllegalStateException("broker unavailable (simulated)");
        }
        sent.add(envelope);
    }

    public List<EventEnvelope> sent() {
        return List.copyOf(sent);
    }

    public void brokerDown(boolean down) {
        this.brokerDown = down;
    }

    public void clear() {
        sent.clear();
        brokerDown = false;
    }
}
