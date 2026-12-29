[← Database ER diagrams](README.md)

# Authorization service

Owns login/session/device and WebAuthn passkey state, keyed off `authentication.user_id`
(a logical reference to `user.profile.id`).

```mermaid
erDiagram
    AUTHENTICATION ||--o{ AUTH_DEVICE : "has"
    AUTH_DEVICE ||--o| DEVICE_CACHE_KEY : "encrypts its web app cache with"
    AUTHENTICATION ||--o{ PASSKEY_CREDENTIALS : "has"
    AUTHENTICATION ||--o| TELEGRAM_IDENTITY : "signs in with"
    AUTHENTICATION ||--o| ACCOUNT_DELETION : "scheduled for"

    AUTHENTICATION {
        uuid id PK
        uuid user_id UK "logical FK -> user.profile.id"
        uuid uuid UK
        timestamp created_at
        timestamp updated_at
        timestamp last_active_at "indexed; set on every token refresh and sign-in, at most once a day"
        int dormancy_stage "ACTIVE, SENT_60_DAY_WARNING, SENT_30_DAY_WARNING, SENT_7_DAY_WARNING (days before deletion); reset to ACTIVE by activity"
        timestamp dormancy_warned_at "nullable; when the first dormancy warning went out"
        boolean deletion_hold "default false; set by staff with bookkme account hold for a restriction or legal hold, auth-handleDormantAccounts and auth-handleScheduledDeletions skip the account"
        timestamp demo_expires_at "nullable, indexed; set only on a demo account (POST /api/auth/demo, 14 days), cleared by the upgrade; refresh is refused after it and auth-deleteExpiredDemoAccounts erases the account 7 days later"
        timestamp recovery_allowed_until "nullable; account recovery by email code works until then, set by staff, null again once used"
        string recovery_notice "NONE, WAITING (opened by migration V7, not told yet), REQUESTED (bookkme recovery announce), DONE (told, or recovered)"
        string deletion_request "indexed; NONE, SCHEDULE (bookkme account erase) or CANCEL (bookkme account keep), carried out and cleared by auth-handleRequestedDeletions"
    }

    AUTH_DEVICE {
        uuid id PK
        uuid user_auth_id FK
        uuid device_uuid UK "composite with user_auth_id"
        string device_name
        enum language
        uuid refresh_token_id
        string refresh_token_hash
        timestamp refresh_token_expires_at "7 days after the last refresh; for a demo account 7 days after demo_expires_at"
        uuid previous_refresh_token_id
        string previous_refresh_token_hash
        bool is_signed_in
        timestamp last_log_in_at
        timestamp created_at
        timestamp updated_at
    }

    DEVICE_CACHE_KEY {
        uuid device_id PK, FK "ON DELETE CASCADE"
        bytes wrapped_key "AES-GCM by the master key, bound to device_id"
        int master_key_version
        timestamp created_at
    }

    PASSKEY_CREDENTIALS {
        uuid id PK
        uuid auth_id FK
        string name
        binary cred_descriptor_id UK "composite with auth_id"
        string cred_descriptor_type
        string cred_descriptor_transports
        text public_key
        long signature_count
        bool discoverable
        bool backup_eligible
        bool backed_up
        binary attestation_object
        string client_data
        timestamp created_at
        timestamp updated_at
        timestamp last_used_at
    }

    TELEGRAM_IDENTITY {
        uuid id PK
        uuid auth_id FK,UK "ON DELETE CASCADE"
        char telegram_id_index UK "HMAC blind index of the Telegram user id (APPLICATION_BLIND_INDEX_KEY); the id itself is not stored"
        char username_index "nullable; blind index of the last Telegram username the user service accepted, of the empty string for none; null until first synced"
        timestamp created_at
    }

    ACCOUNT_DELETION {
        uuid auth_id PK,FK "ON DELETE CASCADE; one pending deletion the user asked for"
        timestamp requested_at
        timestamp deletes_at "indexed; requested_at + 7 days, when auth-handleScheduledDeletions erases the account"
        string reminder "NONE, TWO_DAYS, ONE_DAY (stored by name); the last reminder sent"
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

    ERASED_ACCOUNT {
        uuid user_id PK "logical FK -> user.profile.id of an erased account"
        timestamp erased_at "rows older than 60 days are deleted by auth-deleteExpiredErasureRecords"
        bool reapply_requested "set by a backup restore and by bookkme account erase, cleared by auth-reapplyErasures"
    }

    DEMO_SETTINGS {
        tinyint id PK "always 1; the migration inserts the only row"
        int max_active_accounts "nullable; NULL means DemoAccountPolicy.DEFAULT_MAX_ACTIVE_ACCOUNTS (1000); set only by operators with SQL"
    }
```

`TELEGRAM_IDENTITY` links an account created or used through Telegram Mini App sign-in (`POST /api/auth/telegram/sign_in`) to its Telegram user, found by the blind index of the Telegram user id so the schema holds no plaintext identifier. It goes with the account (`ON DELETE CASCADE`), so an erased Telegram user who signs in again gets a new account. `username_index` lets sign-in skip the call to the user service while the Telegram username hasn't changed. Hidden from NocoDB.

`DEVICE_CACHE_KEY` holds the key a device's web app encrypts its local cache with (`GET /api/auth/cache_key`, created on the first request of a signed-in device). It is deleted when the device signs out or a reused refresh token signs it out, and with the device or the account (`ON DELETE CASCADE`), so a copy of the browser's storage can't be opened afterwards. The key is stored wrapped by the master key (`APPLICATION_SUBJECT_MASTER_KEY`, outside the database) and bound to its `device_id`, so a database dump or backup alone can't open a cache, and a row copied to another device fails to unwrap. It stays in this schema's 30-day backups on purpose rather than in a 7-day short-retention schema: the web app deletes its cache when its session ends, so an old key has nothing left to open, and a cache left behind on a lost device would also need a backup and the vault. Like `AUTH_DEVICE`, it is not readable in NocoDB.

`ACCOUNT_DELETION` holds an account deletion the user asked for (`DELETE /api/auth/account`), due 7 days later; `DELETE /api/auth/account/deletion` removes it, and `auth-handleScheduledDeletions` sends the 2-day and 1-day reminders and erases the account when `deletes_at` has passed, which deletes the row with the account (`ON DELETE CASCADE`). A restore to a point before the request loses it. Readable in NocoDB, like `AUTHENTICATION`; `AUTH_DEVICE` (refresh token hashes), `PASSKEY_CREDENTIALS` and `SIGNING_KEY` are not.

`EXHAUSTED_EVENT` is not part of the authorization domain model — it's the shared DLT landing table (`library/outbox`, one instance per service schema) that `KafkaEventConsumer`/`EmbeddedEventConsumer` write to when an event exhausts its retry budget, so a failed event survives a process restart or crash instead of being lost. Every start, and every row an operator sets `replay_requested` on, is replayed through the consumer group's DLT topic by `ExhaustedEventReplayer`, which also exports the parked rows as the `events_exhausted` metric. See [Exhausted events](../exhausted-events.md).

`OUTBOX_EVENT` is not part of the authorization domain model either — it's the shared transactional outbox (`library/outbox`, one instance per service schema). `eventProducer.send` inserts the encoded event in the same transaction as the authorization write, so an event exists exactly when its write committed; `OutboxRelay` then locks the oldest rows (`SELECT … FOR UPDATE`), publishes them to Kafka (or the embedded transport in the monolith) and deletes them. Delivery is at-least-once, deduplicated by consumers through the event's idempotency key. See [Transactional outbox](../transactional-outbox.md).

`DEMO_SETTINGS` holds one row with the cap on running demo accounts, which `StartDemo` reads on every `POST /api/auth/demo`, so an operator's `UPDATE authorization.demo_settings SET max_active_accounts = …` applies to the next request without a restart. `NULL`, or a missing row, means the default in code; `0` refuses every new demo. No route writes it. NocoDB can read it.

`ERASED_ACCOUNT` records every account erasure (`AccountEraser`: requested account deletion when it is due, and dormant-account deletion), in the same transaction as the erasure, so a record exists exactly when its erasure committed. It holds the user id and the time only and is inserted once (`INSERT IGNORE`). A restore to an earlier point undoes the erasures made after it, so the restore tool reads these records from the latest backup and re-inserts them with `reapply_requested`; a record the restored database already holds is skipped. [`bookkme account erase`](../operator-guide.md#erase-an-account) inserts the same kind of row to request the erasure of an account that still exists. `auth-reapplyErasures` then erases those accounts again at the app's next start (see [Restoring prod](../../cli/deployment/ansible/README.md#restoring-prod) and [Scheduled jobs](../operations/scheduled-jobs.md)). Rows live 60 days, twice the 30 days of backups. Hidden from NocoDB.
