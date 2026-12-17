package com.mailpilot.delivery.sender.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DomainRulesTest {

    @Test
    void domainNamesAreCleanedUp() {
        assertThat(DomainService.domainName(" HTTPS://www.Acme.com/path?x=1 ")).isEqualTo("www.acme.com");
        assertThat(DomainService.domainName("news@acme.co.uk")).isEqualTo("acme.co.uk");
        assertThat(DomainService.domainName("bücher.example")).isEqualTo("xn--bcher-kva.example");
        assertThatThrownBy(() -> DomainService.domainName("acme")).hasMessageContaining("not a domain");
        assertThatThrownBy(() -> DomainService.domainName("-acme.com")).hasMessageContaining("not a domain");
        assertThatThrownBy(() -> DomainService.domainName("10.0.0.1")).hasMessageContaining("not a domain");
    }

    @Test
    void spfAdviceKeepsWhatIsThere() {
        assertThat(DomainService.withInclude("v=spf1 mx ~all", "amazonses.com"))
                .isEqualTo("v=spf1 mx include:amazonses.com ~all");
        assertThat(DomainService.withInclude("v=spf1 mx", "amazonses.com"))
                .isEqualTo("v=spf1 mx include:amazonses.com");
        assertThat(DomainService.spfIncludes("v=spf1 include:AmazonSES.com -all", "amazonses.com"))
                .isTrue();
        assertThat(DomainService.spfIncludes("v=spf1 include:amazonses.com.evil -all", "amazonses.com"))
                .isFalse();
    }

    @Test
    void knownProvidersHaveTheirSpfInclude() {
        assertThat(SpfIncludes.forHost("email-smtp.eu-west-1.amazonaws.com")).isEqualTo("amazonses.com");
        assertThat(SpfIncludes.forHost("smtp.gmail.com")).isEqualTo("_spf.google.com");
        assertThat(SpfIncludes.forHost("smtp-relay.brevo.com")).isEqualTo("spf.brevo.com");
        assertThat(SpfIncludes.forHost("smtp.zoho.in")).isEqualTo("zohomail.in");
        assertThat(SpfIncludes.forHost("localhost")).isNull();
    }

    @Test
    void dkimKeysAreReadWithoutSpacesOrQuotes() {
        assertThat(DomainService.dkimKeyOf("v=DKIM1; k=rsa; p=MIIB abc\"def")).isEqualTo("MIIBabcdef");
        assertThat(DomainService.dkimKeyOf("v=DKIM1; k=rsa")).isEmpty();
    }
}
