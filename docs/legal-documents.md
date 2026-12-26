# Legal documents

The user service records which version of the privacy policy and the terms of service each user accepted, and when. The server publishes the version in effect. Sign-up must record the version in effect of every published document under the current product rules. After that, the app compares the version in effect with what the user accepted and asks them to accept a new one; the server doesn't block an existing user who hasn't.

The texts themselves, for BookkMe and as a template for self-hosting businesses, are in [`docs/legal/`](legal/README.md), in English, Polish and Ukrainian. Complete the operator details and publication dependencies in that README and the [legal review](legal/legal-review.md) before publication.

The data processing agreement (DPA) is a third published document, `DATA_PROCESSING_AGREEMENT`. It is accepted by a person like the other two and recorded the same way, but only someone who runs a business has to accept it; see [Data processing agreement](#data-processing-agreement) below.

The API calls both records “acceptance”; for a privacy policy this documents receipt of information, not blanket consent to processing. The client must distinguish accepting the terms from acknowledging privacy information. Any purpose-specific consent required by applicable law needs a separate flow and record; this API does not provide one.

## Publishing a version

A version is a row in `user.legal_document_version`. There is no admin route. BookkMe's own versions are published with `bookkme prod legal publish`, which checks the pages first and records who published the version ([operator guide](operator-guide.md#publish-a-legal-document-version)). Until `bookkme` is released, insert the row in NocoDB through the `user` source that logs in as `nocodb_writer`, which may only read and insert rows of this table (no `UPDATE` or `DELETE`, no other table; see NocoDB in `deployment/ansible/README.md`).

If you run your own copy, insert the row with this statement:

```sql
INSERT INTO `user`.legal_document_version (document, version, url, effective_at)
VALUES ('PRIVACY_POLICY', '2026-11-03', 'https://bookkme.com/privacy/2026-11-03', '2026-11-03 00:00:00');
```

- `document` is `PRIVACY_POLICY`, `TERMS_OF_SERVICE` or `DATA_PROCESSING_AGREEMENT` (stored by name).
- `version` is any string up to 32 characters, unique per document. A date is the convention.
- `url` is where the app links to the text of that version (up to 512 characters). Link to a page that keeps this version's text, not to one that always shows the latest, so the record still shows what the user read.
- Each version's page must give visible links to its English, Polish and Ukrainian texts. The single stored URL can point to a version-specific language selector; every translation must retain that version's meaning and remain available. Language does not select governing law or override mandatory local rights.
- `effective_at` is a UTC time. The version in effect is the row with the latest `effective_at` that has passed, so a version can be published ahead and takes effect on its own. Until then, nobody can accept it and `GET /api/user/legal` still returns the previous one.

A document with no row in effect is left out of both read routes and needs no acceptance at sign-up. Publishing a privacy policy or terms version makes it required for every sign-up from that moment, and publishing any version, the DPA included, makes it required for creating a business and for starting a demo from that moment, so publish it when the text is live at its link.

### Announcing a version

`bookkme prod legal announce` tells people about a published version before it takes effect ([operator guide](operator-guide.md#announce-a-legal-document-version)). It marks the accounts in `user.legal_document_notice` and sets the version's `announced_at` and what changed (`change_en`, `change_uk`, `change_pl`) in one transaction. The job `user-announceLegalDocuments` then takes 12 marks every 10 minutes and, for each, deletes the mark and queues the notice in one transaction. Everyone with a real email address gets it by email, whatever their settings, and by push and Telegram where those are on. See [React to an announced legal document](operations/notifications/on-legal-document-announced.md).

If you run your own copy, mark the accounts yourself, once per version:

```sql
START TRANSACTION;
INSERT INTO `user`.legal_document_notice (document, version, user_id)
SELECT v.document, v.version, p.id
FROM `user`.legal_document_version v JOIN `user`.profile p
WHERE v.document = 'PRIVACY_POLICY' AND v.version = '2026-11-03'
  AND v.announced_at IS NULL AND v.effective_at > UTC_TIMESTAMP(6);
UPDATE `user`.legal_document_version
SET announced_at = UTC_TIMESTAMP(6), change_en = 'What changed',
    change_uk = 'Що змінилося', change_pl = 'Co się zmieniło'
WHERE document = 'PRIVACY_POLICY' AND version = '2026-11-03' AND announced_at IS NULL;
COMMIT;
```

For the DPA, add `AND EXISTS (SELECT 1 FROM business.business b WHERE b.user_id = p.id)` to the `INSERT`. The notice shows the text in the person's language, at most 400 characters, and the database refuses `announced_at` without all three. Nothing is left to send when `legal_document_notice` has no rows for the version.

BookkMe's own order of steps, notice periods and approvals are in [Updating the legal documents](legal/updating.md).

Never delete or edit a version once it is published. Users' acceptances reference it (the foreign key refuses to delete an accepted version), and it is the record of what they agreed to. To fix a mistake, publish a new version.

## Routes

| Route | Auth | What it does |
|---|---|---|
| `GET /api/user/legal` | none | The version in effect of each document, the DPA included, with its link (`LegalDocumentVersion`). |
| `GET /api/user/me/legal` | jwt | The same versions, the DPA included, each with the time the caller accepted it, or null (`LegalDocumentStatus`). |
| `POST /api/user/me/legal` | jwt | Records the caller's acceptance of the sent versions (`AcceptedLegalDocuments`), 204. See [Accept legal documents](operations/user/accept-legal-documents.md). |
| `POST /api/auth/sign_up` | none | `acceptedDocuments` (required, 400 without it) must name the version in effect of the privacy policy and terms, otherwise 422 `LEGAL_DOCUMENTS_NOT_ACCEPTED` (100004) and no account; a DPA version may be sent too. Recorded in the same transaction as the profile. See [Sign-up](operations/authorization/sign-up.md). Telegram sign-in follows the same rule. |
| `POST /api/auth/demo` | none | Like sign-up, but `acceptedDocuments` must also name the DPA version in effect, since a demo account gets a business. See [Demo start](operations/authorization/demo-start.md). |

Only a published version already in effect can be accepted. Anything else is 422 `LEGAL_DOCUMENT_VERSION_UNKNOWN` (100003), on sign-up too. Accepting a version again keeps the first time.

## Storage and lifetime

`user.legal_document_acceptance` keeps one row per user and accepted version, never updated, so it shows every version a user agreed to over time. The rows are deleted with the profile when the account is deleted (`ON DELETE CASCADE`), and so are the marks in `user.legal_document_notice`, which otherwise last until the notice is queued. See the [user schema](database/user.md).

## Data processing agreement

A business that uses BookkMe is the controller of its clients' data and BookkMe is its processor. The person who creates a business accepts the DPA for it, and their acceptance covers every business they own: it is kept in `user.legal_document_acceptance` with their other acceptances, shown in the privacy section of the app through `GET /api/user/me/legal`, and accepted there or on the create-business screen through `POST /api/user/me/legal` (field `dataProcessingAgreement`). It is part of the owner's personal data export and is deleted with their account.

- **Creating a business** (`POST /api/business`) is refused with 422 `BUSINESS_LEGAL_DOCUMENTS_NOT_ACCEPTED` (200057) until the caller has accepted the version in effect of every published document: the privacy policy, the terms and the DPA. The business service asks the user service once, through the same internal call that returns the owner's profile. See [Create business](operations/business/create-business.md).
- **A demo account** accepts the DPA when the demo starts, together with the privacy policy and terms, and its sample business is created on that acceptance.
- **Clients** never have to accept the DPA: sign-up and Telegram sign-in don't require it. The app should show it only to people who run a business, though `GET /api/user/me/legal` lists it for everyone.
- **A new version** doesn't stop an existing business: the owner keeps working, the app sees the version as not accepted in `GET /api/user/me/legal` and asks them to accept it, and they can't create another business until they do.
- While no DPA version is published (a self-hosting business has no processor agreement with itself), nothing asks for one.
