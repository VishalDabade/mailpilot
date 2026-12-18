package com.mailpilot.delivery.sender.application;

import com.mailpilot.common.crypto.EnvelopeEncryptor;
import com.mailpilot.delivery.provider.application.FromDomains;
import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import com.mailpilot.delivery.sender.domain.SendingDomain;
import com.mailpilot.delivery.sender.domain.SendingDomainRepository;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Per sending domain: the provider its emails go through and the DKIM key MailPilot signs them with. A
 * domain's key never changes, so a decrypted key is kept in memory; whether to sign is read each time (only
 * while the domain's MailPilot DKIM record is in DNS, so a missing record never gives a failing signature).
 */
@Service
public class SendingDomainRouting implements FromDomains {

    private static final Logger LOG = LoggerFactory.getLogger(SendingDomainRouting.class);

    private final SendingDomainRepository domains;
    private final EnvelopeEncryptor crypto;
    private final Map<UUID, PrivateKey> keys = new ConcurrentHashMap<>();

    public SendingDomainRouting(SendingDomainRepository domains, EnvelopeEncryptor crypto) {
        this.domains = domains;
        this.crypto = crypto;
    }

    @Override
    @Transactional(readOnly = true)
    public UUID providerFor(String fromEmail) {
        return domainOf(fromEmail).map(SendingDomain::getProviderId).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DkimKey> dkimFor(String fromEmail) {
        return domainOf(fromEmail)
                .filter(d -> Boolean.TRUE.equals(d.getDkimOk()))
                .flatMap(d -> key(d).map(k -> new DkimKey(d.getName(), d.getDkimSelector(), k)));
    }

    private Optional<SendingDomain> domainOf(String email) {
        if (email == null || email.indexOf('@') < 0) {
            return Optional.empty();
        }
        String domain = email.substring(email.lastIndexOf('@') + 1).trim().toLowerCase(Locale.ROOT);
        return domains.findByName(domain);
    }

    private Optional<PrivateKey> key(SendingDomain d) {
        try {
            return Optional.of(keys.computeIfAbsent(d.getId(), id -> decrypt(d)));
        } catch (IllegalStateException e) {
            // never stops an email: it goes out unsigned, as before
            LOG.warn("The DKIM key of {} could not be read; sending unsigned", d.getName(), e);
            return Optional.empty();
        }
    }

    private PrivateKey decrypt(SendingDomain d) {
        try {
            byte[] der = crypto.decrypt(d.getDkimPrivateKeyEnc(), DomainService.DKIM_KEY_CONTEXT + d.getId());
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalStateException("DKIM key of " + d.getName() + " unreadable", e);
        }
    }
}
