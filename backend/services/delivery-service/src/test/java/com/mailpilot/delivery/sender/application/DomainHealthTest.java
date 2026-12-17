package com.mailpilot.delivery.sender.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.mailpilot.delivery.sender.application.DomainViews.HealthItem;
import com.mailpilot.delivery.sender.application.DomainViews.HealthView;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Will a domain's emails reach the inbox through the provider used now, and what to change. */
class DomainHealthTest {

    private static final DomainHealth.Provider OFFICE =
            new DomainHealth.Provider("Office", "smtp.office365.com", "news@example.com");
    private static final DomainHealth.Provider HOSTINGER =
            new DomainHealth.Provider("Hostinger", "smtp.hostinger.com", "news@example.com");

    private static DomainHealth.Found found(String spf, String dmarc, List<String> signing) {
        return new DomainHealth.Found("example.com", true, spf, dmarc, signing, null);
    }

    private static HealthItem item(HealthView h, String key) {
        return h.items().stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void spfForAnotherProviderAndNoDkimIsAtRisk() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:_spf.mail.hostinger.com ~all", "v=DMARC1; p=none", List.of()), OFFICE);

        assertThat(h.verdict()).isEqualTo(DomainHealth.AT_RISK);
        assertThat(h.providerName()).isEqualTo("Microsoft 365");
        HealthItem spf = item(h, "SPF");
        assertThat(spf.level()).isEqualTo(DomainHealth.FAIL);
        assertThat(spf.title()).isEqualTo("SPF does not allow Microsoft 365");
        assertThat(spf.record().value())
                .isEqualTo("v=spf1 include:_spf.mail.hostinger.com include:spf.protection.outlook.com ~all");
        HealthItem dkim = item(h, "DKIM");
        assertThat(dkim.level()).isEqualTo(DomainHealth.FAIL);
        assertThat(dkim.steps()).contains("selector1._domainkey", "Microsoft Defender");
        assertThat(item(h, "DMARC").level()).isEqualTo(DomainHealth.WARN);
    }

    @Test
    void quarantineWithoutSpfOrDkimGoesToSpam() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:_spf.mail.hostinger.com ~all", "v=DMARC1; p=quarantine; pct=100", List.of()),
                OFFICE);

        assertThat(h.verdict()).isEqualTo(DomainHealth.SPAM);
        assertThat(h.summary()).contains("spam");
        assertThat(item(h, "DMARC").title()).contains("go to spam");
    }

    @Test
    void theProvidersOwnDkimAndSpfMakeItGood() {
        HealthView h = DomainHealth.of(
                found(
                        "v=spf1 include:spf.protection.outlook.com -all",
                        "v=DMARC1; p=quarantine",
                        List.of("selector1", "selector2")),
                OFFICE);

        assertThat(h.verdict()).isEqualTo(DomainHealth.GOOD);
        assertThat(item(h, "DKIM").title()).isEqualTo("Microsoft 365 signs for example.com");
    }

    @Test
    void dkimOfAnotherProviderDoesNotCount() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:_spf.mail.hostinger.com ~all", "v=DMARC1; p=none", List.of("selector1")),
                HOSTINGER);

        HealthItem dkim = item(h, "DKIM");
        assertThat(dkim.level()).isEqualTo(DomainHealth.FAIL);
        assertThat(dkim.detail()).contains("selector1 (Microsoft 365)", "not for Hostinger");
        assertThat(item(h, "SPF").level()).isEqualTo(DomainHealth.OK);
    }

    @Test
    void aTypedSelectorCountsForAnyProvider() {
        HealthView h = DomainHealth.of(
                new DomainHealth.Found(
                        "example.com",
                        true,
                        "v=spf1 include:amazonses.com ~all",
                        "v=DMARC1; p=reject",
                        List.of("abc123token"),
                        "abc123token"),
                new DomainHealth.Provider("SES", "email-smtp.eu-west-1.amazonaws.com", "AKIAEXAMPLE"));

        assertThat(h.verdict()).isEqualTo(DomainHealth.GOOD);
        assertThat(item(h, "DKIM").level()).isEqualTo(DomainHealth.OK);
    }

    @Test
    void aMailboxProviderSigningInOnAnotherDomainIsWarned() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:spf.protection.outlook.com ~all", "v=DMARC1; p=none", List.of("selector1")),
                new DomainHealth.Provider("Office", "smtp.office365.com", "team@other.example"));

        HealthItem account = item(h, "ACCOUNT");
        assertThat(account.level()).isEqualTo(DomainHealth.WARN);
        assertThat(account.title()).isEqualTo("Microsoft 365 signs in as team@other.example");
    }

    @Test
    void spfOfAMailboxOnAnotherDomainDoesNotSaveDmarc() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:spf.protection.outlook.com -all", "v=DMARC1; p=quarantine", List.of()),
                new DomainHealth.Provider("Office", "smtp.office365.com", "team@other.example"));

        assertThat(item(h, "SPF").level()).as("the record itself is right").isEqualTo(DomainHealth.OK);
        assertThat(h.verdict()).isEqualTo(DomainHealth.SPAM);
    }

    @Test
    void missingRecordsGetReadyToCopyValues() {
        HealthView h = DomainHealth.of(found(null, null, List.of()), HOSTINGER);

        assertThat(item(h, "SPF").record().value()).isEqualTo("v=spf1 include:_spf.mail.hostinger.com ~all");
        assertThat(item(h, "DMARC").record().host()).isEqualTo("_dmarc.example.com");
        assertThat(h.verdict()).isEqualTo(DomainHealth.AT_RISK);
    }

    @Test
    void twoSpfRecordsAreMergedIntoOne() {
        HealthView h = DomainHealth.of(
                found("v=spf1 include:a.example ~all | v=spf1 include:b.example -all", null, List.of()), HOSTINGER);

        assertThat(item(h, "SPF").record().value())
                .isEqualTo("v=spf1 include:a.example include:b.example include:_spf.mail.hostinger.com ~all");
    }

    @Test
    void withoutAProviderOrACheckThereIsNothingToJudge() {
        assertThat(DomainHealth.of(found(null, null, List.of()), null).verdict())
                .isEqualTo(DomainHealth.NO_PROVIDER);
        assertThat(DomainHealth.of(new DomainHealth.Found("example.com", false, null, null, List.of(), null), OFFICE)
                        .verdict())
                .isEqualTo(DomainHealth.NOT_CHECKED);
    }

    @Test
    void hostingerIsKnown() {
        assertThat(SpfIncludes.forHost("smtp.hostinger.com")).isEqualTo("_spf.mail.hostinger.com");
    }
}
