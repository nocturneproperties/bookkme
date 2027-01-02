[← Database ER diagrams](README.md)

# Billing service

Holds the subscriptions owners bought in the App Store and Google Play. What a subscription allows isn't stored: it is worked out from the tier, whose list is in the code, each time it is asked for.

```mermaid
erDiagram
    SUBSCRIPTION_OWNER ||--o{ SUBSCRIPTION : "bought"

    SUBSCRIPTION_OWNER {
        uuid user_id PK "logical FK -> user.profile"
        uuid purchase_account_id UK "random; the id an app gives the store with a purchase, instead of the user id"
        bytes announced_entitlement "nullable; what the last EntitlementChanged said (ProtoBuf), null = nothing announced yet"
        timestamp announced_until "nullable; when that entitlement runs out, then billing-announceEndedEntitlements announces what is left"
        timestamp created_at
    }

    SUBSCRIPTION {
        uuid id PK
        uuid user_id FK
        string source UK "APP_STORE | GOOGLE_PLAY; composite with source_id_index, so one purchase serves one account"
        string source_id_index UK "HMAC of the store's subscription id or purchase token"
        bytes source_id_encrypted "the store's subscription id or purchase token, sealed by the master key"
        int master_key_version
        string tier_id "a tier from the list in the code"
        string period "MONTHLY | YEARLY"
        string status "ACTIVE | GRACE | EXPIRED, as the store last reported it"
        bool trial
        bool renews "false once cancelled; it stays ACTIVE until period_ends_at"
        timestamp period_ends_at "from then on billing-checkOverdueSubscriptions asks the store daily, until it says expired for good or 30 days passed (62 while recoverable)"
        timestamp grace_ends_at "nullable; how long the store retries a failed payment"
        timestamp ended_at "nullable; when it expired or was refunded, which can be before period_ends_at"
        timestamp read_at "when the read that gave this state started; an older read is ignored"
        bool awaits_acknowledgement "true while Google Play has no acknowledgement of the purchase; billing-checkOverdueSubscriptions sends it again"
        bool recoverable "true while EXPIRED but the store still retries the failed payment"
        timestamp createdAt
        timestamp updatedAt
    }

    DELETED_USER {
        uuid user_id PK
        timestamp deleted_at "rows older than 60 days are deleted by billing-deleteExpiredTombstones"
    }

    FEATURE_FLAG {
        string name PK "what the flag turns on: subscription_required; rows are added only by migrations"
        bool enabled "false until an operator turns it on"
        bool visible_to_apps "true: returned by GET /api/billing/flags; false: server only"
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
```

`DELETED_USER` keeps a still valid access token from creating an erased owner again. NocoDB can't read the table.

`FEATURE_FLAG` holds the flags billing owns, the same for everyone. `subscription_required` decides whether owners need a subscription; while it is off, everyone is entitled to everything and subscriptions are still recorded. Only `enabled` changes, with `bookkme flag set` or by hand on a self-hosted copy ([Feature flags](../configuration.md#feature-flags)), and it is read each time, so a change applies without a restart. NocoDB can't read the table.
