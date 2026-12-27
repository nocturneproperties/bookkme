# Privacy policy and terms of service

Two document sets, each in English (`.en.md`), Polish (`.pl.md`) and Ukrainian (`.uk.md`):

| Folder | For | Who is the controller |
|---|---|---|
| `bookkme/` (not in the public repository) | The BookkMe service at bookkme.com, operated by us for many businesses | BookkMe for accounts; each business for its workspace records, with BookkMe as processor |
| [`template/`](template) | A business running its own copy of BookkMe under [`LICENSE-SELF-HOSTING.md`](../../LICENSE-SELF-HOSTING.md) | That business for its deployment |

| Document | English | Polish | Ukrainian |
|---|---|---|---|
| Self-hosting privacy policy | [EN](template/privacy-policy.en.md) | [PL](template/privacy-policy.pl.md) | [UK](template/privacy-policy.uk.md) |
| Self-hosting terms | [EN](template/terms-of-service.en.md) | [PL](template/terms-of-service.pl.md) | [UK](template/terms-of-service.uk.md) |

The BookkMe texts are published at the addresses under [Before publication](#before-publication); the templates are drafts with unresolved operator details. The [legal sources](#legal-sources) list the rules to check. The common text can be adapted to different countries; it does not establish compliance everywhere. Determine the operator's establishment, target markets and applicable rules before publication. Selecting Polish or Ukrainian does not select Polish or Ukrainian law, and in the templates none of the translations automatically prevails over the others; in the BookkMe set the Ukrainian version prevails where versions differ (operator decision 2026-12-04).

The server records document versions through the existing acceptance API ([publishing instructions](../legal-documents.md)). The privacy-policy record documents receipt of information; it must not be presented as blanket consent. Separate consent, where needed, requires its own purpose, affirmative action, evidence and withdrawal route. No application behaviour was changed in this document revision.

## Keeping the texts accurate

The whole procedure, from noticing that a change affects the texts to the version taking effect, with the notice periods and who does what, is in [Updating the legal documents](updating.md).

When a change affects the statements below, update both sets in all three languages in the same change, and the annexes of the BookkMe data processing agreement (workspace data, retention, security measures, subprocessors, standard contractual clauses), which is kept with the BookkMe texts. Keep placeholders, numbered sections, retention values and legal meaning aligned. The same change also updates BookkMe's record of processing activities (Article 30, `bookkme/records-of-processing.en.md`, English only, internal): its section 6 lists the triggers, which include any table or column that holds personal data, a processor, a retention period or a security measure; check it against the `docs/database/` ER diagrams with every such release and review it in full yearly with the transfer impact assessment. Publish a new BookkMe document version after completing the relevant publication steps; never overwrite a version that was announced or published ([when a correction is allowed](updating.md#4-new-version-or-correction)).

| Statement | Decided by |
|---|---|
| A new version of the terms applies to an existing user only after they accept it in the app, and silence is not acceptance; exporting data and deleting the account never need it. The BookkMe set also promises 15 days of notice | [Updating the legal documents](updating.md#5-choose-the-effective-date), the acceptance prompt in `bookkme-client` |
| Data collected per account, device, business, employee, client and appointment | Entities in `service/*/domain/api` |
| Account deleted after 3 years without use, warnings at 60, 30 and 7 days; owner exception while another business member remains active | `HandleDormantAccountsImpl` |
| Device deleted after 30 days without use | `DeleteInactiveDevicesImpl` |
| Email code valid 10 minutes | `EmailCodeIssuerImpl.CODE_LIFETIME` |
| Client retention 12 to 120 months, 36 by default | `Business.CLIENT_DATA_RETENTION_MONTHS_RANGE` |
| Requests deleted 60 days after their slot ends; erasure records and tombstones after 60 days | `docs/agents/personal-data.md` |
| Client erasure clears contact details and note, while cancellation and price-adjustment reasons remain; only employees write those reasons, and the terms forbid personal details in them | `AppointmentDataSourceImpl.eraseClientDetails`, `CancelAppointmentImpl` |
| Data export once a day, kept 72 hours | `library.export.DataExports` |
| An account deleted in the app is erased 7 days after the request, keeps working until then, can be cancelled in the app (signing in doesn't cancel it), with notices on request, 2 days and 1 day before, and on cancellation; a deletion hold refuses the request and holds a pending one; a deletion requested by email is scheduled the same way once confirmed (`bookkme account erase`), and staff cancel it when the person writes (`account keep`); `account erase --now` skips the 7 days only where the request procedure says so. While a deletion is pending, the owner and staff who may update appointments in each business the person works for (not one they own) are told, and told again on cancellation; the person is hidden from client booking, can't be booked past the deletion date and can't join a business | `DeleteAccountImpl.GRACE_PERIOD`, `HandleScheduledAccountDeletionsImpl`, request procedure 5.3 and 5.4, `UpdateEmployeeDepartureImpl`, `JoinBusinessImpl` |
| Anyone signed in sees the name, services, working hours, days off, extra working days and free times of a business's employees who are not suspended, never their contact details or permissions | `GetBookableEmployeesImpl` (`BookableEmployee.schedule` carries the days off and extra working days), the free-slots route |
| Account deletion and the personal data export are confirmed with a passkey or, in the Telegram Mini App, through a message from the bot; client deletion and business data exports only with a passkey | `ActionConfirmationGate`, Telegram confirmation (server #210, client #211; not built yet, restore the email wording if it doesn't ship before publishing) |
| Clients are found by keyed hashes of 2 to 4 letter prefixes of their first and last name, and by keyed hashes of their full email address and phone; appointments by a keyed hash of the client's full name | `ClientSearch`, `ClientNameTokenTable`, appointments `client_name_index` |
| Each client's count of appointments other than cancelled ones and of no-shows is stored, not computed per request; it is deleted when the client record is erased, the client's account is deleted or the business is deleted, and the migration that adds it (0.22.0) backfills it only for clients that were never erased | `ClientAppointmentStatsDataSource`, appointments `V15` |
| An erased employee's name is removed from appointments and requests, which keep their user id of no account; their upcoming appointments and pending requests in a business they don't own are kept, not cancelled, and that business is told so it can give them to another employee | appointments erasure handlers (`DeleteUserAppointmentDataImpl`), `docs/agents/personal-data.md` |
| A business's booking link name is public; a replaced name keeps leading to the business for 90 days, at most 3 changes in 90 days, and all names go with the business | `BusinessLinkPolicy`, `business-deleteReleasedBusinessLinks`; only the BookkMe set describes it, since a self-hosted copy serves one business whose own name it is |
| Logs 14 days, backups 30 days (BookkMe production) | `cli/deployment/prod/monitoring/loki/loki.yml`, `cli/deployment/prod/backup` |
| Undelivered events kept 30 days | `ExhaustedEventReplayerImpl.DEFAULT_RETENTION` |
| Profile changes propagate to client and employee records; duplicate client records merge by confirmed email | `SyncUserProfileImpl` |
| Business deletion follows owner-account deletion and deletes employees, clients, services and appointments | `BusinessEventHandlerImpl`, appointments `BusinessEvent.Deleted` handler |
| Providers include Firebase Cloud Messaging, an email provider, Cloudflare and hosting. The app's emails go out through the email provider's mail API from one mailbox, which keeps a copy of each in its Sent folder | Notification and email senders, deployment configuration |
| Emails carry no open or click tracking; sent copies are deleted from the sending mailbox 5 years after sending | The email sender posts plain text and HTML bodies through a mail API that offers no tracking; the weekly job `auth-deleteExpiredSentEmails` deletes copies older than 5 years |
| Telegram sign-in stores the Telegram user id, name and username (refreshed at every Telegram sign-in) and gives the account a placeholder email that is never mailed; the username is copied to the user's client records in every business, and from 0.22.0 staff may also enter one on a client without an account, replaced by the profile's (or removed) when the client links an account; the bot sends notifications, and account notices when there is no real email, to users who chose Telegram. Telegram is described as an independent controller chosen by the user, not a processor or subprocessor; the template marks all of it optional with `[With Telegram]` | `SignInWithTelegramImpl`, `ChangeTelegramUsernameImpl`, `ChangeTelegramUsernameClientImpl`, `TelegramNotificationSender`, `CreateClientImpl`, `UpdateClientImpl`, `ImportClientsImpl`; operator decision 2026-11-26 |
| Minimum account age 16 | Product decision; contractual capacity and guardian authorisation depend on local law |
| Crashlytics off by default and sent only after the user turns it on in Settings → Account → Privacy (consent); no deliberate attached user id; Firebase Analytics and advertising ids disabled | Client `firebase_crashlytics_collection_enabled=false` in `AndroidManifest.xml` and `FirebaseCrashlyticsCollectionEnabled=false` in `Info.plist` (2026-11-11) |
| Google starts Crashlytics removal after 90 days rather than guaranteeing completion by then | Firebase privacy/retention documentation |
| Appointment history has no age-based expiry while the business exists; client/account erasure rules still apply | Operator decision confirmed on 2026-11-09; current server behaviour |
| No in-app contact form; support is by email only. BookkMe keeps support correspondence 24 months after the last message, longer only for a legal claim | Contact form removed from server and app, prod holds no contact-form records; support retention decided by the operator on 2026-11-11 and applied in the support mailbox |
| Only BookkMe's employees and director access production data, from the countries where they are located, never from Ukraine; no list of access countries is offered | Operator decisions on 2026-11-11 and 2026-11-12 |
| Contacts read locally for client import; only selected contacts uploaded | Client `DeviceContactsDataSource`, `ImportClientsImpl` |
| System device name and per-install device id; local data cleared on sign-out | Client `library/device`, `LogOutAction`, `docs/database/preferences.md` |
| No location access, no photo access except the image chosen as a business logo in the system picker, and no other SDKs | Client manifests and dependency inventory; recheck current builds |
| A business can stop taking online bookings from a client; the time it did so is stored on that business's client record, returned to its staff and in both data exports, kept when the record is linked or merged, and deleted with it; the app doesn't tell the client (0.25.0) | `client.suspended_at`, `GetAppointmentBookingContextImpl`, `SyncUserProfileImpl` |
| A business logo is optional and readable by anyone without signing in (0.24.0) | `GET /api/business/{id}/logo` (`BusinessLogo.kt`) |
| The Mini App keeps sign-in tokens only in memory while it is open and signs in through Telegram again at every launch; its copy of the data and the language choice stay in Telegram's browser storage | Client `InMemoryPreferencesFactory`, `docs/database/README.md` (Encryption at rest) |
| A demo account needs no name or email address and is deleted with its business 7 days after its 14 days end, unless it is made a full account | `DemoAccountPolicy`, `DeleteExpiredDemoAccountsImpl` |
| Someone who lost their passkeys can restore access with an emailed code while recovery is open, and is told about it (0.24.0) | `docs/email-verification.md`, Account recovery |
| Encryption is TLS, the whole database at rest under one server key, and backups encrypted with a private key kept off the servers. On top of that (crypto-shredding, 0.18.0), each person's name, email, phone, notes, client description and notification targets are encrypted with their own key, wrapped by a master key outside the database; lookups use keyed hashes. Erasure destroys the key and key backups are kept 7 days, so those fields are unreadable in every backup 7 days after erasure; other deleted data leaves backups as they expire within 30 days, with erasures repeated after a restore. Cancellation, decline and price-adjustment reasons are not encrypted per person | `cli/deployment/prod/monolith/db/my.cnf`, `cli/deployment/prod/backup/backup.sh`, erasure records in `docs/agents/personal-data.md`; per-person encryption: the `subject_key` table in each service and its separate 7-day backup, scope decided by the operator on 2026-11-03 (implemented in 0.18.0: keys left out of the binlog and the nightly dump, a key dump every 5 minutes kept 7 days, and every restore destroying again the keys in the binlogged `shredded_subject` lists) |

Both document sets already describe the per-person encryption shipped in 0.18.0: the privacy policies' retention table and sections on deletion and protection, the BookkMe DPA's section 10.2 and Annexes 1 and 2, section 5 of the transfer impact assessment, and section 5 of the record of processing. Publish the BookkMe 2027-01-01 texts only after 0.18.0 runs in production and every existing row has been encrypted. If the encryption slips past that release, restore the earlier wording (deleted data leaves backups within 30 days, no per-person keys) in all three languages before publishing. The implementation must keep what the texts promise: the encrypted fields listed above, the master key outside the database, the key destroyed in the erasure's own transaction, key backups kept no longer than 7 days (only the newest one outlives that, while key backups have stopped, which `KeyBackupMissing` reports within 30 minutes), and a restore that takes the newest key backup and destroys again every key shredded after it. The transfer impact assessment's conclusion does not depend on it, because the service must still decrypt the data to run, so a compelled disclosure is limited by where it can be accessed from, not by the encryption.

BookkMe's hosting provider is named only in Annex 3 of the BookkMe DPA, which a business needs for Article 28(2); the privacy policies and every committed file say “our hosting provider” and the actual countries. Copies of every subprocessor's terms and DPA are kept with the BookkMe texts in `bookkme/provider-agreements/`, dated by fetch; add a new copy when a provider revises one. The self-hosting template can name that deployment's hosting provider. Do not replace real hosting or processing countries with generic wording simply to make a document reusable.

## Values shared by both document sets

Replace every placeholder in the documents you publish. Resolve each optional square-bracket block independently: keep the applicable wording and remove its instruction, or remove the entire block. DPO, EU representative and UK representative are separate decisions. Their placeholders disappear if the corresponding blocks do not apply.

Each numbered heading carries an anchor (`<a id="section-N"></a>`) that the table of contents, the cross-references within a document and the links between the Privacy Policy and the Terms point to. Keep the anchors when you publish, and when you add, remove or renumber a section, update the contents list, every `#section-N` link and the links from the other document. The postal address appears only in the Contact section; the opening paragraph names the operator and country and points there.

| Placeholder | Required value |
|---|---|
| `{{VERSION}}`, `{{EFFECTIVE_DATE}}` | Immutable document version and date of effect, aligned with `legal_document_version`; every translation of that version has the same meaning |
| `{{PRIVACY_EMAIL}}`, `{{SUPPORT_EMAIL}}` | Monitored privacy and support contacts; they may be the same address |
| `{{PRIVACY_POLICY_URL}}`, `{{TERMS_URL}}` | Current-version addresses of the published Privacy Policy and Terms of Service; the documents link to each other's sections by appending `#section-N` |
| `{{DATA_PROTECTION_LAW}}` | Actual applicable privacy laws after establishment and target-market assessment, including local supplements where relevant |
| `{{SUPERVISORY_AUTHORITY}}` | Name, website and contact details of the relevant privacy regulator; preserve GDPR complaint options in the text |
| `{{GOVERNING_LAW}}` | Chosen contract law with mandatory consumer protections preserved; it does not select the only applicable privacy law |
| `{{COURTS}}` | Lawful agreed venue for disputes with business users only; it must not override protected consumers' jurisdiction rights |
| `{{TRANSFER_SAFEGUARDS}}` | Templates only: the complete deployment-specific transfer description, including remote access. Identify applicable mechanisms and supplementary measures and how to obtain a copy. BookkMe's notice states its access arrangement directly |
| `{{EMAIL_PROVIDER}}`, `{{EMAIL_LOCATION}}` | The provider whose mailbox and mail API send the app's emails, and the countries where it stores and processes them |
| `{{EMAIL_RETENTION}}` | How long sent copies stay in the sending mailbox: 5 years, after which the server deletes them within a week. Emails carry no open or click tracking |
| `{{SUPPORT_RETENTION}}` | Templates only, default 24 months after the last message in the conversation, longer only for a legal claim; BookkMe's notices state that default. Support is by email only; align the mailbox/helpdesk process |
| `{{COMPLAINT_RESPONSE_TIME}}` | Actual complaint deadline meeting each target market's rules, including any shorter mandatory deadline; do not copy the privacy-rights deadline |
| `{{CONSUMER_INFORMATION}}` | Local pre-contract disclosures, applicable withdrawal conditions and model form, conformity remedies, and relevant ADR information; state any actual participation obligation or commitment |
| `{{TECHNICAL_REQUIREMENTS}}` | Verified OS and app requirements, internet and email access, passkey support, compatibility and accessibility information; make available before sign-up |
| `{{DPO_NAME}}`, `{{DPO_EMAIL}}` | DPO identity and contact, only if appointed |
| `{{EU_REPRESENTATIVE}}` | Article 27 GDPR representative identity and contact where required |
| `{{UK_REPRESENTATIVE}}` | UK GDPR representative identity and contact where required |

Use market-specific additions where required rather than hiding differences behind the generic placeholders. A Polish translation does not by itself supply the Polish consumer disclosures. Review Polish complaint handling, electronic-service rules and consumer-law applicability before targeting Poland; see the [legal sources](#legal-sources).

## BookkMe operator details

| Placeholder | Required value |
|---|---|
| `{{COMPANY_NAME}}`, `{{COMPANY_FORM}}`, `{{COMPANY_REGISTRATION_NUMBER}}` | Actual operator legal name, form and public registration identifier |
| `{{COMPANY_ADDRESS}}`, `{{COMPANY_COUNTRY}}` | Registered postal address and country; no assumed establishment country |
| `{{DPA_URL}}` | Published, versioned URL of the BookkMe data processing agreement, incorporated into business-owner terms; it is drafted with the BookkMe texts in all three languages and uses the same operator placeholders |

## Self-hosting details

Copy `template/` into your site and adapt it to your actual deployment and services.

| Placeholder | Required value or default |
|---|---|
| `{{SERVICE_NAME}}` | Name shown to clients, such as “Studio Nova Booking” |
| `{{BUSINESS_NAME}}`, `{{BUSINESS_LEGAL_NAME}}` | Trading name and registered legal name; add locally required registration details before publication |
| `{{BUSINESS_ADDRESS}}`, `{{BUSINESS_COUNTRY}}` | Registered postal address and country |
| `{{HOSTING_PROVIDER}}`, `{{HOSTING_LOCATION}}` | Actual hosting provider and server, database and backup countries |
| `{{CLIENT_RETENTION_MONTHS}}` | Configured value from 12 to 120, default 36; justify the period for the data and purpose |
| `{{LOG_RETENTION}}`, `{{BACKUP_RETENTION}}` | Actual deployment values; repository production defaults are 14 days and 30 days |
| `{{KEY_BACKUP_RETENTION}}` | How long the deployment's backups keep the per-person keys (`subject_key`), after which an erased person's encrypted details can't be read from any backup; repository production default 7 days. Never longer than `{{BACKUP_RETENTION}}`, and the master key must be kept outside the database |
| `{{RECORD_KEEPING_LAW}}` | A specific applicable record-keeping obligation, if any; the app does not automatically implement legal holds |
| `{{INDIRECT_NOTICE_METHOD}}` | Actual method and timing for informing imported clients and employees without accounts; ensure required source information reaches them |
| `{{WHO_HAS_ACCESS}}` | Actual people or roles with production access |
| `{{MINIMUM_AGE}}` | Supported minimum account age; default 16, subject to capacity and local child-protection assessment |
| `{{RESPONSE_TIME}}` | Actual deadline for privacy requests outside GDPR; the text separately preserves the GDPR one-month deadline and shorter mandatory periods |
| `{{CURRENCY}}`, `{{PAYMENT_TERMS}}` | Currency and payment method for booked services |
| `{{SERVICE_TERMS_REFERENCE}}` | Accessible terms for the underlying services, provided before booking |
| `{{CANCELLATION_POLICY}}`, `{{LATE_MINUTES}}` | Lawful cancellation/no-show terms and tolerated lateness, disclosed before booking |
| `{{ALTERNATIVE_CONTACT}}` | Working alternative booking channel, such as a phone number or email |
| `{{OPERATOR_NAME}}` | Contractor operating the deployment, if applicable; conclude the required processing agreement |

Sign-up codes and notification emails go through the email provider's mail API and push notifications use Firebase Cloud Messaging in the current implementation; preserve those disclosures unless the implementation actually changes. Remove the Cloudflare row if that deployment does not use it. The optional Crashlytics content must match the actual app build and consent configuration. Every bracketed passage that mentions Telegram is optional, whether labelled (`[With Telegram]`, `[With Telegram: …]`, `[If you turn on Telegram sign-in or notifications: …]`) or not (`[ or Telegram]`, `[ and chats]`, `[ an account by Telegram user ID,]`, `[ or, in the mini app, through a message from our Telegram bot]` and the like). Keep the sign-in and mini app passages only when `APPLICATION_TELEGRAM_BOT_ID` is set, and the notification and bot message passages only when `APPLICATION_TELEGRAM_BOT_TOKEN` is set; remove all of them on a deployment without Telegram. When you keep any, give the bot your privacy policy's URL in BotFather.

Deleting the owner's account deletes the business and all its employees, clients and appointments. The same can happen after 3 years without use, subject to the active-member exception. Export required business records first and arrange any separate legally required retention.

## Before publication

1. Assess the operator's establishment and target markets against the [legal sources](#legal-sources), obtain local legal review, and resolve every placeholder and optional block in all published languages.
2. The BookkMe-to-business DPA is published; keep its commitments: publish a new DPA version before a subprocessor change takes effect, and notify business owners of a breach without undue delay, following the breach procedure kept with the BookkMe texts (`bookkme/breach-procedure.en.md`, internal), which records every breach in `bookkme/breach-log.en.md`. The providers' standard terms incorporate their DPAs; copies of the current versions are kept in `bookkme/provider-agreements/`, whose index lists what to confirm in each provider account (contracting entity, server locations, legacy terms).
3. The standard contractual clauses in the DPA (section 7.4, Annex 4) are settled (operator, 2026-11-12): Module Two for EU businesses transferring to BookkMe in Ukraine, Polish law and courts as the fallback, used although the Commission does not intend the 2021 clauses for an importer already subject to the GDPR under Article 3(2). Revisit when the Commission adopts the clauses it announced for that case. The transfer impact assessment Clause 14 requires is kept with the BookkMe texts (`bookkme/transfer-impact-assessment.en.md`, 2026-12-04); review it yearly or on one of its triggers (martial law ending, a new Ukrainian data law, a request from an authority), and give it to a business on request.
4. Only BookkMe's employees and director access production data, from where they are located and never from Ukraine (operator decisions 2026-11-12). Their access from abroad is not a Chapter V transfer, since they are not a separate recipient (EDPB Guidelines 05/2021), so no list of access countries is kept or promised. A contractor or anyone else outside the company would be a processor: give them a data processing agreement, add them to the DPA's Annex 3 and the policies, and document the transfer before they get access. That covers everything holding personal data: the database, NocoDB, backups, logs, the support and sending mailboxes and the Firebase and Cloudflare dashboards. The named providers' published mechanisms are linked; assess any necessary supplementary measures, and do not treat ordinary service necessity as a general transfer exemption.
5. Crashlytics is now off by default and opt-in in the app. Clean install, opt-in, opt-out and upgrade were tested on both platforms on 2026-12-24; repeat after a change to the setting or a major Firebase update. The BookkMe website set no cookies when checked on 2026-12-27 and keeps only the light or dark theme in the browser; check again when it gains a new script or service.
6. Record the chosen business-lifetime appointment history without adding an age-based deletion job, preserve client/account erasure and handle retained personal text appropriately. Delete support mail after 24 months in the mailbox. Sent copies are deleted from the sending mailbox 5 years after sending; state that period in the notices. Emails carry no tracking. Check encryption and restore controls.
7. Establish complaint and moderation handling, with deadlines and review of errors. Privacy requests follow the request procedure kept with the BookkMe texts (`bookkme/subject-request-procedure.en.md`, internal, 2026-11-12): deadlines, identity checks without new documents, erasure for people who can't use the app, requests about a business's records passed to the business and never acted on alone, answer templates, and a log (`bookkme/subject-request-log.en.md`). A restriction or legal hold is a `deletion_hold` flag staff set on an account or client, which the dormancy and client retention jobs skip. Its remaining gaps (phone editing and export without the app wait for the client-facing web interface; account recovery needs the mailbox) are listed in its section 11. Set up legally required advance notices and durable confirmations; an in-app acceptance prompt alone is not evidence these processes work.
8. BookkMe is free during launch and will be paid later (Terms section 3): announce prices at least 30 days before they apply and charge nothing without the user's explicit agreement. Complete target-market consumer information and verify technical requirements, account age/capacity rules and underlying booking terms.
9. Publish all three languages under immutable URLs for the same version, for example language-specific pages linked by a version landing page. Then publish each version in the database as described in [publishing instructions](../legal-documents.md). Its single `url` must let users reach every published language of that version; provide visible language links even when choosing a default from browser settings. Publish a new version for any previously published text that needs correction. BookkMe has no separate account deletion page: in Google Play's data safety form, give `https://bookkme.com/privacy#section-10` as the account deletion URL, since that section names BookkMe and explains deletion in the app and by email to legal@bookkme.com.

Live since the 2026-12-01 versions (checked 2026-12-24). Each document's text refers to the others by its current-version address, which shows the latest version and links to every earlier one, so a new DPA version for a subprocessor change does not force a new Terms version. The `legal_document_version` row stores the immutable version address.

| Document | Current version | Version 2027-01-01 |
|---|---|---|
| Privacy Policy | `https://bookkme.com/privacy` | `https://bookkme.com/privacy/2027-01-01` |
| Terms of Service | `https://bookkme.com/terms` | `https://bookkme.com/terms/2027-01-01` |
| Data Processing Agreement | `https://bookkme.com/dpa` | `https://bookkme.com/dpa/2027-01-01` |

## Legal sources

Primary sources for the assessment before publication, checked on 2026-11-09. Use the provisions in force on your launch date.

Consent must be specific and distinguishable from a contract or privacy notice; consent and contractual necessity are different grounds. See the [European Commission's legal-bases guidance](https://commission.europa.eu/law/law-topic/data-protection/information-business-and-organisations/legal-grounds-processing-data_en) and the [EDPB guidance on contractual necessity](https://www.edpb.europa.eu/system/files/2026-03/edpb-summary-guidelines2-2019-contractual-necessity-online-services_en.pdf).

The GDPR requires appropriate conditions for sensitive data, transparent notices, request handling, processor arrangements and international transfers. Relevant provisions are Articles 5–9, 12–14, 17–22, 27–28, 32–36, 44–49 and 77. The ordinary rights-response period is one month; permitted extensions require timely explanation. Indirect collection raises separate notice obligations. These references identify review areas; they do not establish that a particular basis or transfer mechanism is available to you. See the [GDPR official text](https://eur-lex.europa.eu/legal-content/EN/TXT/PDF/?uri=CELEX%3A32016R0679).

Device-storage and access rules are separate from the GDPR basis. Their scope extends beyond cookies, so an opt-out and legitimate-interest wording do not resolve whether default-on diagnostics need prior consent. Exemptions need an assessment of the actual operations and local rules. See [EDPB Guidelines 2/2023, final version](https://www.edpb.europa.eu/system/files/2024-10/edpb_guidelines_202302_technical_scope_art_53_eprivacydirective_v2_en_0.pdf).

For relevant EU digital-service contracts, conformity remedies and modifications have statutory conditions; withdrawal has its own scope and exceptions. A service being free does not, by itself, answer whether those regimes apply. See [Directive 2019/770, Articles 3 and 19](https://eur-lex.europa.eu/legal-content/EN/ALL/?uri=CELEX%3A32019L0770) and [Directive 2011/83, Articles 3, 6 and 9–16](https://eur-lex.europa.eu/legal-content/EN/ALL/?uri=CELEX%3A32011L0083).

Choice of contract law and international jurisdiction are distinct, with protected consumer rules. Both document sets preserve those rules. See [Rome I, Article 6](https://eur-lex.europa.eu/legal-content/EN/TXT/?uri=CELEX%3A32008R0593) and [Brussels I bis, Articles 17–19](https://eur-lex.europa.eu/legal-content/EN/ALL/?uri=CELEX%3A32012R1215).

For Poland, the electronic-service terms must address scope, technical requirements, prohibited illegal content, contract formation/termination and complaints, and be available before contracting in a form users can retain. See [the Electronic Services Act, Article 8, consolidated text](https://eli.gov.pl/api/acts/DU/2002/1204/text/U/D20021204Lj.pdf). Where the Consumer Rights Act applies, check Articles 7a, 7aa, 12, 27–38 and 43h–43q: complaint responses generally have a 14-day deadline with consequences for silence, some sole traders receive protection, and adverse digital-service changes can require durable notice and termination rights. Applicability to this free service and each booked service requires assessment. See [the Consumer Rights Act, consolidated text](https://isap.sejm.gov.pl/isap.nsf/download.xsp/WDU20140000827/U/D20140827Lj.pdf). The consolidated files also mark future amendments.

If businesses publish their profiles to people in the EU, assess whether the Digital Services Act applies, in which service category, and what it requires for reports, moderation, contact points and a representative. See [the DSA, including Articles 11–17, 19–20 and 30](https://eur-lex.europa.eu/legal-content/EN/TXT/?uri=CELEX%3A32022R2065). App stores have their own reporting and blocking requirements.
