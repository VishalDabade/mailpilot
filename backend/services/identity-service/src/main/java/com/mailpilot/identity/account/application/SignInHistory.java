package com.mailpilot.identity.account.application;

import com.mailpilot.common.web.error.Exceptions.NotFoundException;
import com.mailpilot.identity.account.application.AccessViews.SignInView;
import com.mailpilot.identity.account.domain.SignInEvent;
import com.mailpilot.identity.account.domain.SignInEvent.Outcome;
import com.mailpilot.identity.account.domain.SignInEventRepository;
import com.mailpilot.identity.account.domain.UserAccount;
import com.mailpilot.identity.account.domain.UserAccountRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Who signed in when and from where, what failed, and sign-outs. Unknown email addresses are never stored. */
@Service
public class SignInHistory {

    /** Kept this long. */
    static final Duration RETENTION = Duration.ofDays(180);

    /** An attacker cannot fill the table: failures of one account kept per hour. */
    static final int MAX_FAILURES_PER_HOUR = 30;

    private static final Logger log = LoggerFactory.getLogger(SignInHistory.class);
    private static final Sort LATEST_FIRST = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));

    private final SignInEventRepository events;
    private final UserAccountRepository users;
    private final Clock clock;

    public SignInHistory(SignInEventRepository events, UserAccountRepository users, Clock clock) {
        this.events = events;
        this.users = users;
        this.clock = clock;
    }

    /** Where a request came from. */
    public record Origin(String ip, String userAgent) {}

    @Transactional
    public void succeeded(UUID userId, Origin from) {
        events.save(new SignInEvent(userId, Outcome.SUCCESS, from.ip(), from.userAgent(), now()));
    }

    @Transactional
    public void signedOut(UUID userId, Origin from) {
        events.save(new SignInEvent(userId, Outcome.SIGN_OUT, from.ip(), from.userAgent(), now()));
    }

    @Transactional
    public void failed(String email, Outcome outcome, Origin from) {
        users.findByEmail(UserAccount.normalizeEmail(email)).ifPresent(u -> {
            Instant now = now();
            long recent = events.countByUserIdAndOutcomeInAndOccurredAtAfter(
                    u.getId(), Outcome.FAILURES, now.minus(Duration.ofHours(1)));
            if (recent < MAX_FAILURES_PER_HOUR) {
                events.save(new SignInEvent(u.getId(), outcome, from.ip(), from.userAgent(), now));
            }
        });
    }

    /** The caller's own history, latest first. */
    @Transactional(readOnly = true)
    public Page<SignInView> own(UUID userId, int page, int size) {
        return events.findByUserId(userId, PageRequest.of(page, size, LATEST_FIRST))
                .map(SignInHistory::view);
    }

    /** One user's history (admins). */
    @Transactional(readOnly = true)
    public Page<SignInView> of(UUID userId, int page, int size) {
        if (!users.existsById(userId)) {
            throw new NotFoundException(UserAdminService.USER_NOT_FOUND, "User not found");
        }
        return own(userId, page, size);
    }

    /** Everyone's history (admins), latest first. */
    @Transactional(readOnly = true)
    public Page<SignInView> all(int page, int size) {
        Page<SignInEvent> found = events.findAll(PageRequest.of(page, size, LATEST_FIRST));
        Map<UUID, UserAccount> people = new HashMap<>();
        users.findAllById(
                        found.getContent().stream().map(SignInEvent::getUserId).collect(Collectors.toSet()))
                .forEach(u -> people.put(u.getId(), u));
        return found.map(e -> {
            UserAccount u = people.get(e.getUserId());
            return view(e, u == null ? null : u.getName(), u == null ? null : u.getEmail());
        });
    }

    @Transactional
    public void removeOld() {
        int removed = events.deleteOlderThan(now().minus(RETENTION));
        if (removed > 0) {
            log.info("{} old sign-in record(s) removed", removed);
        }
    }

    private static SignInView view(SignInEvent e) {
        return view(e, null, null);
    }

    private static SignInView view(SignInEvent e, String userName, String userEmail) {
        return new SignInView(
                e.getId(),
                e.getUserId(),
                userName,
                userEmail,
                e.getOccurredAt(),
                e.getOutcome().name(),
                e.getIp(),
                e.getUserAgent());
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
