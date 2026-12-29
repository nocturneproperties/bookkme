[← Database ER diagrams](README.md)

# Business service

Largest schema — a business, its staff, services and clients.

```mermaid
erDiagram
    BUSINESS ||--o{ BUSINESS_DASHBOARD : "has"
    BUSINESS ||--o{ BUSINESS_LINK : "is opened by (cascade delete)"
    BUSINESS ||--o{ BUSINESS_LINK_CHANGE : "counts link changes (cascade delete)"
    BUSINESS ||--o| BUSINESS_LOGO : "shows (cascade delete)"
    BUSINESS ||--o{ BUSINESS_DAY_OFFS : "has"
    BUSINESS ||--o{ BUSINESS_EXTRA_WORK_DAY : "opens (cascade delete)"
    BUSINESS ||--o{ BUSINESS_PERMISSION_GRANTS : "grants"
    BUSINESS ||--o{ BUSINESS_WORKING_HOURS : "has"
    BUSINESS ||--o{ CLIENT : "has"
    CLIENT ||--o{ CLIENT_NAME_TOKEN : "is found by"
    BUSINESS ||--o{ EMPLOYEE : "employs"
    BUSINESS ||--o{ EMPLOYEE_INVITATION : "sends"
    BUSINESS ||--o{ SERVICE_GROUP : "defines"
    BUSINESS ||--o{ SERVICE : "offers"
    BUSINESS ||--o{ EMPLOYEE_CAN_PROVIDE_SERVICE : "scopes"
    EMPLOYEE ||--o{ EMPLOYEE_CAN_PROVIDE_SERVICE : "can provide"
    SERVICE ||--o{ EMPLOYEE_CAN_PROVIDE_SERVICE : "provided via"
    EMPLOYEE ||--o{ EMPLOYEE_DAY_OFFS : "has"
    EMPLOYEE ||--o{ EMPLOYEE_EXTRA_WORK_DAY : "opens (cascade delete)"
    EMPLOYEE ||--o{ BUSINESS_PERMISSION_GRANTS : "holds (cascade delete)"
    EMPLOYEE ||--o{ EMPLOYEE_WORKING_HOURS : "has"
    SERVICE_GROUP ||--o{ SERVICE : "groups"

    BUSINESS {
        uuid id PK
        uuid user_id "logical FK -> user.profile.id (owner); indexed, one user may own several businesses"
        string name
        string description
        string address
        double latitude
        double longitude
        string currency
        string timezone
        byte working_days
        int client_data_retention_months "default 36, 12 to 120; a client inactive longer than this is deleted"
        int max_employees "nullable; operator override of the employee limit, NULL means 100"
        int max_clients "nullable; operator override of the client limit, NULL means 20000"
        int max_services "nullable; operator override of the service limit, NULL means 300"
        int max_service_groups "nullable; operator override of the service group limit, NULL means 50"
        boolean demo "default false; set when a demo account creates the business (or business seeds the sample one), cleared on AuthEvent.DemoUpgraded; exposed as Business.demo for a Demo badge"
        timestamp demo_started_at "nullable; when the demo account was started, copied from AuthEvent.DemoAccountCreated with demo_expires_at and demo_kind and cleared with demo; exposed together as Business.demoDetails"
        timestamp demo_expires_at "nullable; copy of authentication.demo_expires_at at the demo's start, not kept in step with later manual changes there"
        string demo_kind "nullable; DemoBusinessKind the demo was started with (GENERAL, BEAUTY, FITNESS, TUTORING, HEALTH or EMPTY)"
        boolean schedule_set "default false; set when PUT /api/business/{id} carries a schedule, never cleared; exposed as Business.scheduleSet"
        string logo_version "nullable; first 16 hex digits of the stored logo's SHA-256, written with business_logo; exposed as Business.logo"
        string instagram
        string telegram
        string viber
        string whatsapp
        string phone
        timestamp created_at
        timestamp updated_at
    }

    BUSINESS_LOGO {
        uuid business_id PK, FK "cascade delete with the business"
        string format "PNG or JPEG"
        blob image "MEDIUMBLOB; the upload re-encoded without metadata, at most 256x256 px, served publicly by GET /api/business/{id}/logo"
    }

    BUSINESS_DASHBOARD {
        uuid id PK
        uuid user_id UK "logical FK -> user.profile.id"
        uuid business_id FK
        timestamp created_at
        timestamp updated_at
    }

    BUSINESS_LINK {
        uuid id PK
        uuid business_id FK "indexed with released_at"
        string name UK "lowercase link name, bookkme.com/name"
        timestamp released_at "null = the business's current link; set = replaced name held for 90 days; indexed"
        timestamp created_at
    }

    BUSINESS_LINK_CHANGE {
        uuid id PK
        uuid business_id FK "indexed with changed_at"
        timestamp changed_at "one row per replaced link, at most 3 within 90 days; deleted after 90 days; indexed"
    }

    USER_LIMITS {
        uuid user_id PK "logical FK -> user.profile.id; created on the user's first business creation"
        int max_businesses "nullable; operator override of how many businesses the user may own, NULL means 20"
        timestamp created_at
    }

    BUSINESS_DAY_OFFS {
        uuid id PK
        uuid business_id FK
        date start_date
        date end_date
        timestamp created_at
        timestamp updated_at
    }

    BUSINESS_EXTRA_WORK_DAY {
        uuid id PK
        uuid business_id FK "indexed with date"
        date date "a date outside the weekly hours, one row per working range; past dates deleted daily"
        time start_time
        time end_time
        timestamp created_at
        timestamp updated_at
    }

    BUSINESS_PERMISSION_GRANTS {
        uuid id PK
        uuid user_id "logical FK -> user.profile.id; UK with business_id, resource"
        uuid business_id FK
        uuid employee_id FK "indexed; same employee as (user_id, business_id)"
        enum resource "BUSINESS | EMPLOYEES | CLIENTS | SERVICES | APPOINTMENTS; UK with user_id, business_id"
        bool can_view
        bool can_update
        bool can_delete
    }

    BUSINESS_WORKING_HOURS {
        uuid id PK
        uuid business_id FK
        byte day_of_week
        time start_time
        time end_time
        timestamp created_at
        timestamp updated_at
    }

    CLIENT {
        uuid id PK
        uuid business_id FK
        bytes name_encrypted
        bytes lastname_encrypted
        bytes phone_encrypted "nullable; not unique, several clients of a business may share it"
        bytes email_encrypted "nullable; at least one of phone/email required on create"
        bytes description_encrypted "nullable; business owner's notes about the client"
        bytes telegram_username_encrypted "nullable; integrated clients get it from the user's profile, kept in sync; detached ones from staff, replaced by the profile's on takeover"
        string email_index "nullable; HMAC of the trimmed, lowercased email; UK with business_id"
        string phone_index "nullable; HMAC of the phone's digits; indexed with business_id (search)"
        uuid user_id "logical FK -> user.profile.id, nullable; UK with business_id"
        timestamp last_activity_at "latest booked visit end, or create/edit/takeover time; indexed with business_id; the business-deleteInactiveClients job deletes the row once it is older than the business retention period"
        timestamp details_updated_at "when name, lastname, phone or email last changed (creation, staff edit, takeover, profile sync); sent with BusinessEvent.ClientUpdated, ClientLinked and the booking context so appointments applies only newer details; creation time for rows not changed since"
        timestamp suspended_at "nullable; set by staff = suspended, the client's own booking requests are refused; kept on takeover, the earlier one on merge"
        boolean deletion_hold "default false; set by staff on the owner's instruction, business-deleteInactiveClients skips the row"
        timestamp source_updated_at
        timestamp created_at "indexed with business_id; sort key of the paged client list, newest first"
        timestamp updated_at
    }

    CLIENT_NAME_TOKEN {
        uuid business_id PK "logical; the client's business, first column of the search lookup"
        bytes token PK "first 16 bytes of the HMAC of the field, business id and a 2 to 4 letter prefix of one word of the first or last name"
        uuid client_id PK,FK "ON DELETE CASCADE, indexed"
    }

    EMPLOYEE {
        uuid id PK
        uuid business_id FK
        bytes name_encrypted
        bytes lastname_encrypted
        bytes phone_encrypted "nullable"
        bytes email_encrypted "nullable"
        uuid user_id "logical FK -> user.profile.id; UK with business_id"
        timestamp source_updated_at
        byte working_days
        timestamp suspended_at "nullable; set = suspended, grants read as NONE"
        timestamp leaves_at "nullable; the account deletion date while the user's deletion is scheduled, not set in a business they own"
        bytes label_encrypted "nullable; role shown to staff and clients, up to 100 characters"
        string schedule_following "OWN (default), WORKING_WEEK = weekly hours, FULL = whole schedule replaced on every business schedule change"
        timestamp created_at
        timestamp updated_at
    }

    EMPLOYEE_CAN_PROVIDE_SERVICE {
        uuid id PK
        uuid employee_id FK "UK with service_id"
        uuid service_id FK
        uuid business_id FK
    }

    EMPLOYEE_DAY_OFFS {
        uuid id PK
        uuid employee_id FK
        date start_date
        date end_date
        timestamp created_at
        timestamp updated_at
    }

    EMPLOYEE_EXTRA_WORK_DAY {
        uuid id PK
        uuid employee_id FK "indexed with date"
        date date "a date outside the employee's weekly hours, one row per working range; past dates deleted daily"
        time start_time
        time end_time
        timestamp created_at
        timestamp updated_at
    }

    EMPLOYEE_INVITATION {
        uuid id PK
        uuid business_id FK
        uuid invited_by "logical FK -> user.profile.id"
        string code_hash UK "SHA-256 hex of the invite code, never the plaintext; nullable, cleared once the invitation leaves PENDING so the code can be reused"
        enum status
        timestamp created_at "indexed together with business_id for the daily invitation quota"
        timestamp updated_at "processed rows are deleted 30 days after this"
    }

    EMPLOYEE_WORKING_HOURS {
        uuid id PK
        uuid employee_id FK
        byte day_of_week
        time start_time
        time end_time
        timestamp created_at
        timestamp updated_at
    }

    SERVICE_GROUP {
        uuid id PK
        uuid business_id FK "UK with name"
        string name
        timestamp created_at
        timestamp updated_at
    }

    SERVICE {
        uuid id PK
        uuid business_id FK "UK with group_id, name"
        uuid group_id FK
        string name
        int duration
        string price_currency
        long price_unscaled
        int price_scale
        bool available
        timestamp created_at
        timestamp updated_at
    }

    EXHAUSTED_EVENT {
        uuid id PK
        string original_topic
        string idempotency_key UK
        int attempt
        int delayed_attempts "retries already made from this table"
        timestamp next_attempt_at "nullable; when the replayer retries it, null once given up"
        blob payload
        bool replay_requested
        bool personal_data_encrypted "payload sealed under a person's key"
        timestamp createdAt
        timestamp updatedAt
        timestamp taken_until "nullable; the replayer handling this event holds it until then"
        varchar trace "nullable; the trace the event belongs to"
    }

    ERASED_CLIENT {
        uuid client_id PK "logical FK -> client.id of an erased client"
        uuid business_id "logical FK -> business.id"
        timestamp erased_at "rows older than 60 days are deleted by business-deleteExpiredErasureRecords"
        bool reapply_requested "set only by a backup restore, cleared by business-reapplyErasures"
    }

    DATA_EXPORT {
        uuid owner_id PK "the business; logical link to BUSINESS, no FK"
        string state "PENDING | RUNNING | READY | FAILED, stored by name"
        timestamp requested_at
        int attempts "builds started, at most 3"
        uuid claim_id "nullable; the build holding the row"
        timestamp claimed_until "nullable; lease end"
        timestamp finished_at "nullable"
        timestamp expires_at "nullable; finished_at + 72 h, indexed"
        longblob document "nullable; gzipped JSON encrypted under key_id, only while READY"
        uuid key_id "nullable; the document's own key in <svc>_short_retention.subject_key"
    }

    OUTBOX_EVENT {
        long id PK "auto-increment; relay publishes in id order"
        string topic
        string partition_key "nullable"
        blob payload "ProtoBuf-encoded event, idempotency key included"
        timestamp createdAt
        bool personal_data_encrypted "payload sealed under a person's key"
        timestamp taken_until "nullable; the relay handling this event holds it until then"
        varchar trace "nullable; the trace the event belongs to"
    }

    SUBJECT_KEY {
        uuid subject_id PK "the person the key encrypts for; in schema business_short_retention, not business"
        varbinary wrapped_key "nullable; 60 bytes, the AES-256 key wrapped by the vault master key; NULL in a tombstone"
        int master_key_version "nullable; NULL in a tombstone"
        timestamp created_at
        timestamp shredded_at "nullable; set when the key is shredded, the first time kept"
    }
    SHREDDED_SUBJECT {
        uuid subject_id PK "a person whose key in business_short_retention was shredded"
        timestamp shredded_at "the first shredding time"
    }
```

`DATA_EXPORT` holds the business's data export (one row per business) from the moment the owner requests it until 72 hours after its document was built. It is the shared `library/export` table, so it has no foreign key to `BUSINESS`; deleting the business deletes the row in the same transaction. It holds a copy of every client of the business, so it is not readable in NocoDB, and the document is encrypted under a random key of its own (`key_id`), shredded when the row loses its document; any erasure of a client or employee of the business deletes the row. See [Data export](../data-export.md).

`EXHAUSTED_EVENT` is not part of the business domain model — it's the shared DLT landing table (`library/outbox`, one instance per service schema) that `KafkaEventConsumer`/`EmbeddedEventConsumer` write to when an event exhausts its retry budget, so a failed event survives a process restart or crash instead of being lost. Every start, and every row an operator sets `replay_requested` on, is replayed through the consumer group's DLT topic by `ExhaustedEventReplayer`, which also exports the parked rows as the `events_exhausted` metric. See [Exhausted events](../exhausted-events.md).

`OUTBOX_EVENT` is not part of the business domain model either — it's the shared transactional outbox (`library/outbox`, one instance per service schema). `eventProducer.send` inserts the encoded event in the same transaction as the business write, so an event exists exactly when its write committed; `OutboxRelay` then locks the oldest rows (`SELECT … FOR UPDATE`), publishes them to Kafka (or the embedded transport in the monolith) and deletes them. Delivery is at-least-once, deduplicated by consumers through the event's idempotency key. See [Transactional outbox](../transactional-outbox.md).

`USER_LIMITS` holds a person's own creation limits inside the business service. Creating a business creates the row if it is missing and locks it (`SELECT … FOR UPDATE`) before counting the businesses the person owns, so their creations run one at a time without a cross-service call; businesses they only work at don't count; deleting the account deletes the row. Only an operator sets `max_businesses`, with SQL; NocoDB can read the table.

`CLIENT` holds each client's name, last name, phone, email and notes encrypted under the client's own key (`*_encrypted`, `library/encryption`, keyed by `id`), and `EMPLOYEE` an employee's name, last name, phone and email under their user's key (keyed by `user_id`), so deleting the row and shredding that key leaves nothing readable in backups. A client's email stays unique within the business and searchable (booking takeover, imports, profile merges) through `email_index`, a keyed HMAC of the trimmed, lowercased email. The client list's search finds a client by the start of their first or last name through `CLIENT_NAME_TOKEN`, and by a whole email or phone through `email_index` or `phone_index` (digits only). Each word of the first and last name, lowercased with accents and apostrophes removed and split at spaces and dashes, gets one token per prefix of 2, 3 and 4 letters, so a client has about 6 rows. A token hashes the field and the business id with the prefix, so the same prefix differs between the two fields and between businesses. A query word longer than 4 letters is looked up by its first 4, and the server drops the candidates whose decrypted names don't start with the whole word, reading at most 10 batches of candidates per page. Only those candidates are ever decrypted. Tokens are replaced whenever a name changes and go with the client row through the foreign key. Rows stored before 0.21.0 got theirs from the `business-indexClientContacts` job, removed in 0.23.0 after it had run in prod; a client whose key was lost then has no tokens and is found only by email. The table holds only keyed hashes, so it stays hidden from NocoDB. Employees are never looked up by contact, so they get no index. 0.19.0 dropped the plaintext columns that rows written before 0.18.0 had.

`ERASED_CLIENT` records every client a business deleted (`DeleteClient` and the `business-deleteInactiveClients` retention job), in the same transaction as the deletion. Clients deleted with their user's account aren't recorded here: `authorization.erased_account` covers them. Like `ERASED_ACCOUNT`, the restore tool re-inserts the records from the latest backup with `reapply_requested`, and `business-reapplyErasures` deletes those clients again and sends `BusinessEvent.ClientDeleted`. Keyed by the client id alone, inserted once (`INSERT IGNORE`), kept 60 days, hidden from NocoDB.

`SUBJECT_KEY` lives in its own schema, `business_short_retention`, created by the same migration: it holds one AES-GCM key per person whose fields this service encrypts, wrapped by the master key from the vault (`library/encryption`). Erasing a person replaces their key with a tombstone in the erasure's transaction (`wrapped_key` and `master_key_version` NULL, `shredded_at` set; written even for a person who never had a key, and never deleted), so their encrypted fields become unreadable in the live database at once, and in backups once the last key backup holding the key expires after 7 days. The tombstone stops a late write from creating a fresh key for the erased person: `encryptor` gives none and `isShredded` reports it. That is why the key schema is separate: it stays out of the binary log and the 30-day dump and gets its own short-lived backup. It holds keys only: the outbox, parked events and exports stay in `business`, and any personal data they copy is encrypted under the person's key. No foreign keys; NocoDB can't read it.

`SHREDDED_SUBJECT` is the binlogged record of those tombstones, written in the same transaction (`INSERT IGNORE`, first time kept). The key schema is backed up only every 5 minutes, so a restore loads the newest key dump and then turns every key listed here back into a tombstone: a person erased after that key dump doesn't get their key back. Ids only, never deleted, like the tombstones; NocoDB can't read it.
