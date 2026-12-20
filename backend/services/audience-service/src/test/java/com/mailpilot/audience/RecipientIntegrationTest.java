package com.mailpilot.audience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.mailpilot.common.test.security.TestJwt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The recipient picker: contacts of the chosen lists and groups once each, excluded lists and groups
 * winning, only subscribed contacts, the preview, the checks and scope; and group and list overviews.
 */
class RecipientIntegrationTest extends AudienceIntegrationTest {

    private static final String BASE = "/api/v1/audience";

    private String contact(String token, String name) throws Exception {
        return call(
                        withJson(
                                post(BASE + "/contacts").header("Authorization", token),
                                newContact(Map.of("email", email(name), "company", "Picker Co"))),
                        201)
                .path("data")
                .path("id")
                .asText();
    }

    private String create(String what, String name) throws Exception {
        return call(withJson(post(BASE + "/" + what).header("Authorization", token()), Map.of("name", name)), 201)
                .path("data")
                .path("id")
                .asText();
    }

    private void add(String what, String id, List<String> contactIds) throws Exception {
        call(
                withJson(
                        post(BASE + "/" + what + "/" + id + "/contacts").header("Authorization", token()),
                        Map.of("contactIds", contactIds)),
                200);
    }

    private JsonNode count(String token, Map<String, Object> selection, int status) throws Exception {
        return call(withJson(post(BASE + "/recipients/count").header("Authorization", token), selection), status);
    }

    private static Map<String, Object> selection(
            List<String> lists, List<String> groups, List<String> excludeLists, List<String> excludeGroups) {
        Map<String, Object> m = new HashMap<>();
        m.put("lists", lists);
        m.put("groups", groups);
        m.put("excludeLists", excludeLists);
        m.put("excludeGroups", excludeGroups);
        return m;
    }

    private static String code(JsonNode error) {
        return error.path("error").path("code").asText();
    }

    @Test
    void countsEachContactOnceLessExcludedAndUnsubscribed() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(contact(token(), "r" + i));
        }
        String news = create("lists", "News " + run);
        String vip = create("groups", "VIP " + run);
        String blocked = create("lists", "Blocked " + run);
        add("lists", news, ids.subList(0, 4)); // 0 1 2 3
        add("groups", vip, ids.subList(2, 6)); // 2 3 4 5: 2 and 3 are in both
        add("lists", blocked, List.of(ids.get(5)));
        jdbc.update("update contact set status = 'UNSUBSCRIBED' where id = cast(? as uuid)", ids.get(1));
        jdbc.update("update contact set status = 'BOUNCED' where id = cast(? as uuid)", ids.get(4));
        jdbc.update("update contact set deleted_at = now() where id = cast(? as uuid)", ids.get(3));

        JsonNode c = count(token(), selection(List.of(news), List.of(vip), List.of(blocked), List.of()), 200)
                .path("data");
        assertThat(c.path("memberships").asLong())
                .as("live contacts, once per list or group")
                .isEqualTo(6);
        assertThat(c.path("duplicates").asLong()).isEqualTo(1);
        assertThat(c.path("unique").asLong()).isEqualTo(5);
        assertThat(c.path("excluded").asLong()).isEqualTo(1);
        assertThat(c.path("notSubscribed").path("UNSUBSCRIBED").asLong()).isEqualTo(1);
        assertThat(c.path("notSubscribed").path("BOUNCED").asLong()).isEqualTo(1);
        assertThat(c.path("notSubscribed").path("PENDING").asLong()).isZero();
        assertThat(c.path("eligible").asLong()).as("contacts 0 and 2").isEqualTo(2);
        assertThat(c.path("chosen").path(0).path("name").asText()).isEqualTo("News " + run);
        assertThat(c.path("excludedFrom").path(0).path("kind").asText()).isEqualTo("LIST");

        JsonNode preview = call(
                withJson(
                        post(BASE + "/recipients/preview?size=1").header("Authorization", token()),
                        selection(List.of(news), List.of(vip), List.of(blocked), List.of())),
                200);
        assertThat(preview.path("meta").path("totalElements").asLong()).isEqualTo(2);
        assertThat(preview.path("data").size()).isEqualTo(1);
        assertThat(preview.path("data").path(0).path("email").asText()).startsWith("r0-");
        JsonNode searched = call(
                withJson(
                        post(BASE + "/recipients/preview?q=r2-").header("Authorization", token()),
                        selection(List.of(news), List.of(vip), List.of(blocked), List.of())),
                200);
        assertThat(searched.path("data").size()).isEqualTo(1);
        assertThat(searched.path("data").path(0).path("id").asText()).isEqualTo(ids.get(2));

        JsonNode vipOverview = call(get(BASE + "/groups/" + vip + "/overview").header("Authorization", token()), 200)
                .path("data");
        assertThat(vipOverview.path("total").asLong())
                .as("contact 3 is deleted")
                .isEqualTo(3);
        assertThat(vipOverview.path("eligible").asLong()).isEqualTo(2);
        assertThat(vipOverview.path("byStatus").path("BOUNCED").asLong()).isEqualTo(1);
        assertThat(vipOverview.path("bySource").path("MANUAL").asLong()).isEqualTo(3);
        assertThat(vipOverview.path("added").asLong()).isEqualTo(4);
        assertThat(vipOverview.path("growth").size()).isEqualTo(30);
        assertThat(vipOverview.path("bucket").asText()).isEqualTo("DAY");
        JsonNode yearly = call(
                        get(BASE + "/lists/" + news + "/overview?days=365").header("Authorization", token()), 200)
                .path("data");
        assertThat(yearly.path("bucket").asText()).isEqualTo("WEEK");
        assertThat(yearly.path("added").asLong()).isEqualTo(4);
        call(get(BASE + "/lists/" + news + "/overview?days=7").header("Authorization", token()), 400);
    }

    @Test
    void refusesEmptyContradictoryInactiveAndUnreachableChoices() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String list = create("lists", "Mixed " + run);
        String group = create("groups", "Sleepy " + run);

        assertThat(code(count(token(), selection(List.of(), List.of(), List.of(list), List.of()), 422)))
                .isEqualTo("NOTHING_CHOSEN");
        assertThat(code(count(token(), selection(List.of(list), List.of(), List.of(list), List.of()), 422)))
                .isEqualTo("CHOSEN_AND_EXCLUDED");
        JsonNode g = call(get(BASE + "/groups/" + group).header("Authorization", token()), 200)
                .path("data");
        call(
                withJson(
                        put(BASE + "/groups/" + group).header("Authorization", token()),
                        Map.of(
                                "version",
                                g.path("version").asLong(),
                                "group",
                                Map.of("name", "Sleepy " + run, "status", "INACTIVE"))),
                200);
        assertThat(code(count(token(), selection(List.of(), List.of(group), List.of(), List.of()), 422)))
                .isEqualTo("GROUP_INACTIVE");
        count(token(), selection(List.of(list), List.of(), List.of(), List.of(group)), 200);
        count(token(), selection(List.of(UUID.randomUUID().toString()), List.of(), List.of(), List.of()), 404);

        String noLists = TestJwt.user().perms("audience.contact.view").bearer();
        count(noLists, selection(List.of(list), List.of(), List.of(), List.of()), 403);
        String noContacts = TestJwt.user().perms("audience.list.view").bearer();
        count(noContacts, selection(List.of(list), List.of(), List.of(), List.of()), 403);
    }

    @Test
    void ownScopeCountsOnlyOwnContacts() throws Exception {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String list = create("lists", "Shared " + run);
        String theirs = contact(token(), "theirs");
        TestJwt.Builder own = TestJwt.user()
                .perms("audience.contact.view", "audience.contact.create", "audience.list.view")
                .scopes("audience.contact.view@OWN", "audience.contact.create@OWN");
        String mine = contact(own.bearer(), "mine");
        add("lists", list, List.of(theirs, mine));

        assertThat(count(token(), selection(List.of(list), List.of(), List.of(), List.of()), 200)
                        .path("data")
                        .path("eligible")
                        .asLong())
                .isEqualTo(2);
        JsonNode c = count(own.bearer(), selection(List.of(list), List.of(), List.of(), List.of()), 200)
                .path("data");
        assertThat(c.path("eligible").asLong()).isEqualTo(1);
    }

    @Test
    void ownScopedPeopleMayEachKeepTheSameAddressYetItIsEmailedOnce() throws Exception {
        String address = "shared-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String[] perms = {"audience.contact.view", "audience.contact.create", "audience.contact.update"};
        String[] own = {"audience.contact.view@OWN", "audience.contact.create@OWN", "audience.contact.update@OWN"};
        String olga = TestJwt.user().name("Olga Own").perms(perms).scopes(own).bearer();
        String yuri = TestJwt.user().name("Yuri Own").perms(perms).scopes(own).bearer();
        Map<String, Object> body = newContact(Map.of("email", address));

        String olgas = call(withJson(post(BASE + "/contacts").header("Authorization", olga), body), 201)
                .path("data")
                .path("id")
                .asText();
        // another owner's contact is not revealed: Yuri may add the same address
        String yuris = call(withJson(post(BASE + "/contacts").header("Authorization", yuri), body), 201)
                .path("data")
                .path("id")
                .asText();
        assertThat(yuris).isNotEqualTo(olgas);
        // but never twice for the same owner, and someone who sees every contact still sees the clash
        JsonNode twice = call(
                withJson(
                        post(BASE + "/contacts").header("Authorization", olga),
                        newContact(Map.of("email", address.toUpperCase()))),
                409);
        assertThat(code(twice)).isEqualTo("CONTACT_EMAIL_TAKEN");
        assertThat(code(call(withJson(post(BASE + "/contacts").header("Authorization", token()), body), 409)))
                .isEqualTo("CONTACT_EMAIL_TAKEN");

        // both in one list: the address gets one email
        String list =
                create("lists", "Same address " + UUID.randomUUID().toString().substring(0, 6));
        add("lists", list, List.of(olgas, yuris));
        JsonNode c = count(token(), selection(List.of(list), List.of(), List.of(), List.of()), 200)
                .path("data");
        assertThat(c.path("unique").asLong()).isEqualTo(2);
        assertThat(c.path("eligible").asLong()).isEqualTo(1);
        assertThat(c.path("duplicates").asLong()).isEqualTo(1);
        JsonNode preview = call(
                withJson(
                        post(BASE + "/recipients/preview").header("Authorization", token()),
                        selection(List.of(list), List.of(), List.of(), List.of())),
                200);
        assertThat(preview.path("meta").path("totalElements").asLong()).isEqualTo(1);
    }
}
