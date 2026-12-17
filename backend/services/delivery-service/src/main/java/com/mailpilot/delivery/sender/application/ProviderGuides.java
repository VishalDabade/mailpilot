package com.mailpilot.delivery.sender.application;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a known email provider needs in a sending domain's DNS: its SPF {@code include:}, the DKIM selector
 * names it usually signs with, and where its own DKIM setup is. Selector names are only the usual ones: a
 * domain may use another (the person can type it), so a name not found is advice, never proof.
 */
final class ProviderGuides {

    private ProviderGuides() {}

    /**
     * @param name what people call it
     * @param mailbox a mailbox service (Microsoft 365, Google, Hostinger, Zoho): it sends as the mailbox it
     *     signs in with, so the From should be that mailbox or an alias of it
     * @param spfInclude its SPF include, or null when not known
     * @param dkimSelectors the selector names it usually signs with (may be empty: names differ per account)
     * @param dkimSteps where to switch its DKIM signing on
     */
    record Guide(String name, boolean mailbox, String spfInclude, List<String> dkimSelectors, String dkimSteps) {}

    static final Guide MICROSOFT = new Guide(
            "Microsoft 365",
            true,
            "spf.protection.outlook.com",
            List.of("selector1", "selector2"),
            "The domain must be added to Microsoft 365 first (Microsoft 365 admin center, Settings, Domains)."
                    + " Then open the Microsoft Defender portal, Email & collaboration, Policies & rules, Threat"
                    + " policies, Email authentication settings, DKIM; choose the domain, add the two CNAME records"
                    + " it shows (selector1._domainkey and selector2._domainkey) at your DNS host, and switch on"
                    + " \"Sign messages for this domain with DKIM signatures\".");

    static final Guide GOOGLE = new Guide(
            "Google Workspace",
            true,
            "_spf.google.com",
            List.of("google"),
            "Google Admin console, Apps, Google Workspace, Gmail, Authenticate email: choose the domain, Generate"
                    + " new record, add the TXT record it shows (google._domainkey) at your DNS host, then click"
                    + " Start authentication.");

    static final Guide HOSTINGER = new Guide(
            "Hostinger",
            true,
            "_spf.mail.hostinger.com",
            List.of("hostingermail-a", "hostingermail-b", "hostingermail-c"),
            "Hostinger hPanel, Emails, choose the domain, DNS settings (or Connect domain): add the DKIM records"
                    + " Hostinger shows at your DNS host. Domains on Hostinger's own nameservers usually get them"
                    + " automatically.");

    static final Guide ZOHO = new Guide(
            "Zoho Mail",
            true,
            null,
            List.of("zmail", "zoho"),
            "Zoho Mail Admin Console, Domains, choose the domain, Email configuration, DKIM: add a selector, add"
                    + " the TXT record it shows at your DNS host, then Verify and switch it on.");

    static final Guide SES = new Guide(
            "Amazon SES",
            false,
            "amazonses.com",
            List.of(),
            "Amazon SES console, Identities, choose the domain (create it if needed), Authentication, Easy DKIM:"
                    + " add the three CNAME records it shows at your DNS host. Their names differ per account: type"
                    + " one of them (the part before ._domainkey) below so MailPilot can check it.");

    static final Guide SENDGRID = new Guide(
            "SendGrid",
            false,
            "sendgrid.net",
            List.of("s1", "s2"),
            "SendGrid, Settings, Sender Authentication, Authenticate your domain: add the CNAME records it shows"
                    + " (s1._domainkey and s2._domainkey) at your DNS host, then Verify.");

    static final Guide BREVO = new Guide(
            "Brevo",
            false,
            "spf.brevo.com",
            List.of("brevo1", "brevo2", "mail"),
            "Brevo, Senders, Domains & Dedicated IPs, Domains: Authenticate the domain and add the records it shows"
                    + " at your DNS host.");

    static final Guide MAILGUN = new Guide(
            "Mailgun",
            false,
            "mailgun.org",
            List.of(),
            "Mailgun, Sending, Domains, choose the domain, DNS records: add the DKIM TXT record it shows. Type its"
                    + " name (the part before ._domainkey) below so MailPilot can check it.");

    static final Guide POSTMARK = new Guide(
            "Postmark",
            false,
            "spf.mtasv.net",
            List.of(),
            "Postmark, Sender Signatures, Domains, choose the domain, DNS settings: add the DKIM record it shows."
                    + " Type its name (the part before ._domainkey) below so MailPilot can check it.");

    static final Guide MAILJET = new Guide(
            "Mailjet",
            false,
            "spf.mailjet.com",
            List.of("mailjet"),
            "Mailjet, Account settings, Domains and senders, choose the domain, Authenticate: add the DKIM record it"
                    + " shows at your DNS host.");

    static final Guide SPARKPOST = new Guide(
            "SparkPost",
            false,
            "sparkpostmail.com",
            List.of(),
            "SparkPost, Configuration, Domains, choose the sending domain: add the DKIM TXT record it shows. Type"
                    + " its name (the part before ._domainkey) below so MailPilot can check it.");

    private static final List<Guide> ALL =
            List.of(MICROSOFT, GOOGLE, HOSTINGER, ZOHO, SES, SENDGRID, BREVO, MAILGUN, POSTMARK, MAILJET, SPARKPOST);

    /** The guide for a provider's SMTP host; null when MailPilot does not know it. */
    static Guide forHost(String host) {
        if (host == null) {
            return null;
        }
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals("smtp.office365.com") || h.endsWith(".outlook.com") || h.endsWith(".office365.com")) {
            return MICROSOFT;
        }
        if (h.equals("smtp.gmail.com") || h.equals("smtp-relay.gmail.com") || h.endsWith(".google.com")) {
            return GOOGLE;
        }
        if (h.endsWith("hostinger.com") || h.endsWith("hostinger.in")) {
            return HOSTINGER;
        }
        if (h.startsWith("smtp.zoho.") || h.startsWith("smtppro.zoho.")) {
            String tld = h.substring(h.lastIndexOf('.') + 1);
            return new Guide(ZOHO.name(), true, "zohomail." + tld, ZOHO.dkimSelectors(), ZOHO.dkimSteps());
        }
        if (h.endsWith(".amazonaws.com")) {
            return SES;
        }
        if (h.endsWith("sendgrid.net")) {
            return SENDGRID;
        }
        if (h.endsWith("brevo.com") || h.endsWith("sendinblue.com")) {
            return BREVO;
        }
        if (h.endsWith("mailgun.org")) {
            return MAILGUN;
        }
        if (h.endsWith("postmarkapp.com")) {
            return POSTMARK;
        }
        if (h.endsWith("mailjet.com")) {
            return MAILJET;
        }
        if (h.endsWith("sparkpostmail.com")) {
            return SPARKPOST;
        }
        return null;
    }

    /** The provider a selector name usually belongs to, or null. */
    static Guide ofSelector(String selector) {
        for (Guide g : ALL) {
            if (g.dkimSelectors().contains(selector)) {
                return g;
            }
        }
        return null;
    }

    /** Every usual selector name, each once: the DKIM names a check looks at. */
    static Set<String> allSelectors() {
        Set<String> out = new LinkedHashSet<>();
        ALL.forEach(g -> out.addAll(g.dkimSelectors()));
        return out;
    }
}
