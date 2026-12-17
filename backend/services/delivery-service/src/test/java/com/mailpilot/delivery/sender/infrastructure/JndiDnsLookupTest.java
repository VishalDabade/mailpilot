package com.mailpilot.delivery.sender.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JndiDnsLookupTest {

    @Test
    void splitTxtStringsAreJoined() {
        assertThat(JndiDnsLookup.joined("\"v=DKIM1; k=rsa; p=MIIBIj\" \"ANBgkq\""))
                .isEqualTo("v=DKIM1; k=rsa; p=MIIBIjANBgkq");
        assertThat(JndiDnsLookup.joined("\"say \\\"hi\\\"\"")).isEqualTo("say \"hi\"");
        assertThat(JndiDnsLookup.joined("v=spf1 -all")).isEqualTo("v=spf1 -all");
    }
}
