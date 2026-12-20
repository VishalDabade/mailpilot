package com.mailpilot.delivery.sender.application;

import com.mailpilot.delivery.sender.application.DomainViews.HealthItem;
import com.mailpilot.delivery.sender.application.DomainViews.HealthView;
import com.mailpilot.delivery.sender.application.DomainViews.RecordToAdd;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Will this domain's emails reach the inbox? Worked out from the last DNS check and the provider emails are
 * sent through <em>now</em>, so changing the provider changes the advice at once. Receivers (Gmail,
 * Outlook) pass DMARC when SPF or DKIM passes for the From's domain; this says which of them will, and what
 * to change when not.
 */
final class DomainHealth {

    private static final Pattern DMARC_POLICY = Pattern.compile("(?i)(?:^|;)\\s*p\\s*=\\s*([a-z]+)");

    static final String GOOD = "GOOD";
    static final String AT_RISK = "AT_RISK";
    static final String SPAM = "SPAM";
    static final String NOT_CHECKED = "NOT_CHECKED";
    static final String NO_PROVIDER = "NO_PROVIDER";

    static final String OK = "OK";
    static final String WARN = "WARN";
    static final String FAIL = "FAIL";

    private DomainHealth() {}

    /**
     * The provider the domain's emails go through now. {@code username}: what it signs in with (may be no
     * address); {@code chosen}: chosen for this domain (else the default provider).
     */
    record Provider(String name, String host, String username, boolean chosen, boolean enabled) {

        /** The default provider, switched on. */
        Provider(String name, String host, String username) {
            this(name, host, username, false, true);
        }
    }

    /**
     * What the last check found.
     *
     * @param signing DKIM selector names found in DNS (the usual ones and the one typed)
     * @param mailpilotSigns MailPilot's own DKIM record is in DNS, so MailPilot signs the domain's emails
     */
    record Found(
            String domain,
            boolean checked,
            String spfFound,
            String dmarcFound,
            List<String> signing,
            String customSelector,
            boolean mailpilotSigns) {

        /** MailPilot's own DKIM record not found. */
        // Checkstyle ParameterNumber: one parameter per field of this value; a builder would only add ceremony.
        @SuppressWarnings("checkstyle:ParameterNumber")
        Found(
                String domain,
                boolean checked,
                String spfFound,
                String dmarcFound,
                List<String> signing,
                String customSelector) {
            this(domain, checked, spfFound, dmarcFound, signing, customSelector, false);
        }
    }

    static HealthView of(Found f, Provider provider) {
        if (provider == null) {
            return new HealthView(
                    NO_PROVIDER,
                    "Add an email provider first",
                    null,
                    null,
                    false,
                    List.of(item(
                            "PROVIDER",
                            FAIL,
                            "No email provider",
                            "Emails are sent through your default email provider. Add one under Deliverability,"
                                    + " Email providers, then check this domain again.",
                            null,
                            null)));
        }
        ProviderGuides.Guide guide = ProviderGuides.forHost(provider.host());
        String providerName = guide != null ? guide.name() : provider.name();
        if (!f.checked()) {
            return new HealthView(
                    NOT_CHECKED,
                    "Not checked yet: click Check now",
                    providerName,
                    provider.host(),
                    provider.chosen(),
                    List.of());
        }
        List<HealthItem> items = new ArrayList<>();
        if (!provider.enabled()) {
            items.add(item(
                    "PROVIDER",
                    FAIL,
                    provider.name() + " is turned off",
                    "Emails from " + f.domain() + " go through " + provider.name() + ", which is turned off, so"
                            + " they fail. Turn it on under Email providers, or choose another provider for this"
                            + " domain.",
                    null,
                    null));
        }
        boolean spfRecordOk = spf(f, guide, providerName, items);
        boolean dkimOk = dkim(f, guide, providerName, items);
        // a mailbox service signing in on another domain sends with that domain as the envelope sender:
        // SPF then passes for that domain, not this one, and does not count for DMARC
        boolean otherAccount = signsInElsewhere(f, provider, guide);
        boolean spfOk = spfRecordOk && !otherAccount;
        String policy = dmarc(f, spfOk, dkimOk, items);
        account(f, provider, guide, providerName, items);

        boolean authenticates = spfOk || dkimOk;
        String verdict;
        String summary;
        if (!authenticates && ("quarantine".equals(policy) || "reject".equals(policy))) {
            verdict = SPAM;
            summary = "reject".equals(policy)
                    ? "Emails will be refused: neither SPF nor DKIM passes and your DMARC says reject"
                    : "Emails will go to spam: neither SPF nor DKIM passes and your DMARC says quarantine";
        } else if (items.stream().anyMatch(i -> FAIL.equals(i.level()))) {
            verdict = AT_RISK;
            summary = authenticates ? "Emails may go to spam: fix the red items" : "Emails will likely go to spam";
        } else {
            verdict = GOOD;
            summary = items.stream().anyMatch(i -> WARN.equals(i.level()))
                    ? "Good to send; the tips below make it better"
                    : "Good to send";
        }
        return new HealthView(verdict, summary, providerName, provider.host(), provider.chosen(), items);
    }

    // ---- SPF: may the provider's servers send for the domain?

    private static boolean spf(Found f, ProviderGuides.Guide guide, String providerName, List<HealthItem> items) {
        String include = guide == null ? null : guide.spfInclude();
        String found = f.spfFound();
        if (found == null) {
            String value = include == null
                    ? "v=spf1 include:<your provider's SPF domain> ~all"
                    : "v=spf1 include:" + include + " ~all";
            items.add(item(
                    "SPF",
                    FAIL,
                    "No SPF record",
                    "Receivers cannot tell that " + providerName + " may send for " + f.domain() + ". Add this TXT"
                            + " record." + (include == null ? " Your provider's help pages give its SPF domain." : ""),
                    new RecordToAdd("TXT", f.domain(), value),
                    null));
            return false;
        }
        String[] records = found.split(" \\| ");
        if (records.length > 1) {
            items.add(item(
                    "SPF",
                    FAIL,
                    "More than one SPF record",
                    "A domain may have only one SPF record; with two, SPF fails everywhere. Replace them with this"
                            + " one record.",
                    new RecordToAdd("TXT", f.domain(), mergedSpf(records, include)),
                    null));
            return false;
        }
        String spf = records[0];
        String lower = " " + spf.toLowerCase(Locale.ROOT) + " ";
        if (lower.contains(" +all ") || lower.trim().endsWith(" all")) {
            items.add(item(
                    "SPF",
                    FAIL,
                    "SPF allows every server",
                    "\"+all\" lets anyone send in your name, so receivers do not trust it. End the record with ~all.",
                    new RecordToAdd("TXT", f.domain(), spf.replaceAll("(?i)\\+?all\\b", "~all")),
                    null));
            return false;
        }
        if (include == null) {
            items.add(item(
                    "SPF",
                    WARN,
                    "SPF found; check it names " + providerName,
                    "MailPilot does not know " + providerName + "'s SPF domain. Make sure your record includes the"
                            + " one from your provider's help pages. Found: " + spf,
                    null,
                    null));
            return true;
        }
        if (!DomainService.spfIncludes(spf, include)) {
            items.add(item(
                    "SPF",
                    FAIL,
                    "SPF does not allow " + providerName,
                    "Your SPF record lets other servers send for " + f.domain() + ", but not " + providerName
                            + ", which sends your emails now. Change the TXT record to this (it keeps what is there).",
                    new RecordToAdd("TXT", f.domain(), DomainService.withInclude(spf, include)),
                    null));
            return false;
        }
        items.add(item("SPF", OK, "SPF allows " + providerName, "Found: " + spf, null, null));
        return true;
    }

    private static String mergedSpf(String[] records, String include) {
        List<String> mechanisms = new ArrayList<>();
        for (String r : records) {
            for (String part : r.trim().split("\\s+")) {
                String p = part.toLowerCase(Locale.ROOT);
                if (!p.equals("v=spf1") && !p.matches("[+\\-~?]?all") && !mechanisms.contains(part)) {
                    mechanisms.add(part);
                }
            }
        }
        if (include != null && !mechanisms.contains("include:" + include)) {
            mechanisms.add("include:" + include);
        }
        return "v=spf1 " + String.join(" ", mechanisms) + " ~all";
    }

    // ---- DKIM: does the provider sign with the domain's own key?

    private static boolean dkim(Found f, ProviderGuides.Guide guide, String providerName, List<HealthItem> items) {
        List<String> mine = new ArrayList<>();
        List<String> others = new ArrayList<>();
        for (String s : f.signing()) {
            ProviderGuides.Guide of = ProviderGuides.ofSelector(s);
            boolean typed = s.equalsIgnoreCase(f.customSelector() == null ? "" : f.customSelector());
            if (typed || (guide != null && of != null && of.name().equals(guide.name()))) {
                mine.add(s);
            } else {
                others.add(s + (of == null ? "" : " (" + of.name() + ")"));
            }
        }
        if (f.mailpilotSigns()) {
            items.add(item(
                    "DKIM",
                    OK,
                    "MailPilot signs every email from " + f.domain(),
                    "With the domain's own key (mailpilot._domainkey, found in DNS), whatever the provider, so"
                            + " DKIM passes for " + f.domain() + "."
                            + (mine.isEmpty() ? "" : " " + providerName + " signs as well."),
                    null,
                    null));
            return true;
        }
        String steps = guide == null
                ? "Switch DKIM signing on for " + f.domain() + " in " + providerName + " and add the record it gives"
                        + " you at your DNS host, then type its name (the part before ._domainkey) below."
                : guide.dkimSteps();
        if (!mine.isEmpty()) {
            items.add(item(
                    "DKIM",
                    OK,
                    providerName + " signs for " + f.domain(),
                    "DKIM record found: "
                            + String.join(
                                    ", ",
                                    mine.stream().map(s -> s + "._domainkey").toList()) + ".",
                    null,
                    null));
            return true;
        }
        String detail = others.isEmpty()
                ? "No DKIM record of " + providerName + " was found for " + f.domain() + ". Without it receivers"
                        + " cannot check your emails' signature, and DMARC can only pass through SPF."
                : "DKIM records were found (" + String.join(", ", others) + "), but not for " + providerName
                        + ", which sends your emails now.";
        items.add(item(
                "DKIM",
                FAIL,
                "No DKIM signature for " + f.domain(),
                detail + " Easiest, and the same for every provider: add MailPilot's DKIM record (in DNS records"
                        + " below); MailPilot then signs every email from " + f.domain() + " itself.",
                null,
                "Or switch DKIM on at " + providerName + ": " + steps));
        return false;
    }

    // ---- DMARC: what receivers do when both fail

    private static String dmarc(Found f, boolean spfOk, boolean dkimOk, List<HealthItem> items) {
        String found = f.dmarcFound();
        String suggested = "v=DMARC1; p=none; rua=mailto:dmarc@" + f.domain();
        if (found == null) {
            items.add(item(
                    "DMARC",
                    FAIL,
                    "No DMARC record",
                    "Gmail and Yahoo expect a DMARC record from bulk senders. Start with p=none (reports only).",
                    new RecordToAdd("TXT", "_dmarc." + f.domain(), suggested),
                    null));
            return null;
        }
        Matcher m = DMARC_POLICY.matcher(found);
        String policy = m.find() ? m.group(1).toLowerCase(Locale.ROOT) : "none";
        boolean passes = spfOk || dkimOk;
        switch (policy) {
            case "quarantine", "reject" -> {
                if (passes) {
                    items.add(item(
                            "DMARC",
                            OK,
                            "DMARC p=" + policy + " protects your domain",
                            "Emails pass through " + (dkimOk ? "DKIM" : "SPF") + ". Found: " + found,
                            null,
                            null));
                } else {
                    items.add(item(
                            "DMARC",
                            FAIL,
                            "DMARC p=" + policy + ": your emails "
                                    + ("reject".equals(policy) ? "will be refused" : "go to spam"),
                            "Neither SPF nor DKIM passes for " + f.domain() + ", so receivers follow p=" + policy
                                    + ". Fix SPF or DKIM above (DKIM is best). Found: " + found,
                            null,
                            null));
                }
            }
            default ->
                items.add(item(
                        "DMARC",
                        WARN,
                        "DMARC p=none: reports only",
                        (passes
                                        ? "Your emails pass. Once they have passed for a few weeks, p=quarantine stops others"
                                                + " sending in your name."
                                        : "Emails still arrive, but failing SPF and DKIM makes spam likely. Fix those"
                                                + " first.")
                                + " Found: " + found,
                        passes
                                ? new RecordToAdd(
                                        "TXT",
                                        "_dmarc." + f.domain(),
                                        found.replaceAll("(?i)p\\s*=\\s*none", "p=quarantine"))
                                : null,
                        null));
        }
        return policy;
    }

    // ---- the provider's account: mailbox services send as the mailbox they sign in with

    private static boolean signsInElsewhere(Found f, Provider provider, ProviderGuides.Guide guide) {
        String user = provider.username();
        if (guide == null || !guide.mailbox() || user == null || !user.contains("@")) {
            return false;
        }
        String userDomain = user.substring(user.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        return !userDomain.equals(f.domain()) && !userDomain.endsWith("." + f.domain());
    }

    private static void account(
            Found f, Provider provider, ProviderGuides.Guide guide, String providerName, List<HealthItem> items) {
        if (!signsInElsewhere(f, provider, guide)) {
            return;
        }
        String user = provider.username();
        String userDomain = user.substring(user.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
        items.add(item(
                "ACCOUNT",
                WARN,
                providerName + " signs in as " + user,
                providerName + " sends as the mailbox it signs in with. To send from " + f.domain()
                        + ", the From must be an alias of that mailbox (\"Send as\" permission) and " + f.domain()
                        + " must be added to " + providerName + "; otherwise it may refuse the emails or send"
                        + " them as " + userDomain + ". SPF then passes for " + userDomain + ", not " + f.domain()
                        + ", so only DKIM can make DMARC pass. Simplest: add a"
                        + " provider that signs in with a mailbox on " + f.domain() + ".",
                null,
                null));
    }

    private static HealthItem item(
            String key, String level, String title, String detail, RecordToAdd record, String steps) {
        return new HealthItem(key, level, title, detail, record, steps);
    }
}
