# **MailPilot – Complete Email Marketing SaaS Product Scope**

Below is the consolidated and expanded product scope for **MailPilot**, inspired by platforms such as Brevo, Mailchimp and Benchmark Email.

I have combined the original 28-module scope with the additional capabilities we discussed, including:

- Contact groups and email distribution groups
- Bulk email sending to multiple groups
- Email open and click tracking
- Email reply tracking and shared inbox
- Consent and preference management
- Advanced segmentation and customer intelligence
- Campaign optimization and attribution
- Advanced deliverability and sender reputation
- Enterprise administration and governance

The objective is to build a reusable, multi-tenant SaaS product that different companies can subscribe to and use independently.

## **1. Complete module overview**

# **MailPilot**

Multi-tenant · Multi-user · Subscription-based · Scalable email marketing platform

**01–05**

**Platform foundation**

Administration, tenants, security, users and billing

**06–10**

**Audience management**

Contacts, groups, lists, segmentation and consent

**11–16**

**Email marketing**

Campaigns, builder, testing, sending and tracking

**17–21**

**Engagement**

Deliverability, automation, forms, inbox and transactional email

**22–27**

**Growth and insights**

Channels, analytics, attribution, CRM and dashboards

**28–34**

**Platform capabilities**

APIs, integrations, collaboration, AI, assets and localization

**35–40**

**Operations and governance**

Compliance, monitoring, support, onboarding and enterprise controls

## **2. Complete module hierarchy and submodules**

### **Module 1. Platform Administration – Super Admin**

Only the MailPilot platform owner and authorized platform operators can access this module.

**1.1 Super Admin Dashboard**

- Total tenants, active tenants and suspended tenants
- Total users and contacts across the platform
- Total emails sent, delivered and failed
- Total campaigns and automation workflows
- Monthly recurring revenue (MRR) and annual recurring revenue (ARR)
- Subscription and payment statistics
- Platform health and provider status

**1.2 Tenant Administration**

- Create, edit, view and delete tenants
- Activate, suspend and deactivate tenants
- Tenant usage and subscription history
- Tenant login and activity history
- Tenant configuration and limits
- Tenant data export and deletion workflow

**1.3 Plan and Feature Management**

- Free, trial, paid and enterprise plans
- Plan creation, editing and archiving
- Contact and email sending limits
- User, storage and API limits
- Feature-based entitlements
- Add-ons and feature upgrades
- Plan comparison and upgrade/downgrade rules

**1.4 Platform User Management**

- Super Admin, support, finance and technical operator accounts
- User invitation and activation
- Role and permission assignment
- Login and activity history

**1.5 Global Configuration**

- Platform name, logo and branding
- Default currency, timezone and language
- Global email provider settings
- SMTP and provider configurations
- Global templates and notifications
- Maintenance mode and feature flags

**1.6 Revenue and Finance**

- Subscription revenue
- Payment and refund management
- Invoice management
- Tax configuration
- Coupons and promotional discounts
- Revenue reports and reconciliation

**1.7 Abuse and Risk Management**

- Suspicious tenant detection
- Unusual sending volume
- Spam complaint and bounce monitoring
- Risk scoring and abuse investigation
- Tenant sending suspension
- Global blocklists and provider restrictions

### **Module 2. Tenant and Organization Management**

**2.1 Organization Management**

- Organization registration
- Company profile and logo
- Website, industry and business details
- Company address and tax details
- Organization status

**2.2 Workspace Management**

- Create and manage multiple workspaces
- Workspace switching
- Workspace members
- Workspace permissions
- Workspace-level settings
- Default workspace

**2.3 Tenant Settings**

- General settings
- Branding
- Timezone and language
- Currency and date format
- Default sender name
- Default sender email
- Default reply-to email
- Email footer configuration

**2.4 Domain Management**

- Add sending domains
- Domain ownership verification
- SPF, DKIM and DMARC configuration
- Custom tracking domain
- Domain authentication status
- Domain history

**2.5 Tenant Usage Management**

- Contact usage
- Email usage
- Campaign usage
- Storage usage
- API usage
- Automation usage
- Monthly quota and alerts

**2.6 Multiple Brand Management – Additional**

- Multiple brands under one organization
- Brand-specific sender identities
- Brand-specific email templates
- Brand logos and colors
- Brand-specific domains
- Brand-level audience access
- Brand-level reporting

### **Module 3. Authentication and Security**

**3.1 Authentication**

- Email and password login
- User registration
- Email verification
- Forgot and reset password
- Google and Microsoft login
- SSO
- MFA
- Logout and session management
- Remember me

**3.2 Authorization**

- Role-based access control
- Permission-based access
- Module-level permissions
- Feature-level permissions
- Action-level permissions
- API-level permissions
- Tenant and workspace isolation

**3.3 Security Management**

- Password policy and hashing
- Login attempt restrictions
- Account lockout
- Session timeout
- Refresh token rotation
- Suspicious login detection
- Security event logs
- Audit trails

**3.4 Advanced Security**

- IP allowlisting
- Trusted devices
- OAuth application management
- API key security
- Encryption at rest and in transit
- Secret management
- Sensitive data masking
- Security incident management

### **Module 4. User, Team and Permission Management**

**4.1 User Management**

- Invite and create users
- Edit user profile
- Activate/deactivate users
- Resend invitations
- Profile picture
- Last login
- User activity history

**4.2 Default Roles**

- Tenant Owner
- Tenant Admin
- Marketing Manager
- Campaign Manager
- Content Designer
- Analyst
- Viewer
- Custom roles

**4.3 Permission Management**

For each module and feature:

- View
- Create
- Edit
- Delete
- Import
- Export
- Send
- Schedule
- Approve
- Publish
- Manage

**4.4 Team Management**

- Create teams
- Add and remove members
- Team ownership
- Assign campaigns to teams
- Assign contacts to teams
- Team-wise access
- Team performance

**4.5 Advanced Access Control**

- Custom roles
- Resource-level permissions
- Brand-level permissions
- Workspace-level permissions
- Restricted contact access
- Temporary access
- Delegated administration

### **Module 5. Subscription, Billing and Payment**

**5.1 Subscription Management**

- Current plan
- Free trial
- Upgrade and downgrade
- Renew subscription
- Cancel subscription
- Expiry and grace period
- Subscription history
- Auto-renewal

**5.2 Billing Management**

- Billing profile
- Billing address
- GST and tax information
- Invoice history
- Download invoices
- Outstanding amount

**5.3 Payment Management**

- Payment gateway integration
- Payment initiation and verification
- Payment failure handling
- Refund management
- Payment reconciliation
- Payment webhooks
- Saved payment methods

**5.4 Usage-Based Billing**

- Email credits
- Contact-based pricing
- Additional users
- Storage add-ons
- Dedicated IP add-on
- SMS and WhatsApp credits
- Overage billing
- Usage alerts

**5.5 Promotions**

- Coupon creation
- Percentage and fixed discounts
- Referral discounts
- Trial extensions
- Promotional campaigns

**5.6 Usage and Quota Enforcement – Additional**

- Real-time usage calculation
- Monthly and annual usage cycles
- Usage reservation before sending
- Usage reconciliation
- Hard and soft limits
- Upgrade prompts
- Quota exhaustion handling

### **Module 6. Dashboard and Home**

**6.1 Marketing Dashboard**

- Total contacts
- Active subscribers
- Campaign count
- Emails sent and delivered
- Open and click rates
- Bounce and unsubscribe rates
- Spam complaints

**6.2 Campaign Overview**

- Recent campaigns
- Draft campaigns
- Scheduled campaigns
- Completed campaigns
- Failed campaigns
- Campaign performance

**6.3 Audience Overview**

- Contact growth
- Subscriber growth
- New subscribers
- Unsubscribed contacts
- Contact sources
- Segment statistics

**6.4 Analytics Widgets**

- Email performance graph
- Campaign comparison
- Monthly sending graph
- Audience growth graph
- Engagement graph
- Geographic performance
- Device breakdown

**6.5 Dashboard Customization**

- Date range filters
- Custom widgets
- Widget arrangement
- Saved dashboard views
- Dashboard export

### **Module 7. Contact Management**

**7.1 Contact Management**

- Create, edit and delete contacts
- Contact profile
- Contact status
- Contact source
- Contact ownership
- Contact history
- Bulk contact operations

**7.2 Contact Import**

- CSV and Excel import
- Manual import
- API import
- Field and column mapping
- Import preview
- Field validation
- Duplicate detection
- Invalid email detection
- Import error report
- Import history

**7.3 Contact Export**

- CSV, Excel export
- Selected contacts
- Filtered contacts
- Complete contact export
- Export history and permissions

**7.4 Contact Attributes**

- First name and last name
- Email and phone
- Company and job title
- Country and city
- Birthday
- Custom attributes
- Dynamic attributes

**7.5 Contact Activity**

- Contact created or updated
- Email sent and delivered
- Email opened
- Link clicked
- Campaign interaction
- Form submitted
- Unsubscribed
- Complete contact timeline

**7.6 Contact Lifecycle**

- New lead
- Subscriber
- Engaged contact
- Customer
- Inactive contact
- Unsubscribed
- Suppressed

**7.7 Contact Validation**

- Email syntax validation
- Duplicate validation
- Domain validation
- Disposable email detection
- Invalid address handling
- Contact quality score

**7.8 Contact Groups / Email Groups – Added**

- Create, edit and delete groups
- Group name and description
- Add individual email addresses
- Add existing contacts to groups
- Remove contacts from groups
- Bulk add and remove contacts
- CSV and Excel group import
- Search and filter groups
- Group member count
- Duplicate groups
- Group activity history
- Group-level permissions

**7.9 Contact Merge and Data Cleanup – Added**

- Merge duplicate contacts
- Field conflict resolution
- Contact cleanup rules
- Invalid contact identification
- Inactive contact identification
- Bulk update attributes
- Data quality reports

### **Module 8. Audience, Lists, Tags and Segmentation**

**8.1 Audience Management**

- Create and manage audiences
- Audience details
- Audience contacts
- Audience import/export
- Audience statistics

**8.2 Contact Lists**

- Create and edit lists
- Add/remove contacts
- Move contacts between lists
- Duplicate lists
- List statistics

**8.3 Tags Management**

- Create, edit and delete tags
- Assign and remove tags
- Bulk tagging
- Tag-based filtering
- Tag categories

**8.4 Segmentation**

- Static segments
- Dynamic segments
- Save, edit and delete segments
- Segment preview
- Segment count
- Segment export

**8.5 Segment Conditions**

- Contact attributes
- Location
- Signup date
- Tags and list membership
- Email opens and clicks
- Campaign engagement
- Purchase history
- Website activity
- Custom events

**8.6 Audience Insights**

- Contact growth
- Engagement distribution
- Subscriber sources
- Active and inactive contacts
- Segment performance
- Audience overlap

**8.7 Distribution Groups – Added**

- Create distribution groups
- Combine multiple contact lists
- Combine multiple contact groups
- Include and exclude segments
- Static and dynamic membership
- Automatic membership updates
- Preview total recipients
- Group-wise engagement statistics

**8.8 Audience Suppression and Exclusion**

- Exclude specific contacts
- Exclude groups and lists
- Exclude unsubscribed contacts
- Exclude bounced contacts
- Exclude complaint contacts
- Exclude duplicate recipients

### **Module 9. Consent and Preference Management**

**9.1 Consent Collection**

- Signup consent
- Consent source
- Consent timestamp
- Consent purpose
- Consent version
- Double opt-in
- Consent history

**9.2 Subscription Center**

- Manage email preferences
- Manage marketing categories
- Subscribe/unsubscribe by category
- Update contact preferences
- Preference confirmation

**9.3 Unsubscribe Management**

- One-click unsubscribe
- Unsubscribe confirmation
- Global unsubscribe
- List-specific unsubscribe
- Campaign-specific unsubscribe
- Unsubscribe history

**9.4 Consent Validation**

- Validate consent before sending
- Consent expiration or revalidation rules where applicable
- Consent withdrawal handling
- Consent audit records
- Region-specific consent rules

### **Module 10. Contact Intelligence and Data Enrichment**

**10.1 Contact Scoring**

- Engagement score
- Contact quality score
- Activity-based scoring
- Lead score
- Score history

**10.2 Contact Enrichment**

- Company information
- Job title
- Industry
- Location
- Custom enrichment sources
- Enrichment history

**10.3 Behavioral Intelligence**

- Email interaction patterns
- Website activity
- Purchase behavior
- Product interest
- Engagement trends

**10.4 Lifecycle Intelligence**

- Lead identification
- Customer identification
- Churn-risk indicators
- Inactive subscriber detection
- Re-engagement recommendations

*Note: Enrichment must use permitted data sources and applicable privacy rules.*

### **Module 11. Campaign Management**

**11.1 Campaign Creation**

- Create, edit and delete campaigns
- Campaign name and description
- Campaign category
- Campaign ownership
- Duplicate campaign
- Save draft

**11.2 Campaign Types**

- Newsletter
- Promotional campaign
- Product announcement
- Event invitation
- Seasonal campaign
- Re-engagement campaign
- Welcome campaign
- Drip campaign

**11.3 Campaign Recipients**

- Select audience
- Select contact lists
- Select contact groups
- Select distribution groups
- Select segments
- Include tags
- Exclude contacts and groups
- Suppression filtering
- Recipient count and preview

**11.4 Bulk Email and Group Sending – Added**

- Send to one group
- Send to multiple groups
- Send to multiple lists
- Send to multiple segments
- Combine different recipient sources
- Remove duplicate recipients
- Preview final recipient count
- Validate recipient eligibility
- Exclude previously selected contacts
- Send now, schedule or test
- Monitor campaign progress
- Pause, resume and cancel
- Retry failed recipients
- Group-wise campaign results

**11.5 Sender Configuration**

- Sender name
- Sender email
- Reply-to email
- Verified sending domain
- Sender profiles
- Multiple sender identities

**11.6 Email Configuration**

- Subject line
- Preview text
- Personalization
- Dynamic content
- Tracking parameters
- Unsubscribe link
- Footer and sender information

**11.7 Campaign Scheduling**

- Send immediately
- Schedule campaign
- Timezone-based scheduling
- Recipient-local-time scheduling
- Best-time scheduling
- Recurring campaigns
- Campaign calendar

**11.8 Campaign Workflow**

- Draft
- In review
- Approved
- Scheduled
- Sending
- Paused
- Completed
- Failed
- Cancelled

**11.9 Campaign Approval**

- Submit for approval
- Assign reviewer
- Approve or reject
- Review comments
- Approval history
- Campaign locking

**11.10 Campaign Testing**

- Test email
- Desktop and mobile preview
- Test recipients
- HTML validation
- Link validation
- Spam-content checks
- Test campaign report

**11.11 Campaign Cloning and Reuse**

- Duplicate campaign
- Reuse previous campaign
- Save as campaign template
- Reuse recipient configuration
- Reuse sender configuration

### **Module 12. Email Builder and Template Management**

**12.1 Drag-and-Drop Builder**

- Visual editor
- Drag-and-drop blocks
- Add and delete sections
- Reorder and duplicate blocks
- Undo/redo
- Autosave
- Version history

**12.2 Content Blocks**

- Text
- Image
- Button
- Divider
- Spacer
- Social media
- Header and footer
- Video thumbnail
- Product block and grid
- Two-column and three-column layout
- HTML block
- Countdown block

**12.3 Design Settings**

- Font family and size
- Text and background colors
- Padding and margins
- Alignment and borders
- Button styling
- Responsive layout
- Content width

**12.4 Template Management**

- Create and edit templates
- Predefined templates
- Industry-based templates
- Category-based templates
- Template preview
- Duplicate templates
- Version history
- Favorites and search

**12.5 HTML Editor**

- Custom HTML
- CSS inlining
- HTML validation
- Code editor
- HTML import/export
- Preview
- Rendering validation

**12.6 Personalization**

- First name and last name
- Company name
- Custom attributes
- Dynamic placeholders
- Conditional content
- Fallback values
- Product recommendations

**12.7 Responsive Testing**

- Desktop, mobile and tablet preview
- Email client compatibility
- Dark mode preview
- Broken image detection

**12.8 Reusable Content Blocks – Added**

- Save custom blocks
- Shared content blocks
- Brand-specific blocks
- Header/footer library
- Approved content library

### **Module 13. Campaign Testing and Optimization**

**13.1 A/B Testing**

- Subject line testing
- Content testing
- Sender name testing
- CTA testing
- Template testing
- Audience percentage
- Winning variant selection
- Automatic winner selection

**13.2 Campaign Preflight**

- Broken link detection
- Missing image detection
- Missing unsubscribe link
- Personalization validation
- HTML checks
- Spam content checks
- Sender domain checks

**13.3 Send-Time Optimization**

- Recipient timezone analysis
- Historical engagement analysis
- Recommended sending time
- Best-time scheduling

**13.4 Campaign Experimentation**

- Test different audience groups
- Compare campaign variants
- Test content placement
- Experiment history
- Experiment reports

### **Module 14. Email Sending Engine**

**14.1 Sending Management**

- Bulk email processing
- Individual email sending
- Campaign-based sending
- Batch sending
- Scheduled sending
- Priority-based sending
- Tenant sending limits

**14.2 Queue Management**

- Email job creation
- Queue scheduling
- Queue prioritization
- Queue monitoring
- Queue retry
- Failed job handling
- Dead-letter queue
- Job cancellation and recovery

**14.3 Email Worker Management**

- Worker registration
- Worker allocation
- Concurrent processing
- Worker health checks
- Worker scaling
- Worker failure recovery
- Processing time monitoring

**14.4 Sending Optimization**

- Rate limiting
- Provider throttling
- Batch size management
- Provider selection
- Sending windows
- Exponential backoff
- Idempotent processing
- Duplicate sending prevention

**14.5 Email Provider Management**

- Amazon SES
- SendGrid
- Mailgun
- SMTP provider
- Provider configuration and credentials
- Provider health and statistics
- Provider fallback and routing

**14.6 Sending Logs**

- Email job ID
- Recipient email
- Provider response
- Sending status
- Attempt count
- Error details
- Timestamp
- Delivery reference
- Search, filters and export

**14.7 Campaign Recovery**

- Pause and resume campaigns
- Retry failed recipients
- Cancel pending jobs
- Recover interrupted jobs
- Reconcile provider events

**14.8 Sending Infrastructure Controls – Added**

- Tenant-level sending quotas
- Domain-level sending limits
- IP pool management
- Dedicated and shared IP configuration
- Sending warm-up schedules
- Provider failover policies
- Traffic distribution
- Backpressure handling

### **Module 15. Email Tracking and Recipient Engagement**

Important added capability

**15.1 Email Open Tracking**

- Tracking pixel
- Total opens
- Unique opens
- First open time
- Last open time
- Open count per recipient
- Campaign-wise open analytics
- Contact-level open history

**15.2 Link Click Tracking**

- Tracking URL generation
- Redirect-based click tracking
- Total clicks
- Unique clicks
- First click time
- Last click time
- Click count per link
- Most-clicked links
- Contact-wise click history
- Click heatmap

**15.3 Reply Tracking**

- Unique reply-to addresses
- Campaign-specific reply identification
- Contact-specific reply identification
- Inbound email processing
- Reply timestamp
- Reply sender
- Subject and message content
- Attachments
- Conversation threading
- Auto-reply detection

**15.4 Recipient Engagement**

- Sent
- Delivered
- Opened
- Clicked
- Replied
- Bounced
- Unsubscribed
- Complained
- Failed

**15.5 Engagement Timeline**

- Recipient activity timeline
- Campaign interaction history
- Last engagement date
- Engagement score
- Contact-level campaign history

**15.6 Tracking Configuration**

- Enable/disable open tracking
- Enable/disable click tracking
- Enable/disable reply tracking
- Custom tracking domain
- Tracking parameters
- Tracking retention policy

**15.7 Tracking Accuracy and Filtering – Added**

- Bot click detection
- Security scanner filtering
- Automated open detection where possible
- Privacy-related tracking limitations
- Event deduplication
- Provider event reconciliation

Important: an open pixel records a detected image request, not proof that a person read the email. Apple Mail Privacy Protection, image blocking and security scanners can affect open measurements. Clicks can also be generated by automated scanners. Present these metrics as engagement signals, not guaranteed human activity.

### **Module 16. Email Deliverability and Sender Reputation**

**16.1 Sending Domain**

- Add and verify domains
- DNS record generation
- SPF, DKIM and DMARC verification
- Domain health
- Domain status

**16.2 Sender Reputation**

- Domain reputation
- IP reputation
- Bounce-rate monitoring
- Spam complaint monitoring
- Sending volume monitoring
- Reputation alerts and history

**16.3 Bounce Management**

- Hard bounce
- Soft bounce
- Temporary failure
- Permanent failure
- Bounce classification
- Automatic suppression
- Bounce reports

**16.4 Spam Complaint Management**

- Complaint webhooks
- Complaint processing
- Complaint history
- Automatic suppression
- Complaint rate tracking
- Abuse alerts

**16.5 Suppression Management**

- Global suppression
- Tenant suppression
- Campaign suppression
- Unsubscribed contacts
- Bounced contacts
- Complaint contacts
- Manual suppression
- Suppression import/export

**16.6 Deliverability Testing**

- Spam score checks
- DNS checks
- Content checks
- Broken links
- Missing unsubscribe link
- Authentication checks
- Sender health report

**16.7 Advanced Deliverability – Added**

- IP warm-up
- Domain warm-up
- Feedback loop processing
- Blocklist monitoring
- Inbox placement testing integration
- Sending reputation alerts
- Provider-specific delivery analytics
- Deliverability incident management

### **Module 17. Marketing Automation and Customer Journeys**

**17.1 Automation Management**

- Create, edit and delete automation
- Duplicate automation
- Activate and pause
- Automation history
- Performance reports

**17.2 Workflow Builder**

- Visual workflow editor
- Drag-and-drop nodes
- Connect nodes
- Conditional branching
- Multiple paths
- Workflow validation
- Workflow versioning
- Workflow preview

**17.3 Triggers**

- Contact created
- Contact subscribed
- Contact added to list or group
- Tag assigned
- Form submitted
- Email opened
- Link clicked
- Email replied
- Purchase completed
- Date-based trigger
- Custom event
- API event

**17.4 Conditions**

- Contact attributes
- Tag and list conditions
- Engagement conditions
- Purchase conditions
- Date conditions
- Custom event conditions
- If/else conditions

**17.5 Actions**

- Send email
- Add/remove contact from list
- Add/remove tag
- Update contact
- Wait/delay
- Send webhook
- Update custom field
- Exit workflow
- Assign contact to team

**17.6 Automation Templates**

- Welcome series
- Birthday email
- Abandoned cart
- Customer onboarding
- Re-engagement
- Purchase follow-up
- Subscription renewal
- Event reminders

**17.7 Journey Analytics**

- Contacts entered
- Contacts completed
- Contacts exited
- Emails sent and delivered
- Workflow failures
- Step conversion
- Journey history

**17.8 Automation Safety – Added**

- Loop prevention
- Duplicate entry prevention
- Frequency caps
- Contact exit conditions
- Workflow pause and recovery
- Error handling per workflow step
- Version rollback

### **Module 18. Forms and Landing Pages**

**18.1 Form Builder**

- Create and edit forms
- Drag-and-drop fields
- Text, email and phone fields
- Dropdown, checkbox and radio
- Date and hidden fields
- Custom fields

**18.2 Form Configuration**

- Validation
- Required fields
- Success message
- Redirect URL
- Consent checkbox
- Double opt-in
- CAPTCHA
- Spam protection
- Submission notifications

**18.3 Form Publishing**

- Embed code
- JavaScript embed
- HTML embed
- Hosted form URL
- Preview and publishing
- Form analytics

**18.4 Landing Page Builder**

- Landing page creation
- Drag-and-drop builder
- Templates
- Text and image sections
- CTA buttons
- Signup forms
- Custom HTML
- Responsive preview
- SEO settings
- Custom domain
- Publish/unpublish

**18.5 Form Analytics**

- Form views
- Form submissions
- Conversion rate
- Failed submissions
- Source tracking
- Campaign attribution

### **Module 19. Inbox and Reply Management**

Important added capability

**19.1 Shared Inbox**

- View incoming campaign replies
- Unified inbox
- Inbox filters
- Search conversations
- Unread and read status
- Archive conversations
- Spam handling

**19.2 Conversation Management**

- Conversation threading
- Contact information
- Campaign reference
- Reply history
- Attachments
- Conversation status

**19.3 Reply Assignment**

- Assign conversation to user
- Assign conversation to team
- Reassign conversation
- Assignment history
- Priority management

**19.4 Reply Handling**

- Reply to customer
- Internal notes
- Mention team members
- Saved replies
- Conversation labels
- Close and reopen conversation

**19.5 Automatic Classification**

- Auto-reply detection
- Out-of-office detection
- Bounce classification
- Unsubscribe request detection
- Complaint detection
- AI-assisted reply categorization

**19.6 Inbox Analytics**

- Total replies
- Unread replies
- Average response time
- Resolution time
- Team-wise reply performance
- Campaign-wise reply statistics

### **Module 20. Transactional Email Management**

Keep transactional email separate from promotional email campaigns.

**20.1 Transactional Email**

- Account verification
- Password reset
- OTP
- Order confirmation
- Payment confirmation
- Invoice email
- Shipping notification
- Subscription notification
- Application notifications

**20.2 SMTP Management**

- SMTP credentials
- SMTP host and port
- Authentication
- TLS configuration
- SMTP logs
- SMTP testing

**20.3 Transactional API**

- Send email API
- Bulk transactional API
- Template-based API
- Dynamic variables
- Attachment support
- API authentication
- API rate limiting
- API logs

**20.4 Transactional Templates**

- Create and edit templates
- Template variables
- HTML template
- Preview and testing
- Version history

**20.5 Transactional Logs**

- Email request
- API response
- Delivery status
- Failure status
- Retry history
- Recipient details
- Provider reference

**20.6 Transactional Webhooks – Added**

- Delivery events
- Bounce events
- Rejection events
- Provider event mapping
- Event retries
- Webhook signature verification

### **Module 21. Multi-Channel Marketing**

**21.1 SMS Marketing**

- SMS campaigns
- SMS templates
- Contact selection
- Personalization
- Scheduling
- Bulk SMS
- Delivery tracking
- Failed SMS handling
- Sender ID management
- Provider integration
- Analytics and credits

**21.2 WhatsApp Marketing**

- WhatsApp Business API
- Template management
- Template approval status
- Broadcast campaigns
- Personalized messages
- Media and interactive messages
- Scheduling
- Delivery and read tracking
- Failed message handling
- Analytics
- Opt-in and opt-out management

**21.3 Push Notifications**

- Web push
- Mobile push
- Subscriber management
- Browser/device registration
- Push campaigns
- Templates
- Scheduling
- Audience targeting
- Delivery and click tracking
- Analytics

**21.4 Omnichannel Automation**

- Email and SMS journeys
- Email and WhatsApp journeys
- Push and email journeys
- Channel preference
- Channel fallback
- Cross-channel tracking
- Unified customer journey

### **Module 22. Analytics and Reporting**

**22.1 Campaign Analytics**

- Emails sent
- Delivered
- Opened
- Unique opens
- Clicks
- Unique clicks
- Replies
- Bounce rate
- Unsubscribe rate
- Spam complaint rate
- Conversion rate

**22.2 Engagement Analytics**

- Most engaged contacts
- Least engaged contacts
- Inactive contacts
- Repeat clickers
- Frequent openers
- Contact engagement score

**22.3 Link Analytics**

- Total and unique clicks
- Link performance
- Top-clicked links
- Click distribution
- Click heatmap

**22.4 Reply Analytics**

- Total replies
- Unique replies
- Reply rate
- Reply time
- Reply classification
- Campaign-wise replies

**22.5 Geographic Analytics**

- Country-wise performance
- Region-wise performance
- City-wise performance
- Geographic engagement map

**22.6 Device Analytics**

- Desktop, mobile and tablet
- Email client
- Browser breakdown

**22.7 Revenue Analytics**

- Campaign-attributed revenue
- Conversion tracking
- Purchase tracking
- Revenue per campaign
- Revenue per contact
- ROI calculation

**22.8 Reports**

- Campaign report
- Contact report
- Audience report
- Group-wise report
- Automation report
- Deliverability report
- Subscription usage report
- Revenue report
- User activity report

**22.9 Report Export**

- CSV
- Excel
- PDF
- Scheduled reports
- Email reports
- Custom date filters

**22.10 Advanced Analytics – Added**

- Cohort analysis
- Funnel analysis
- Engagement trends
- Campaign comparison
- Audience overlap
- Retention analysis
- Custom report builder
- Saved report views

### **Module 23. Customer Journey and Attribution**

**23.1 Customer Journey**

- Contact journey timeline
- Campaign interactions
- Form submissions
- Website activity
- Purchase events
- Automation history

**23.2 Conversion Tracking**

- Conversion event configuration
- Website tracking integration
- Purchase tracking
- Lead conversion
- Custom conversion events

**23.3 Attribution**

- First-touch attribution
- Last-touch attribution
- Multi-touch attribution
- Campaign attribution
- Channel attribution
- Revenue attribution

**23.4 Funnel Analysis**

- Subscriber acquisition
- Campaign engagement
- Lead conversion
- Purchase funnel
- Journey drop-off analysis

### **Module 24. CRM and Lead Management**

**24.1 Customer Profiles**

- Customer profile
- Customer information
- Contact details
- Customer tags
- Activity history
- Purchase history
- Communication history

**24.2 Company Management**

- Company creation
- Company details
- Company contacts
- Industry and size
- Website
- Company activity

**24.3 Deal Management**

- Create deals
- Deal pipeline
- Deal stages
- Deal value
- Deal owner
- Deal status
- Expected closing date
- Deal history

**24.4 Customer Engagement**

- Customer timeline
- Email interaction
- SMS and WhatsApp interaction
- Form submission
- Website activity
- Purchase events

**24.5 Lead Management**

- Lead creation
- Lead assignment
- Lead source
- Lead scoring
- Lead status
- Lead conversion
- Lead nurturing

### **Module 25. API, Webhooks and Developer Platform**

**25.1 API Management**

- API key creation
- API key revocation
- API key rotation
- API scopes
- API usage
- API rate limits
- API logs
- API documentation

**25.2 Webhook Management**

- Create, edit and delete webhooks
- Webhook URL
- Event selection
- Secret/signature verification
- Retry failed webhooks
- Webhook delivery logs
- Webhook testing

**25.3 Developer Tools**

- API documentation
- SDKs
- Sample code
- API playground
- Test environment
- Sandbox accounts

**25.4 API Reliability – Added**

- Idempotency keys
- Pagination and filtering
- Versioning
- Request validation
- Error response standards
- Rate-limit headers
- Request tracing
- Webhook replay

### **Module 26. Third-Party Integrations**

**26.1 E-commerce**

- Shopify
- WooCommerce
- Magento
- Custom e-commerce APIs

**26.2 CRM**

- Salesforce
- HubSpot
- Zoho CRM
- Microsoft Dynamics
- Custom CRM

**26.3 Productivity**

- WordPress
- Google Sheets
- Zapier
- Make
- Microsoft Power Automate

**26.4 Data Synchronization**

- Contact import/export
- Real-time synchronization
- Scheduled synchronization
- Field mapping
- Sync error handling
- Duplicate resolution

**26.5 Integration Management – Added**

- Connect/disconnect integration
- OAuth authorization
- Credential renewal
- Integration permissions
- Integration health
- Sync history
- Integration alerts

### **Module 27. Team Collaboration and Campaign Approval**

**27.1 Collaboration**

- Campaign comments
- Internal notes
- Mention users
- Task assignment
- Campaign ownership
- Team activity

**27.2 Approval Workflow**

- Submit for approval
- Assign reviewer
- Approve and reject
- Request changes
- Add comments
- Approval history

**27.3 Content Versioning**

- Campaign versions
- Template versions
- Restore previous version
- Compare versions
- Change history

**27.4 Shared Resources**

- Shared templates
- Shared assets
- Shared content blocks
- Shared audience views
- Team folders

### **Module 28. Notifications and Activity Center**

**28.1 In-App Notifications**

- Campaign completed
- Campaign failed
- Campaign approved
- Campaign rejected
- Import completed/failed
- Subscription expiry
- Usage limit reached
- Payment failed
- Domain verification required
- New replies

**28.2 Email Notifications**

- Account registration
- Team invitation
- Campaign status
- Billing notification
- Security alert
- Usage alert

**28.3 Notification Settings**

- Enable/disable notifications
- User-specific settings
- Notification categories
- Email notification frequency
- Notification preferences

**28.4 Activity Management**

- Recent activities
- User activities
- Campaign activities
- Contact activities
- Security activities
- System activities
- Audit history

### **Module 29. AI Marketing Assistant**

**29.1 AI Content Generation**

- Generate email content
- Generate subject lines
- Generate preview text
- Generate CTA text
- Rewrite content
- Grammar correction
- Tone adjustment
- Translation

**29.2 AI Campaign Assistant**

- Campaign suggestions
- Campaign planning
- Audience recommendations
- Subject line suggestions
- Content suggestions
- Send-time recommendations

**29.3 AI Audience Intelligence**

- Segmentation suggestions
- Engagement scoring
- Inactive subscriber detection
- Audience insights
- Customer behavior analysis

**29.4 AI Design Assistant**

- Email layout suggestions
- Template recommendations
- Image suggestions
- Color palette suggestions
- Content block suggestions

**29.5 AI Analytics Assistant**

- Natural language report queries
- Campaign performance explanation
- Campaign comparison
- Engagement trend analysis
- Performance recommendations

**29.6 AI Safety Controls**

- Content moderation
- Brand voice configuration
- Human approval
- AI usage limits
- AI generation history

### **Module 30. Asset and Media Library**

**30.1 Media Management**

- Upload images
- Upload documents
- Upload GIFs
- Upload logos
- Upload product images
- Preview, download and delete files

**30.2 Asset Organization**

- Create folders
- Rename and move folders
- Delete folders
- Search assets
- Filter by file type
- Sort by date
- Favorite assets

**30.3 Asset Optimization**

- Image compression
- Image resizing
- Thumbnail generation
- Image format conversion
- CDN delivery
- File size validation
- Storage quota management

**30.4 Shared Assets**

- Global asset library
- Tenant asset library
- Team-level assets
- Shared images
- Asset permissions
- Asset usage history

### **Module 31. Localization and Internationalization**

**31.1 Language Management**

- Application language
- Supported languages
- Language switching
- Translation management
- Email template translations
- Campaign translations

**31.2 Regional Settings**

- Timezone
- Date and time format
- Currency
- Number format
- Country settings
- Regional compliance settings

**31.3 International Campaigns**

- Multilingual campaigns
- Country-specific audiences
- Local-time scheduling
- Regional sender configuration
- Regional unsubscribe preferences

### **Module 32. Compliance and Privacy**

**32.1 Consent Management**

- Consent collection
- Consent source
- Consent timestamp
- Consent purpose
- Consent version
- Double opt-in
- Consent withdrawal
- Consent history

**32.2 Unsubscribe Management**

- Unsubscribe link
- One-click unsubscribe
- Unsubscribe confirmation
- Unsubscribe categories
- Global unsubscribe
- List-specific unsubscribe
- Preference management

**32.3 Privacy Management**

- GDPR workflows
- Applicable Indian data protection requirements
- CCPA/CPRA workflows where applicable
- Data access requests
- Data correction requests
- Data deletion requests
- Data export requests
- Data retention policy

**32.4 Compliance Records**

- Privacy policy
- Terms and conditions
- Cookie policy
- Consent logs
- Data processing agreements
- Audit logs
- Retention history

**32.5 Marketing Compliance**

- Marketing consent validation
- Suppression validation
- Sender identity validation
- Unsubscribe validation
- Spam complaint monitoring
- Region-specific sending rules

**32.6 Data Governance – Added**

- Data classification
- Data retention enforcement
- Data anonymization
- Data export approval
- Data deletion verification
- Privacy incident records
- Consent audit reports

### **Module 33. System Monitoring, Logging and Technical Operations**

**33.1 Application Monitoring**

- API health
- Application health
- Database health
- Redis health
- Queue health
- Worker health
- Provider health
- Infrastructure metrics

**33.2 Logging**

- Application logs
- Error logs
- Security logs
- API request logs
- Email processing logs
- Audit logs
- Integration logs

**33.3 Exception Management**

- Global exception handling
- Validation exception handling
- Database exception handling
- Provider exception handling
- Queue processing failures
- External API failures
- Retry management
- Dead-letter processing

**33.4 Performance Monitoring**

- API response time
- Campaign processing time
- Email sending latency
- Queue processing latency
- Database query performance
- Memory and CPU usage
- Worker throughput

**33.5 Backup and Recovery**

- Database backups
- Configuration backups
- Template backups
- Disaster recovery
- Data restoration
- Backup verification
- Retention policies

**33.6 Operational Management**

- Deployment management
- Environment configuration
- Feature flags
- Maintenance mode
- Scheduled jobs
- Job monitoring
- System health alerts

**33.7 Observability – Added**

- Distributed tracing
- Correlation IDs
- Metrics dashboards
- Centralized log search
- Alert rules
- Incident management
- Service-level indicators
- Service-level objectives

**33.8 Reliability and Capacity – Added**

- Load testing
- Stress testing
- Queue capacity planning
- Database capacity planning
- Auto-scaling
- Disaster recovery drills
- High availability
- Failover testing

### **Module 34. Customer Support and Help Center**

**34.1 Help Center**

- Knowledge base
- Getting started guides
- Tutorials
- FAQs
- API documentation
- Troubleshooting guides

**34.2 Support Ticket Management**

- Create support ticket
- Ticket categories
- Ticket priority
- Assign support agent
- Ticket status
- Internal notes
- Attachments
- Ticket history
- Ticket resolution

**34.3 Customer Feedback**

- Feedback submission
- Feature requests
- Bug reports
- Product suggestions
- Customer satisfaction
- Feedback tracking

**34.4 Support Diagnostics**

- Tenant health summary
- Sending diagnostics
- Provider error details
- Queue status
- Domain verification status
- Permission-controlled support access

### **Module 35. Product Onboarding and Customer Success**

**35.1 Tenant Onboarding**

- New tenant onboarding
- Organization setup
- Workspace creation
- Team invitation
- Initial configuration

**35.2 Setup Checklist**

- Verify sending domain
- Configure sender email
- Import contacts
- Create first group
- Create first campaign
- Send test email
- Launch first campaign

**35.3 Interactive Guidance**

- Product walkthrough
- Contextual help
- Feature tutorials
- Setup progress
- Onboarding completion status

**35.4 Customer Success**

- Customer health score
- Product usage monitoring
- Inactive tenant detection
- Trial conversion tracking
- Subscription renewal reminders
- Customer feedback

### **Module 36. Platform Governance and Enterprise Controls**

**36.1 Enterprise Policies**

- Organization-wide policies
- Password policies
- Session policies
- IP restrictions
- Data access policies

**36.2 Audit and Governance**

- Administrative audit logs
- User activity history
- Permission change history
- Configuration change history
- Compliance reports

**36.3 Enterprise Administration**

- Multiple workspaces
- Multiple brands
- Advanced role hierarchy
- Delegated administration
- Centralized billing
- Organization-wide usage reports

**36.4 Support and Access Governance**

- Temporary support access
- Approval for sensitive access
- Support access history
- Data masking for support users

### **Module 37. Campaign Calendar and Marketing Planning**

**37.1 Marketing Calendar**

- Monthly, weekly and daily views
- Scheduled campaigns
- Draft campaigns
- Automation schedules
- Campaign deadlines

**37.2 Campaign Planning**

- Marketing activity planning
- Campaign objectives
- Campaign ownership
- Campaign status
- Campaign reminders

**37.3 Team Calendar**

- Team-wise campaign calendar
- Shared calendar
- Calendar permissions
- Calendar filters
- Calendar export

### **Module 38. Template Marketplace and Shared Resource Center**

**38.1 Template Marketplace**

- Prebuilt email templates
- Industry-specific templates
- Newsletter templates
- Promotional templates
- Event templates
- Template categories

**38.2 Template Sharing**

- Public templates
- Private templates
- Organization templates
- Team templates
- Template ratings and favorites

**38.3 Resource Center**

- Reusable campaign designs
- Shared content blocks
- Approved brand assets
- Shared campaign examples

### **Module 39. Data Import, Export and Migration Center**

**39.1 Migration Management**

- Import from other email marketing platforms
- Contact migration
- List and tag migration
- Template migration
- Campaign history migration where supported

**39.2 Import Processing**

- CSV and Excel upload
- Field mapping
- Data validation
- Duplicate resolution
- Import preview
- Background processing
- Error reports

**39.3 Export Processing**

- Contacts
- Groups and lists
- Campaign reports
- Analytics
- Audit records
- Scheduled exports

**39.4 Migration Monitoring**

- Migration status
- Progress tracking
- Failed record handling
- Retry failed records
- Migration history

### **Module 40. Platform Marketplace and Add-on Management**

**40.1 Add-on Management**

- Dedicated IP
- Additional email credits
- Additional contacts
- Additional storage
- Advanced analytics
- Premium support

**40.2 Feature Marketplace**

- Available platform extensions
- Tenant add-on activation
- Add-on pricing
- Subscription entitlement checks
- Add-on usage tracking

**40.3 Partner Ecosystem**

- Integration partners
- App listings
- Partner access
- Partner documentation
- Partner usage monitoring

## **3. Important distinction: Groups, Lists, Segments and Bulk Sending**

These concepts should remain separate in the product and database design.

| Feature            | Purpose                                 | Example                         |
| ------------------ | --------------------------------------- | ------------------------------- |
| Contact            | Individual recipient                    | user\@example.com               |
| Contact Group      | Manually grouped contacts               | VIP Customers                   |
| Contact List       | Organized contact collection            | Newsletter Subscribers          |
| Tag                | Contact classification                  | Premium, New Lead               |
| Static Segment     | Saved fixed recipient set               | Customers imported in January   |
| Dynamic Segment    | Rule-based recipients                   | Contacts who clicked last month |
| Distribution Group | Combined recipient source               | All India Customers             |
| Campaign           | Email content and sending configuration | December Newsletter             |
| Bulk Sending       | Delivery to selected recipients         | Send to 5 selected groups       |

**Example bulk email flow:**

**Select recipient sources**

VIP Customers · Newsletter · India Customers · Active Leads

**Combine recipients**

Merge group, list and segment members

**Validate and deduplicate**

Remove duplicates, unsubscribed, bounced and suppressed contacts

**Preview final recipient count**

Eligible recipients only

**Campaign Sending Engine**

Queue → Workers → Email Provider

**Track recipient activity**

Delivered · Opened · Clicked · Replied · Bounced

**Analytics and Reply Inbox**

Campaign reports and conversations

## **4. Recommended application navigation**

Do not display all 40 modules directly in the sidebar. Organize them into understandable sections.

## **MailPilot**

TENANT APPLICATION

**OVERVIEW**

- Dashboard
- Activity Center
- Marketing Calendar

**AUDIENCE**

- Contacts
- Contact Groups
- Audiences
- Lists
- Tags
- Segments
- Distribution Groups
- Consent & Preferences

**MARKETING**

- Campaigns
- Email Templates
- Email Builder
- Campaign Testing
- Automation
- Customer Journeys

**ENGAGEMENT**

- Email Tracking
- Reply Inbox
- Deliverability
- Sender Domains
- Suppression Management

**GROWTH**

- Forms
- Landing Pages
- Media Library
- AI Assistant
- Template Marketplace

**CHANNELS**

- Email
- SMS
- WhatsApp
- Push Notifications
- Transactional Email

**INSIGHTS**

- Analytics
- Reports
- Customer Journey
- Attribution
- CRM

**DEVELOPER**

- API Management
- Webhooks
- Integrations
- Developer Documentation

**ADMINISTRATION**

- Team & Permissions
- Workspaces & Brands
- Subscription & Billing
- Compliance
- Settings

**SUPPORT**

- Help Center
- Support Tickets
- Feedback

The Super Admin should have a separate application/navigation for platform administration, tenant management, global billing, provider configuration, platform monitoring, abuse management and governance.

## **5. Recommended development roadmap**

Do not try to implement all 40 modules together. Build the platform in releases.

| Phase    | Modules / capabilities                                                        | Priority |
| -------- | ----------------------------------------------------------------------------- | -------- |
| Phase 1  | Tenant, authentication, RBAC, organization, plans and billing foundation      | P0       |
| Phase 2  | Contacts, import/export, groups, lists, tags, segments and consent            | P0       |
| Phase 3  | Campaigns, email builder, templates, approval and testing                     | P0       |
| Phase 4  | Sending engine, queues, providers, domain authentication and suppression      | P0       |
| Phase 5  | Open/click tracking, reply tracking, engagement and campaign reports          | P0       |
| Phase 6  | Reply inbox, deliverability, advanced analytics and marketing calendar        | P1       |
| Phase 7  | Forms, landing pages, media library and transactional email                   | P1       |
| Phase 8  | Automation, customer journeys, API and webhooks                               | P1       |
| Phase 9  | A/B testing, AI, advanced segmentation and CRM                                | P2       |
| Phase 10 | SMS, WhatsApp, push notifications and omnichannel marketing                   | P2       |
| Phase 11 | Enterprise governance, advanced attribution, marketplace and customer success | P2       |



My recommendation

&#x20;Make Phases 1–5 your first complete commercial MVP. A customer should be able to register, create an organization, import contacts, create groups, select multiple groups, design an email, send a bulk campaign, and see delivery, open, click and reply activity.



## **6. Technical architecture and common standards**

Considering the Java-based backend direction, I recommend the following baseline.

| Layer              | Recommended technology                                           |
| ------------------ | ---------------------------------------------------------------- |
| Frontend           | React + TypeScript                                               |
| UI                 | Ant Design                                                       |
| Backend            | Java + Spring Boot                                               |
| Database           | MySQL                                                            |
| Cache              | Redis                                                            |
| Message processing | RabbitMQ initially; evaluate Kafka for high-volume event streams |
| Email providers    | Amazon SES, SendGrid, Mailgun, SMTP                              |
| File storage       | S3-compatible or Azure Blob Storage                              |
| Authentication     | Spring Security, OAuth2, JWT, MFA                                |
| Monitoring         | Micrometer, Prometheus, Grafana                                  |
| Logs               | Structured logging and centralized log aggregation               |
| API documentation  | OpenAPI / Swagger                                                |
| Deployment         | Docker and cloud infrastructure                                  |

### **Common engineering standards required across all modules**

1. **Multi-tenancy:** Every tenant-owned record must have tenant isolation and authorization.
2. **Centralized exception handling:** Standard global exception handling, validation errors and external-provider error handling.
3. **Standard API response:** Consistent success, status, message, data, pagination, errors, timestamp and path fields.
4. **Pagination:** Page number, page size, total records, total pages, has-next, has-previous, first and last.
5. **Filtering and sorting:** Reusable search, filtering, sorting and date-range functionality.
6. **Validation:** Request validation, business validation and database constraints.
7. **Logging:** Structured logs, correlation IDs and tenant-aware tracing without logging secrets or unnecessary personal data.
8. **Monitoring:** API performance, queue processing, worker health, provider failures and database performance.
9. **Security:** Encryption, secure secrets, token rotation, RBAC and API rate limiting.
10. **Audit trail:** Track important user, tenant, campaign, billing and configuration changes.
11. **Performance:** Avoid unnecessary loops and database calls; use batch operations and appropriate indexing.
12. **Reliability:** Idempotency, retry with backoff, dead-letter handling and recovery workflows.
13. **Testing:** Unit, integration, API, security, load and end-to-end testing.
14. **Data management:** Backup, restore, retention and deletion workflows.

## **7. Important product rules that should not be missed**

These are cross-module business rules, not just UI features.

- Never send promotional email to an unsubscribed, suppressed or otherwise ineligible recipient.
- Deduplicate recipients when multiple groups, lists or segments are selected.
- Keep marketing and transactional sending policies separate.
- Track open, click, reply, delivery and bounce events independently.
- Make campaign sending resumable and safe against duplicate processing.
- Verify sender domains before allowing production sending.
- Apply tenant-level sending quotas and subscription entitlements.
- Maintain consent and unsubscribe history.
- Prevent one tenant from accessing another tenant's contacts, campaigns or reports.
- Preserve campaign and template version history.
- Filter automated opens and clicks where possible.
- Handle inbound replies, auto-replies, bounced emails and unsubscribe requests correctly.
- Ensure provider callbacks and webhooks are authenticated, idempotent and retryable.

## **8. Final product recommendation**

The 40 modules above form the proposed complete functional scope. Some capabilities, such as SMS, WhatsApp, AI, CRM and the marketplace, are advanced expansions rather than MVP dependencies.

For the first release, focus on the complete email marketing lifecycle:

## **MailPilot – Core customer journey**

1. **Register organization**

   Create tenant, workspace and admin user.
2. **Configure email domain**

   Verify SPF, DKIM and DMARC.
3. **Import contacts**

   Upload CSV/Excel and map contact fields.
4. **Create groups and segments**

   Organize recipients and build distribution groups.
5. **Create campaign**

   Design email, configure sender and select multiple groups.
6. **Test and approve**

   Validate links, preview email and complete approval.
7. **Send bulk email**

   Process eligible recipients through the queue and workers.
8. **Track engagement**

   Capture delivery, opens, clicks, replies and bounces.
9. **Manage replies**

   View incoming messages in the shared inbox.
10. **Analyze performance**

    View campaign, group, recipient and revenue reports.

**One important architecture decision:** build the contact, group, campaign, sending, tracking and analytics modules as separate logical components with clear responsibilities. They can initially run in a modular Spring Boot application; you do not need to introduce dozens of microservices from day one.

This scope expands the original product outline while retaining its core structure and development direction.&#x20;

Pasted text(20261205-102844).txt



I can next convert this complete scope into a detailed **module-wise functional requirements document (FRD)** with screen names, submodule actions, API requirements, database entities and role permissions.