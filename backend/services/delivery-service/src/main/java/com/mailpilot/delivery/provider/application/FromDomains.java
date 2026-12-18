package com.mailpilot.delivery.provider.application;

import com.mailpilot.delivery.provider.application.MailGateway.DkimKey;
import java.util.Optional;
import java.util.UUID;

/**
 * What the domain of a From address decides when an email goes out (kept by the sending domains): which
 * provider it goes through, and the DKIM key MailPilot signs it with.
 */
public interface FromDomains {

    /** The provider the From's domain sends through; null: the default provider. */
    UUID providerFor(String fromEmail);

    /** The key to sign with, when the From's domain is added and its MailPilot DKIM record is in DNS. */
    Optional<DkimKey> dkimFor(String fromEmail);
}
