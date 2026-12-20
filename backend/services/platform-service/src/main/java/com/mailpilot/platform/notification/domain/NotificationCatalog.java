package com.mailpilot.platform.notification.domain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Every kind of notification MailPilot sends (F-06). Services ask for a kind by its code; the texts,
 * the default channels and whether people may switch it off live here. Later steps add their kinds
 * (campaign sent, domain verified …).
 *
 * <p>Texts use {@code {param}} placeholders filled from the request.
 */
public final class NotificationCatalog {

    public enum Category {
        SECURITY,
        TEAM,
        AUDIENCE,
        CAMPAIGN,
        DELIVERABILITY
    }

    /**
     * @param emailAvailable false when another service already emails about it (no double email)
     * @param locked security notices: nobody can switch them off
     */
    public record Kind(
            String code,
            Category category,
            String label,
            String description,
            String title,
            String body,
            boolean inAppByDefault,
            boolean emailByDefault,
            boolean emailAvailable,
            boolean locked) {}

    public static final List<Kind> ALL = List.of(
            new Kind(
                    "security.password_changed",
                    Category.SECURITY,
                    "Password changed",
                    "Your password was changed. The sign-in service emails you about it as well.",
                    "Your password was changed",
                    "If you did not do this, contact your administrator right away.",
                    true,
                    false,
                    false,
                    true),
            new Kind(
                    "security.account_locked",
                    Category.SECURITY,
                    "Account locked",
                    "Too many wrong passwords were entered for your account.",
                    "Your account was locked",
                    "Too many wrong passwords were entered. You can sign in again after {until}, or choose a"
                            + " new password with \"Forgot password\". If this was not you, tell your administrator.",
                    true,
                    true,
                    true,
                    true),
            new Kind(
                    "security.access_changed",
                    Category.SECURITY,
                    "Access changed",
                    "Someone changed your roles or permissions.",
                    "Your access changed",
                    "{by} changed your {what}. What you can see and do may be different from now on.",
                    true,
                    true,
                    true,
                    true),
            new Kind(
                    "team.invitation_accepted",
                    Category.TEAM,
                    "Invitation accepted",
                    "Someone you invited joined MailPilot.",
                    "{name} joined MailPilot",
                    "{name} ({email}) accepted your invitation and can sign in now.",
                    true,
                    false,
                    true,
                    false),
            new Kind(
                    "team.invitation_expired",
                    Category.TEAM,
                    "Invitation expired",
                    "An invitation you sent ran out before it was accepted.",
                    "Invitation to {name} expired",
                    "{name} ({email}) did not accept the invitation before {expiredAt}. You can send a new one"
                            + " from Users.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.import_finished",
                    Category.AUDIENCE,
                    "Import finished",
                    "A contact import you started has finished or was stopped.",
                    "Import of {file} {outcome}",
                    "{created} contacts added, {updated} updated, {skipped} skipped and {rejected} rows rejected."
                            + " Open the import to download the rejected rows.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.import_failed",
                    Category.AUDIENCE,
                    "Import failed",
                    "A contact import you started could not be completed.",
                    "Import of {file} failed",
                    "{reason}. {created} contacts were added and {updated} updated before it stopped.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.export_ready",
                    Category.AUDIENCE,
                    "Export ready",
                    "A contact export you started is ready to download.",
                    "Your export {file} is ready",
                    "{rows} contacts ({contacts}). Download it from Import / export within 7 days.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.export_failed",
                    Category.AUDIENCE,
                    "Export failed",
                    "A contact export you started could not be written.",
                    "Export {file} failed",
                    "{reason}. Try the export again.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.bulk_finished",
                    Category.AUDIENCE,
                    "Bulk action finished",
                    "A bulk change of contacts you started has finished or was stopped.",
                    "Your bulk action {outcome}: {action}",
                    "{changed} contacts changed, {skipped} skipped ({contacts}).",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.bulk_failed",
                    Category.AUDIENCE,
                    "Bulk action failed",
                    "A bulk change of contacts you started stopped with an error.",
                    "Bulk action failed: {action}",
                    "{reason}. {changed} contacts were changed before it stopped.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.suppression_import_finished",
                    Category.AUDIENCE,
                    "Suppression import finished",
                    "A file of addresses you imported to the suppression list has been read.",
                    "Suppression import finished: {file}",
                    "{added} addresses added, {already} already on the list, {invalid} not valid.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "audience.suppression_import_failed",
                    Category.AUDIENCE,
                    "Suppression import failed",
                    "A file of addresses you imported to the suppression list could not be read to the end.",
                    "Suppression import failed: {file}",
                    "{reason}. {added} addresses were added before it stopped.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "campaign.sent",
                    Category.CAMPAIGN,
                    "Campaign sent",
                    "A campaign you made has been sent to all its recipients.",
                    "{campaign} was sent",
                    "{sent} of {total} emails were accepted by your email provider; {failed} could not be sent.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "campaign.failed",
                    Category.CAMPAIGN,
                    "Campaign failed",
                    "A campaign you made could not be sent.",
                    "{campaign} could not be sent",
                    "{reason}",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "campaign.replied",
                    Category.CAMPAIGN,
                    "New replies",
                    "People answered one of your campaigns; out-of-office and other automatic answers are left out.",
                    "{count} new {replies} to {campaign}",
                    "Latest from {from}. Open Replies to read and answer them.",
                    true,
                    false,
                    false,
                    false),
            new Kind(
                    "deliverability.domain_verified",
                    Category.DELIVERABILITY,
                    "Domain verified",
                    "A sending domain you added passed its DNS checks; you can add senders on it.",
                    "{domain} is verified",
                    "Its ownership and DKIM records were found. You can now add senders with addresses on {domain}.",
                    true,
                    true,
                    true,
                    false),
            new Kind(
                    "deliverability.domain_failing",
                    Category.DELIVERABILITY,
                    "Domain needs attention",
                    "A verified sending domain you added no longer passes its DNS checks.",
                    "{domain} needs attention",
                    "{problem}. Put the DNS records back so emails from {domain} keep reaching inboxes.",
                    true,
                    true,
                    true,
                    false));

    private static final Map<String, Kind> BY_CODE =
            ALL.stream().collect(Collectors.toMap(Kind::code, Function.identity(), (a, b) -> a, LinkedHashMap::new));

    private NotificationCatalog() {}

    public static Optional<Kind> find(String code) {
        return Optional.ofNullable(BY_CODE.get(code));
    }
}
