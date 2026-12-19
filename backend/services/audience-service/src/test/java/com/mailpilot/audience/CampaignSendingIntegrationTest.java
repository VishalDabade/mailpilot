package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.audience.campaign.application.CampaignRecipients;
import com.mailpilot.common.crypto.UnsubscribeTokens;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/** Sending (D-04): who a campaign goes to, handed over in batches, and the unsubscribe link. */
class CampaignSendingIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";

    @Autowired
    private CampaignRecipients recipients;

    private String contact(String name) throws Exception {
        return call(
                        withJson(
                                post(BASE + "/contacts").header("Authorization", token()),
                                newContact(Map.of("email", email(name), "firstName", name, "company", "Send Co"))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private List<JsonNode> resolved(UUID sendId) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        for (String p : jdbc.queryForList(
                "select payload::text from audience_outbox_event where event_type = ? order by occurred_at, id",
                String.class,
                CampaignRecipients.RESOLVED)) {
            JsonNode n = json.readTree(p);
            if (n.path("sendId").asText().equals(sendId.toString())) {
                out.add(n);
            }
        }
        return out;
    }

    @Test
    void recipientsAreHandedOverInBatchesAndCanUnsubscribe() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String a = contact("a" + run);
        String b = contact("b" + run);
        contact("c" + run);
        String list = call(
                        withJson(post(BASE + "/lists").header("Authorization", token()), Map.of("name", "Send " + run)),
                        201)
                .path("data")
                .path("id")
                .asText();
        call(
                withJson(
                        post(BASE + "/lists/" + list + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", List.of(a, b))),
                200);

        UUID sendId = UUID.randomUUID();
        UUID campaignId = UUID.randomUUID();
        recipients.resolve(new CampaignRecipients.SendRequested(
                sendId,
                campaignId,
                "Spring news",
                null,
                new CampaignRecipients.Audience(List.of(UUID.fromString(list)), null, null, null, null, null)));
        List<JsonNode> batches = resolved(sendId);
        assertThat(batches).hasSize(2);
        JsonNode first = batches.get(0);
        assertThat(first.path("last").asBoolean()).isFalse();
        assertThat(first.path("recipients").size()).isEqualTo(2);
        assertThat(first.path("recipients").findValuesAsText("contactId")).containsExactlyInAnyOrder(a, b);
        assertThat(first.path("recipients").get(0).path("company").asText()).isEqualTo("Send Co");
        assertThat(first.path("recipients").get(0).path("lists").get(0).asText())
                .isEqualTo(list);
        assertThat(batches.get(1).path("last").asBoolean()).isTrue();
        assertThat(batches.get(1).path("total").asInt()).isEqualTo(2);
        // T-04: the campaign and who was sent it are kept for engagement conditions in segments
        assertThat(jdbc.queryForObject("select name from engagement_campaign where id = ?", String.class, campaignId))
                .isEqualTo("Spring news");
        assertThat(jdbc.queryForList(
                        "select cast(contact_id as text) from contact_campaign where campaign_id = ?",
                        String.class,
                        campaignId))
                .containsExactlyInAnyOrder(a, b);

        // a list that is gone: the send fails with the reason
        UUID broken = UUID.randomUUID();
        recipients.resolve(new CampaignRecipients.SendRequested(
                broken,
                campaignId,
                "Spring news",
                null,
                new CampaignRecipients.Audience(List.of(UUID.randomUUID()), null, null, null, null, null)));
        JsonNode error = resolved(broken).get(0);
        assertThat(error.path("last").asBoolean()).isTrue();
        assertThat(error.path("error").asText()).isNotBlank();

        // the unsubscribe link: a page with a button, then unsubscribed (no sign-in)
        String token =
                new UnsubscribeTokens("local-dev-unsubscribe-link-secret").create(UUID.fromString(a), campaignId);
        MvcResult page = mvc.perform(get("/unsubscribe/" + token)).andReturn();
        assertThat(page.getResponse().getStatus()).isEqualTo(200);
        assertThat(page.getResponse().getContentAsString())
                .contains("<form method=\"post\"")
                .contains("Unsubscribe");
        assertThat(jdbc.queryForObject("select status from contact where id = cast(? as uuid)", String.class, a))
                .as("opening the page changes nothing")
                .isEqualTo("SUBSCRIBED");
        MvcResult done = mvc.perform(post("/unsubscribe/" + token)
                        .contentType("application/x-www-form-urlencoded")
                        .content("List-Unsubscribe=One-Click"))
                .andReturn();
        assertThat(done.getResponse().getStatus()).isEqualTo(200);
        assertThat(done.getResponse().getContentAsString()).contains("You are unsubscribed");
        assertThat(jdbc.queryForObject("select status from contact where id = cast(? as uuid)", String.class, a))
                .isEqualTo("UNSUBSCRIBED");
        assertThat(jdbc.queryForObject(
                        "select reason from contact_status_change where contact_id = cast(? as uuid) order by changed_at desc limit 1",
                        String.class,
                        a))
                .contains("unsubscribe link");
        assertThat(mvc.perform(post("/unsubscribe/" + token))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(200);
        assertThat(mvc.perform(get("/unsubscribe/" + token.substring(0, token.length() - 3) + "abc"))
                        .andReturn()
                        .getResponse()
                        .getStatus())
                .isEqualTo(404);

        // an unsubscribed contact no longer receives
        UUID again = UUID.randomUUID();
        recipients.resolve(new CampaignRecipients.SendRequested(
                again,
                campaignId,
                "Spring news",
                null,
                new CampaignRecipients.Audience(List.of(UUID.fromString(list)), null, null, null, null, null)));
        assertThat(resolved(again).get(0).path("recipients").findValuesAsText("contactId"))
                .containsExactly(b);
    }
}
