# React to a client appointment reminder

Kafka topic `AppointmentEvent.Reminder` → `NotificationEventHandler` → `SendNotification`

Produced by the [`appointments-sendReminders` job](../scheduled-jobs.md#appointment-reminders)
at the offsets the business chose. Reminds the client of their appointment:
services, business name, start time in the business's time zone, and, by email, the
address. It prefers push and Telegram: it goes by email only when neither of
them is enabled or can reach the client (push needs a device with a push token,
Telegram a stored Telegram target).

The push is identified by the appointment (`appointment:<appointmentId>`, `type` `appointment.reminder`, data `appointmentId` and `businessId`) so the app can open it. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.Reminder]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=clientUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId clientUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.Reminder_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.personal.reminders?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Priority[In that transaction, for push and Telegram among the enabled channels: push counts if a device has a push token - DeviceDataSource.getByUserId, Telegram if a Telegram target is stored - NotificationTargetDataSource.hasTelegram]
    Priority --> Reached{Push or Telegram reaches the user?}
    Reached -- Yes --> Free[Outside that transaction: senderMap.channel.send clientUserId notification for each of them - never email]
    Reached -- No --> Rest[Outside that transaction: senderMap.channel.send clientUserId notification for each other enabled channel - email]
    Free --> Ack2([Marked processed])
    Rest --> Ack2
```
