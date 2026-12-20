# Permission catalog

Every permission MailPilot checks, in the order screens show them. The code catalog is
`PermissionCatalog` in identity-service; `PermissionCatalogDocTest` fails the build when this file
and the code differ, so change both in the same commit (coding standards, review checklist item 4).

Format `module.submodule.action`. Scopes: `ALL` (every record) or `OWN` (records the user created),
only on permissions marked "OWN allowed". Each build step adds the permissions of its feature.

The default roles are rules over the catalog (`RoleTemplates`), so they pick up new permissions on
their own. Every default role holds each "OWN allowed" permission with the `OWN` scope, so each user works
only on records they created (user-level data isolation), Super Admin and Admin included (2026-12-20).
Seeing everyone's records comes from holding a permission with `ALL` (a role or a user's own permissions),
never from a role's name. Company setup (custom fields, tags, email providers, domains, senders, the
suppression list, company settings) is shared by everyone:

| Role | Rule |
|---|---|
| Super Admin (`OWN` where allowed) | Every permission. At least one active Super Admin always exists |
| Admin (`OWN` where allowed) | Everything except the `system` module |
| Manager (`OWN` where allowed) | Modules dashboard, audience (except `audience.contact.assign`), campaign, design, automation, growth, analytics, deliverability, plus `settings.company.view` (no audit log: it shows everyone's actions) |
| Campaign manager (`OWN` where allowed) | Modules dashboard, campaign, design; `analytics.report.view/export`; audience view, create, update; `settings.company.view` |
| Viewer (`OWN` where allowed) | Every `view` permission outside access, audit and system |

Since 2026-12-20 every default role works on its own records only wherever a permission allows `OWN` (user decision): nobody sees another person's contacts, campaigns or templates unless a custom role or a personal exception grants `ALL`.

## Permissions

| Permission | Name | What it allows | OWN allowed | Default roles | Since |
|---|---|---|---|---|---|
| `access.user.view` | View users | See the users of the organization and their roles | no | Super Admin, Admin | F-02 |
| `access.user.update` | Edit users | Change a user's name and lift a lockout | no | Super Admin, Admin | F-02 |
| `access.user.invite` | Invite users | Invite people, resend and cancel invitations | no | Super Admin, Admin | F-02 |
| `access.user.deactivate` | Deactivate users | Stop a user from signing in, and allow it again | no | Super Admin, Admin | F-02 |
| `access.role.view` | View roles | See the roles and what each may do | no | Super Admin, Admin | F-02 |
| `access.role.create` | Create roles | Create custom roles, also by copying another role | no | Super Admin, Admin | F-03 |
| `access.role.update` | Edit roles | Change the name and permissions of custom roles | no | Super Admin, Admin | F-03 |
| `access.role.delete` | Delete roles | Delete custom roles that nobody holds | no | Super Admin, Admin | F-03 |
| `access.role.assign` | Assign roles | Change which roles a user holds | no | Super Admin, Admin | F-03 |
| `access.user_permission.view` | View user exceptions | See the permissions single users get or are refused beyond their roles | no | Super Admin, Admin | F-03 |
| `access.user_permission.assign` | Change user exceptions | Give single users extra permissions, or refuse them some | no | Super Admin, Admin | F-03 |
| `access.permission.view` | View permissions | See every permission and whether it is switched on | no | Super Admin, Admin | F-03 |
| `access.permission.update` | Switch permissions on and off | Switch a permission off for everyone, and on again | no | Super Admin, Admin | F-03 |
| `access.session.view` | View sessions | See who is signed in, and where | no | Super Admin, Admin | F-02 |
| `access.session.revoke` | End sessions | Sign other users out | no | Super Admin, Admin | F-02 |
| `audit.sign_in.view` | View sign-in history | See the sign-ins and failed attempts of every user | no | Super Admin, Admin | F-02 |
| `audit.access.view` | View access log | See refused requests and every change to roles, user exceptions and permissions | no | Super Admin, Admin | F-03 |
| `audit.log.view` | View audit log | See who changed what, and when, across MailPilot | no | Super Admin, Admin | F-05 |
| `audit.log.export` | Export audit log | Download the audit log as a CSV file | no | Super Admin, Admin | F-05 |
| `audience.contact.view` | View contacts | See contacts, their custom values, tags, status history and activity | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | A (part 1) |
| `audience.contact.create` | Add contacts | Add contacts by hand | yes | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.contact.update` | Edit contacts | Change contacts, their tags and whether they are subscribed | yes | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.contact.delete` | Delete contacts | Delete contacts and restore deleted ones | yes | Super Admin, Admin, Manager | A (part 1) |
| `audience.field.view` | View custom fields | See the custom fields of contacts | no | Super Admin, Admin, Manager, Campaign manager, Viewer | A (part 1) |
| `audience.field.create` | Add custom fields | Add custom fields to contacts | no | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.field.update` | Edit custom fields | Change the label, choices and order of custom fields | no | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.field.delete` | Delete custom fields | Delete custom fields and their values on every contact | no | Super Admin, Admin, Manager | A (part 1) |
| `audience.tag.view` | View tags | See the tags and how many contacts have each | no | Super Admin, Admin, Manager, Campaign manager, Viewer | A (part 1) |
| `audience.tag.create` | Add tags | Add tags, also while tagging a contact | no | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.tag.update` | Edit tags | Rename tags and change their colour | no | Super Admin, Admin, Manager, Campaign manager | A (part 1) |
| `audience.tag.delete` | Delete tags | Delete tags; they come off every contact | no | Super Admin, Admin, Manager | A (part 1) |
| `audience.list.view` | View lists | See lists, how many contacts each has, and their activity | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | A (part 2) |
| `audience.list.create` | Add lists | Create lists | yes | Super Admin, Admin, Manager, Campaign manager | A (part 2) |
| `audience.list.update` | Edit lists | Rename lists and add, remove or move their contacts (contacts the user can see) | yes | Super Admin, Admin, Manager, Campaign manager | A (part 2) |
| `audience.list.delete` | Delete lists | Delete lists and restore deleted ones; contacts stay | yes | Super Admin, Admin, Manager | A (part 2) |
| `audience.group.view` | View groups | See groups, how many contacts each has, and their activity | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | A (part 3) |
| `audience.group.create` | Add groups | Create groups and duplicate them | yes | Super Admin, Admin, Manager, Campaign manager | A (part 3) |
| `audience.group.update` | Edit groups | Change groups and add, remove or move their contacts (contacts the user can see) | yes | Super Admin, Admin, Manager, Campaign manager | A (part 3) |
| `audience.group.delete` | Delete groups | Delete groups and restore deleted ones; contacts stay | yes | Super Admin, Admin, Manager | A (part 3) |
| `audience.contact.import` | Import contacts | Import contacts from CSV and Excel files and see past imports | yes | Super Admin, Admin, Manager | A (part 4) |
| `audience.contact.export` | Export contacts | Download contacts as CSV or Excel files and see past exports | yes | Super Admin, Admin, Manager | A (part 5) |
| `audience.contact.bulk_update` | Change contacts in bulk | Change the status, tags, a field, lists and groups of many contacts at once (contacts the user can see); deleting in bulk also needs Delete contacts | yes | Super Admin, Admin, Manager | A (part 6) |
| `audience.contact.assign` | Change contact owners | Give contacts to another team member, who then owns them | no | Super Admin, Admin | A (part 6) |
| `deliverability.suppression.view` | View suppression list | See the suppressed addresses and the history of each | no | Super Admin, Admin, Manager, Viewer | A-02 |
| `deliverability.suppression.create` | Suppress addresses | Put addresses on the suppression list, by hand, from a contact or in bulk | no | Super Admin, Admin, Manager | A-02 |
| `deliverability.suppression.delete` | Lift suppressions | Take addresses off the suppression list; their contacts become unsubscribed | no | Super Admin, Admin, Manager | A-02 |
| `deliverability.suppression.import` | Import suppressions | Import files of addresses to suppress and see past imports | no | Super Admin, Admin, Manager | A-02 |
| `deliverability.suppression.export` | Export suppression list | Download the suppression list as a CSV file | no | Super Admin, Admin, Manager | A-02 |
| `audience.segment.view` | View segments | See segments, their rules and the contacts they match | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | A-06 |
| `audience.segment.create` | Add segments | Create segments and copy them | yes | Super Admin, Admin, Manager, Campaign manager | A-06 |
| `audience.segment.update` | Edit segments | Change the rules of segments and refresh the contacts of static segments | yes | Super Admin, Admin, Manager, Campaign manager | A-06 |
| `audience.segment.delete` | Delete segments | Delete segments; their contacts stay | yes | Super Admin, Admin, Manager | A-06 |
| `design.media.view` | View media library | See the images in the media library, copy their links and pin images and folders | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | C-01 |
| `design.media.create` | Upload images | Upload images, make resized copies and create folders | yes | Super Admin, Admin, Manager, Campaign manager | C-01 |
| `design.media.update` | Edit images | Rename and move images, change their alt text and rename folders | yes | Super Admin, Admin, Manager, Campaign manager | C-01 |
| `design.media.delete` | Delete images | Delete images and folders, and restore deleted images | yes | Super Admin, Admin, Manager, Campaign manager | C-01 |
| `design.template.view` | View templates | See saved email templates, preview them and their versions | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | C-02 |
| `design.template.create` | Create templates | Create templates in the builder or from own HTML, and copy templates | yes | Super Admin, Admin, Manager, Campaign manager | C-02 |
| `design.template.update` | Edit templates | Change, rename and restore earlier versions of templates | yes | Super Admin, Admin, Manager, Campaign manager | C-02 |
| `design.template.delete` | Delete templates | Delete templates for good | yes | Super Admin, Admin, Manager, Campaign manager | C-02 |
| `design.template.test` | Send test emails | Send an email to up to five addresses to check it, through an email provider | no | Super Admin, Admin, Manager, Campaign manager | D-02 |
| `campaign.campaign.view` | View campaigns | See campaigns, their settings, recipients and email | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | D-03 |
| `campaign.campaign.create` | Create campaigns | Start campaigns and duplicate them | yes | Super Admin, Admin, Manager, Campaign manager | D-03 |
| `campaign.campaign.update` | Edit campaigns | Change draft campaigns: recipients, sender, subject, send time and email; archive and restore | yes | Super Admin, Admin, Manager, Campaign manager | D-03 |
| `campaign.campaign.delete` | Delete campaigns | Delete draft campaigns for good | yes | Super Admin, Admin, Manager, Campaign manager | D-03 |
| `campaign.reply.view` | View replies | Read replies to campaign emails, found in the senders' mailboxes, mark them read and choose the campaign they answer | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | T-01 |
| `campaign.reply.send` | Answer replies | Send an answer to a person who replied to a campaign email, from MailPilot | yes | Super Admin, Admin, Manager, Campaign manager | T-01 |
| `deliverability.provider.view` | View email providers | See the SMTP servers and Amazon SES accounts emails are sent through (never their passwords) | no | Super Admin, Admin, Manager, Viewer | D-02 |
| `deliverability.provider.create` | Add email providers | Add SMTP servers and Amazon SES accounts to send through | no | Super Admin, Admin, Manager | D-02 |
| `deliverability.provider.update` | Edit email providers | Change providers and their passwords, test them, turn them on or off and choose the default | no | Super Admin, Admin, Manager | D-02 |
| `deliverability.provider.delete` | Delete email providers | Delete email providers | no | Super Admin, Admin, Manager | D-02 |
| `deliverability.domain.view` | View sending domains | See sending domains, the DNS records they need and their checks, and check them again | no | Super Admin, Admin, Manager, Viewer | D-01 |
| `deliverability.domain.create` | Add sending domains | Add domains to send from; MailPilot makes their DKIM keys | no | Super Admin, Admin, Manager | D-01 |
| `deliverability.domain.delete` | Delete sending domains | Delete sending domains that no sender uses | no | Super Admin, Admin, Manager | D-01 |
| `deliverability.sender.view` | View senders | See the From names and addresses emails can be sent from | no | Super Admin, Admin, Manager, Viewer | D-01 |
| `deliverability.sender.create` | Add senders | Add From addresses on verified domains | no | Super Admin, Admin, Manager | D-01 |
| `deliverability.sender.update` | Edit senders | Change senders' names and reply-to addresses and choose the default sender | no | Super Admin, Admin, Manager | D-01 |
| `deliverability.sender.delete` | Delete senders | Delete senders | no | Super Admin, Admin, Manager | D-01 |
| `deliverability.settings.update` | Change sending rules | Choose whether senders need a verified domain, and switch open and click tracking on or off | no | Super Admin, Admin, Manager | D-01 |
| `analytics.report.view` | View reports | See campaign, contact, list and group reports: sends, opens, clicks, bounces and growth | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | T-03 |
| `analytics.report.export` | Export reports | Download reports as CSV files | yes | Super Admin, Admin, Manager, Campaign manager | T-03 |
| `dashboard.overview.view` | View the dashboard | See the dashboard figures: contacts, emails sent, open, click, bounce and unsubscribe rates | yes | Super Admin, Admin, Manager, Campaign manager, Viewer | T-04 |
| `settings.company.view` | View company settings | See the company profile and its display defaults | no | Super Admin, Admin, Manager, Campaign manager, Viewer | F-04 |
| `settings.company.update` | Change company settings | Change the company profile, logo and display defaults | no | Super Admin, Admin | F-04 |
| `system.monitoring.view` | View system health | See the health of the MailPilot services | no | Super Admin | F-02 |

## Rules

- **Effective access** = the union of the user's roles (`ALL` beats `OWN`), then their exceptions: a
  GRANT gives the permission in exactly its scope (it can also narrow `ALL` to `OWN`), a DENY takes it
  away whatever the roles say. Then every INACTIVE permission is removed, for Super Admin too.
- **Nobody gives more than they have.** Someone who is not Super Admin can only grant permissions (and
  scopes) they hold, and only give roles whose every permission they hold.
- **Switched off for everyone:** a permission set to INACTIVE is held by nobody until it is switched on
  again. Permissions of the `access` module cannot be switched off, or nobody could switch them on again.
- Changes reach the user's access token at its next renewal, within 15 minutes.

Signed-in users always reach their own data without a permission: `/me` (including changing their
name), their sessions and sign-in history, the change-password page, their display preferences, the
company logo and the lists of accepted settings values.
