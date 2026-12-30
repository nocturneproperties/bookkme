[← Database ER diagrams](README.md)

# Billing service

Holds only the tables every service needs to send and retry events, since the service is still being built.

```mermaid
erDiagram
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
