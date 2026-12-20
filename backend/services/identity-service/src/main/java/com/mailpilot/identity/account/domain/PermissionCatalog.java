package com.mailpilot.identity.account.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every permission MailPilot knows (project_plan.md section 10; docs/permission-catalog.md). Codes are
 * {@code module.submodule.action}. Each step adds the permissions of the features it builds, so a
 * typo or an invented permission is rejected rather than silently granting nothing.
 */
public final class PermissionCatalog {

    /**
     * @param ownScope whether a role may grant it for the user's own records only (OWN), besides ALL
     */
    public record Permission(String code, String name, String description, boolean ownScope) {

        public String module() {
            return code.substring(0, code.indexOf('.'));
        }

        public String submodule() {
            return code.substring(code.indexOf('.') + 1, code.lastIndexOf('.'));
        }

        public String action() {
            return code.substring(code.lastIndexOf('.') + 1);
        }
    }

    /** In the order screens show them. */
    public static final List<Permission> ALL = List.of(
            // F-02: accounts and sign-in (F-03 adds the access control permissions)
            p("access.user.view", "View users", "See the users of the organization and their roles"),
            p("access.user.update", "Edit users", "Change a user's name and lift a lockout"),
            p("access.user.invite", "Invite users", "Invite people, resend and cancel invitations"),
            p("access.user.deactivate", "Deactivate users", "Stop a user from signing in, and allow it again"),
            p("access.role.view", "View roles", "See the roles and what each may do"),
            // F-03: access control
            p("access.role.create", "Create roles", "Create custom roles, also by copying another role"),
            p("access.role.update", "Edit roles", "Change the name and permissions of custom roles"),
            p("access.role.delete", "Delete roles", "Delete custom roles that nobody holds"),
            p("access.role.assign", "Assign roles", "Change which roles a user holds"),
            p(
                    "access.user_permission.view",
                    "View user exceptions",
                    "See the permissions single users get or are refused beyond their roles"),
            p(
                    "access.user_permission.assign",
                    "Change user exceptions",
                    "Give single users extra permissions, or refuse them some"),
            p("access.permission.view", "View permissions", "See every permission and whether it is switched on"),
            p(
                    "access.permission.update",
                    "Switch permissions on and off",
                    "Switch a permission off for everyone, and on again"),
            p("access.session.view", "View sessions", "See who is signed in, and where"),
            p("access.session.revoke", "End sessions", "Sign other users out"),
            p("audit.sign_in.view", "View sign-in history", "See the sign-ins and failed attempts of every user"),
            p(
                    "audit.access.view",
                    "View access log",
                    "See refused requests and every change to roles, user exceptions and permissions"),
            // F-05: audit log
            p("audit.log.view", "View audit log", "See who changed what, and when, across MailPilot"),
            p("audit.log.export", "Export audit log", "Download the audit log as a CSV file"),
            // Audience part 1: contacts, custom fields, tags
            own(
                    "audience.contact.view",
                    "View contacts",
                    "See contacts, their custom values, tags, status history and activity"),
            own("audience.contact.create", "Add contacts", "Add contacts by hand"),
            own(
                    "audience.contact.update",
                    "Edit contacts",
                    "Change contacts, their tags and whether they are subscribed"),
            own("audience.contact.delete", "Delete contacts", "Delete contacts and restore deleted ones"),
            p("audience.field.view", "View custom fields", "See the custom fields of contacts"),
            p("audience.field.create", "Add custom fields", "Add custom fields to contacts"),
            p("audience.field.update", "Edit custom fields", "Change the label, choices and order of custom fields"),
            p(
                    "audience.field.delete",
                    "Delete custom fields",
                    "Delete custom fields and their values on every contact"),
            p("audience.tag.view", "View tags", "See the tags and how many contacts have each"),
            p("audience.tag.create", "Add tags", "Add tags, also while tagging a contact"),
            p("audience.tag.update", "Edit tags", "Rename tags and change their colour"),
            p("audience.tag.delete", "Delete tags", "Delete tags; they come off every contact"),
            own("audience.list.view", "View lists", "See lists, how many contacts each has, and their activity"),
            own("audience.list.create", "Add lists", "Create lists"),
            own(
                    "audience.list.update",
                    "Edit lists",
                    "Rename lists and add, remove or move their contacts (contacts the user can see)"),
            own("audience.list.delete", "Delete lists", "Delete lists and restore deleted ones; contacts stay"),
            own("audience.group.view", "View groups", "See groups, how many contacts each has, and their activity"),
            own("audience.group.create", "Add groups", "Create groups and duplicate them"),
            own(
                    "audience.group.update",
                    "Edit groups",
                    "Change groups and add, remove or move their contacts (contacts the user can see)"),
            own("audience.group.delete", "Delete groups", "Delete groups and restore deleted ones; contacts stay"),
            // Audience part 4: imports
            own(
                    "audience.contact.import",
                    "Import contacts",
                    "Import contacts from CSV and Excel files and see past imports"),
            // Audience part 5: exports
            own(
                    "audience.contact.export",
                    "Export contacts",
                    "Download contacts as CSV or Excel files and see past exports"),
            // Audience part 6: bulk actions
            own(
                    "audience.contact.bulk_update",
                    "Change contacts in bulk",
                    "Change the status, tags, a field, lists and groups of many contacts at once (contacts the"
                            + " user can see); deleting in bulk also needs Delete contacts"),
            p(
                    "audience.contact.assign",
                    "Change contact owners",
                    "Give contacts to another team member, who then owns them"),
            // A-02: suppression list
            p(
                    "deliverability.suppression.view",
                    "View suppression list",
                    "See the suppressed addresses and the history of each"),
            p(
                    "deliverability.suppression.create",
                    "Suppress addresses",
                    "Put addresses on the suppression list, by hand, from a contact or in bulk"),
            p(
                    "deliverability.suppression.delete",
                    "Lift suppressions",
                    "Take addresses off the suppression list; their contacts become unsubscribed"),
            p(
                    "deliverability.suppression.import",
                    "Import suppressions",
                    "Import files of addresses to suppress and see past imports"),
            p(
                    "deliverability.suppression.export",
                    "Export suppression list",
                    "Download the suppression list as a CSV file"),
            // A-06: segments
            own("audience.segment.view", "View segments", "See segments, their rules and the contacts they match"),
            own("audience.segment.create", "Add segments", "Create segments and copy them"),
            own(
                    "audience.segment.update",
                    "Edit segments",
                    "Change the rules of segments and refresh the contacts of static segments"),
            own("audience.segment.delete", "Delete segments", "Delete segments; their contacts stay"),
            // C-01: media library
            own(
                    "design.media.view",
                    "View media library",
                    "See the images in the media library, copy their links and pin images and folders"),
            own("design.media.create", "Upload images", "Upload images, make resized copies and create folders"),
            own(
                    "design.media.update",
                    "Edit images",
                    "Rename and move images, change their alt text and rename folders"),
            own("design.media.delete", "Delete images", "Delete images and folders, and restore deleted images"),
            // C-02: email templates (builder and own HTML)
            own("design.template.view", "View templates", "See saved email templates, preview them and their versions"),
            own(
                    "design.template.create",
                    "Create templates",
                    "Create templates in the builder or from own HTML, and copy templates"),
            own("design.template.update", "Edit templates", "Change, rename and restore earlier versions of templates"),
            own("design.template.delete", "Delete templates", "Delete templates for good"),
            p(
                    "design.template.test",
                    "Send test emails",
                    "Send an email to up to five addresses to check it, through an email provider"),
            // D-03: campaigns
            own("campaign.campaign.view", "View campaigns", "See campaigns, their settings, recipients and email"),
            own("campaign.campaign.create", "Create campaigns", "Start campaigns and duplicate them"),
            own(
                    "campaign.campaign.update",
                    "Edit campaigns",
                    "Change draft campaigns: recipients, sender, subject, send time and email; archive and restore"),
            own("campaign.campaign.delete", "Delete campaigns", "Delete draft campaigns for good"),
            own(
                    "campaign.reply.view",
                    "View replies",
                    "Read replies to campaign emails, found in the senders' mailboxes, mark them read and choose"
                            + " the campaign they answer"),
            own(
                    "campaign.reply.send",
                    "Answer replies",
                    "Send an answer to a person who replied to a campaign email, from MailPilot"),
            // D-02: email providers
            p(
                    "deliverability.provider.view",
                    "View email providers",
                    "See the SMTP servers and Amazon SES accounts emails are sent through (never their passwords)"),
            p(
                    "deliverability.provider.create",
                    "Add email providers",
                    "Add SMTP servers and Amazon SES accounts to send through"),
            p(
                    "deliverability.provider.update",
                    "Edit email providers",
                    "Change providers and their passwords, test them, turn them on or off and choose the default"),
            p("deliverability.provider.delete", "Delete email providers", "Delete email providers"),
            // D-01: sending domains and senders
            p(
                    "deliverability.domain.view",
                    "View sending domains",
                    "See sending domains, the DNS records they need and their checks, and check them again"),
            p(
                    "deliverability.domain.create",
                    "Add sending domains",
                    "Add domains to send from; MailPilot makes their DKIM keys"),
            p("deliverability.domain.delete", "Delete sending domains", "Delete sending domains that no sender uses"),
            p("deliverability.sender.view", "View senders", "See the From names and addresses emails can be sent from"),
            p("deliverability.sender.create", "Add senders", "Add From addresses on verified domains"),
            p(
                    "deliverability.sender.update",
                    "Edit senders",
                    "Change senders' names and reply-to addresses and choose the default sender"),
            p("deliverability.sender.delete", "Delete senders", "Delete senders"),
            p(
                    "deliverability.settings.update",
                    "Change sending rules",
                    "Choose whether senders need a verified domain, and switch open and click tracking on or off"),
            // T-03: reports
            own(
                    "analytics.report.view",
                    "View reports",
                    "See campaign, contact, list and group reports: sends, opens, clicks, bounces and growth"),
            own("analytics.report.export", "Export reports", "Download reports as CSV files"),
            // T-04: dashboard
            own(
                    "dashboard.overview.view",
                    "View the dashboard",
                    "See the dashboard figures: contacts, emails sent, open, click, bounce and unsubscribe rates"),
            // F-04: company settings
            p("settings.company.view", "View company settings", "See the company profile and its display defaults"),
            p(
                    "settings.company.update",
                    "Change company settings",
                    "Change the company profile, logo and display defaults"),
            p("system.monitoring.view", "View system health", "See the health of the MailPilot services"));

    private static final Map<String, Permission> BY_CODE = ALL.stream()
            .collect(Collectors.toMap(Permission::code, Function.identity(), (a, b) -> a, LinkedHashMap::new));

    private PermissionCatalog() {}

    public static Optional<Permission> find(String code) {
        return Optional.ofNullable(BY_CODE.get(code));
    }

    public static boolean contains(String code) {
        return BY_CODE.containsKey(code);
    }

    private static Permission p(String code, String name, String description) {
        return new Permission(code, name, description, false);
    }

    /** A permission a role may also give for the user's own records only (OWN scope). */
    private static Permission own(String code, String name, String description) {
        return new Permission(code, name, description, true);
    }
}
