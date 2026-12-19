# MVP check (T-05)

The MVP is done when first-time setup (module.md section 30) and sending a campaign (section 31) work end
to end on a real email provider. This file is the checklist for that run and the record of its result.

The run sends real emails, so it is done by a person, to addresses they own. Never send the check
campaign to real customers.

## 1. Before the run: public addresses

MailPilot adds three kinds of links to every campaign email. Contacts open them from their own mail apps,
so each must start at an address the internet can reach. On a developer computer they all default to
`http://localhost:5173`, which works only on that computer.

| Setting (delivery-service, content-service) | What starts there | Must pass to the gateway (port 9080) | Without it |
|---|---|---|---|
| `UNSUBSCRIBE_BASE_URL` (else `APP_URL`) | The unsubscribe link and page | `/unsubscribe/**` | Contacts cannot unsubscribe. Required before sending to anyone real |
| `TRACKING_BASE_URL` (else `APP_URL`) | Open pixel and click links | `/t/**` | Emails arrive and links work, but opens and clicks are never counted |
| `MEDIA_PUBLIC_URL` (else `APP_URL`) | Images from the media library | `/media/{id}/**` | Images do not show |

The simplest choice is one public address for the whole app, set as `APP_URL` for every service. The
dashboard warns, and the checks before sending warn, while the unsubscribe or tracking address is not
public.

**Ways to get a public address:**

- **A server with a domain** (the real setup). Put a reverse proxy (nginx, Caddy) with HTTPS in front of
  the app. Serve the built frontend, and send `/api/`, `/t/`, `/unsubscribe/` and `/media/` to the
  gateway on port 9080. Then set `APP_URL=https://mail.yourcompany.com`.
- **A tunnel, for a test run from a developer computer.** A tunnel service gives a temporary public HTTPS
  address that forwards to `http://localhost:5173`; the Vite dev server already passes `/t/`,
  `/unsubscribe/` and `/media/` to the gateway. Start delivery-service and content-service with
  `APP_URL` set to the tunnel's address. The address changes each time the tunnel restarts.
- **Per domain (optional).** On a sending domain's page, a tracking host such as `track.yourdomain.com`
  can be added as a CNAME to the tracking address's host. Links then use your own domain, which mail
  filters trust more. It still needs the tracking address itself to be public.

Restart delivery-service (and content-service for images) after changing these settings. The dashboard's
warnings disappear once the addresses are public.

**For bounces:** add the provider's bounce mailbox under Deliverability → Bounces, so bounces sent back
by email are read (T-01). Provider webhooks come with T-01 part 2.

## 2. First-time setup (section 30)

The dashboard's **Getting started** list ticks these off from real data.

| # | Step | Where | Check | Result |
|---|---|---|---|---|
| 1 | Sign in, verify email | Sign-in page; invitation email | The invited person sets a password and lands on the dashboard | |
| 2 | Organization | — | Single organization (no workspaces, by decision of 2026-12-14) | n/a |
| 3 | Company information | Settings → Company | Name and address saved. Emails do not add them on their own yet: write your postal address in the template's footer | |
| 4 | Email provider | Deliverability → Email providers | Added; **Test connection** passes | |
| 5 | Sending domain (optional unless required) | Deliverability → Domains | Ownership, DKIM, SPF, DMARC pass; status Verified | |
| 6 | Sender | Deliverability → Senders | From name and address on the domain; set as default | |
| 7 | Contacts | Contacts → Import / export | A CSV with your own test addresses imports; duplicates and bad rows reported | |
| 8 | Lists and groups | Lists; Groups | A list with the test contacts | |
| 9 | Segment | Segments | e.g. "City is …"; the preview counts the right contacts | |
| 10 | Template | Templates | A template built in the builder | |
| 11 | Test email | Email providers → Send test, and from the campaign | Arrives in your inbox, not spam; From and Reply-To right | |
| 12 | First campaign | Campaigns | See section 3 | |

## 3. Sending a campaign (section 31)

| # | Step | Check | Result |
|---|---|---|---|
| 1 | Create campaign | New campaign opens a draft | |
| 2 | Sender and subject | Sender chosen; subject and preview text | |
| 3 | Lists, groups or segments | The count matches who should receive | |
| 4 | Exclusions | Excluding a list or segment lowers the count | |
| 5 | Design | From a template or the builder | |
| 6 | Personalization | `{{first_name}}` with a fallback shows each person's name | |
| 7 | Preview and test | The checks before sending pass (warnings read); test email arrives | |
| 8 | Send or schedule | Scheduled in another time zone goes out at that zone's time; send now starts | |
| 9 | Eligible recipients | Unsubscribed and suppressed test contacts get nothing | |
| 10 | Delivery and engagement | The sending log shows each email; open one and click a link | |
| 11 | Analytics | See section 4 | |

**Test addresses to include:** two of your own inboxes (on different providers, e.g. Gmail and Outlook),
one test contact unsubscribed beforehand, one on the suppression list, and one address that bounces
(a made-up mailbox on your own domain).

## 4. After sending: what to look for

| Where | Expect | Result |
|---|---|---|
| Inbox | Arrives in the inbox; personalization right; images show; unsubscribe link and your postal address in the footer | |
| Campaign → Sending | Sent, failed and bounced counts match | |
| Campaign → Each recipient | Each address with its status; who opened, who clicked which link | |
| Unsubscribe | The link opens the page; after confirming, the contact is Unsubscribed and the report counts it | |
| Bounce | The made-up address shows as bounced (at once, or once the bounce mailbox is read) and is suppressed | |
| Reports → Campaigns | Sent, delivered, bounced, opened, clicked kept apart (section 33 rule 15) | |
| Dashboard | Figures and charts include the send; Getting started shows "First campaign sent" | |
| Segments | "Opened any of the campaigns …" finds the people who opened | |
| Audit log | Campaign changes and the send are listed | |

## 5. Global rules (section 33) and where they are checked

| Rule | How | Checked by |
|---|---|---|
| 1 Isolated data | Single organization by decision; no tenant data to separate | n/a |
| 2 Role-based access | Every endpoint needs a permission; OWN scope for own records | Each service's integration tests (403 and OWN cases), `PermissionCatalogDocTest` |
| 3 Valid subscription status | Contacts always have one of the statuses | `ContactIntegrationTest` |
| 4 Suppressed contacts get nothing | Left out when recipients are worked out | `SuppressionIntegrationTest`, `CampaignSendingIntegrationTest` |
| 5 Sender details checked | Before sending (checks) and when the send starts | `DomainIntegrationTest` (checks before sending), `SendingIntegrationTest` |
| 6 Recipient eligibility | Subscribed, not suppressed, chosen and not excluded | `CampaignSendingIntegrationTest`, `RecipientIntegrationTest` |
| 7 Campaign actions logged | Campaigns are audited entities; sends are logged | `CampaignIntegrationTest`, audit log screen |
| 8 Retry and failure handling | Temporary refusals tried again, then given up | `SendingIntegrationTest` |
| 9 Scheduled time zone | Scheduled time kept with its zone | `CampaignIntegrationTest` |
| 10 Import validation, duplicates | Row errors and duplicates reported | `ImportIntegrationTest` |
| 11 Audit of critical operations | Audit events to platform-service | Audit tests in each service |
| 12 API authentication, rate limits | JWT on every API; limits on test emails and checks | Security tests; API keys come with I-01 |
| 13 Billing limits | Not built yet | S-02 |
| 14 Consent and unsubscribe respected | Unsubscribe link in every email; unsubscribed contacts excluded | `CampaignSendingIntegrationTest`, `ReportIntegrationTest` |
| 15 Reports keep sent, delivered, bounced, opened, clicked apart | Separate counts | `SendingIntegrationTest` (campaign reports) |

## 6. Known gaps found while preparing the check

- **Postal address in emails.** Anti-spam laws (CAN-SPAM, and many mailbox providers' rules) expect the
  sender's postal address in marketing emails. The company address from Settings is not added to emails
  automatically, and no personalization tag inserts it. Until it is, put it in each template's footer.
- **Provider webhooks** for bounces and complaints (SendGrid, Mailgun, Amazon SES) come with T-01 part 2;
  until then bounces are seen when the provider refuses at once or through a bounce mailbox.

## 7. Result

| Date | Provider | Who ran it | Outcome | Problems found |
|---|---|---|---|---|
| | | | | |
