# Configuration

The server is configured through environment variables and secret files. The self-hosting setup in `deployment/selfhost` sets all of them from its `.env` file, and `deployment/dev/service/monolith.env` is a working example for local use; never reuse its passwords and secrets in production.

- [Settings](#settings)
- [Secret files](#secret-files)
- [Android app passkeys](#android-app-passkeys)
- [Telegram sign-in](#telegram-sign-in)
- [Demo accounts](#demo-accounts)
- [Creation limits](#creation-limits)

## Settings

| Variable | Purpose |
|---|---|
| `APPLICATION_DOMAIN_NAME` | Your public domain, used for passkeys and links. Passkeys only work on this domain, over HTTPS |
| `APPLICATION_PASSKEY_ORIGINS` | Every web address and Android app that may use passkeys, separated by commas; nothing else is accepted, and the server doesn't start without it. Usually `https://<your domain>`, which covers the iOS app too. Add an [Android app](#android-app-passkeys) by its certificate. For a website on another domain, add its address, and have the domain in `APPLICATION_DOMAIN_NAME` serve `/.well-known/webauthn` listing it. The self-hosting setup uses `https://<your domain>` when it is empty |
| `APPLICATION_SERVICE_NAME` | `monolith` |
| `APPLICATION_SERVICE_HOSTNAME` | The server's own name on the private network. The server calls itself by this name on port 80, to read its signing keys and for calls between its services, so the name must resolve to the server from inside its own container |
| `APPLICATION_SERVICE_PORT` | The port the server listens on. Keep it `80` |
| `APPLICATION_SERVICE_VERSION` | Version shown in the logs and the API description |
| `APPLICATION_LOG_LEVEL` | Optional. `info` (the default), `debug`, … |
| `APPLICATION_DB_URL`, `APPLICATION_DB_PORT` | Database address, as `mariadb://<host>` and its port. The connection is always encrypted and the server verifies the database's certificate; the certificate MariaDB 11.4 or newer generates for itself is accepted |
| `APPLICATION_DB_USER`, `APPLICATION_DB_PASSWORD` | Database user, with full rights on all ten schemas (`deployment/selfhost/db/init.sql`). It must have a password |
| `APPLICATION_DB_POOL_SIZE` | Optional. Database connections kept open per schema, 10 by default. The server keeps six pools, so the database must allow six times this number |
| `APPLICATION_REDIS_HOSTS`, `APPLICATION_REDIS_PORT`, `APPLICATION_REDIS_PASSWORD` | Cache connection (Valkey or Redis) |
| `APPLICATION_AUTH_SERVICE_HOSTNAME`, `…_USER_…`, `…_BUSINESS_…`, `…_APPOINTMENTS_…`, `…_NOTIFICATIONS_…`, `…_BILLING_…` | Internal addresses. On a single server all six are the value of `APPLICATION_SERVICE_HOSTNAME` |
| `APPLICATION_HOSTINGER_MAIL_TOKEN` | Hostinger Mail API token allowed to send from your mailbox; `development_token` writes emails, codes included, to the log instead of sending them, so never use it in production |
| `APPLICATION_HOSTINGER_MAILBOX_ID` | Resource ID (`AC…`) of the mailbox emails are sent from; not needed with `development_token` |
| `APPLICATION_EMAIL_SENDER_NAME` | Sender name shown next to the mailbox address, such as your business name |
| `APPLICATION_EMAIL_CODE_SECRET` | Random secret of at least 32 bytes for verification codes |
| `APPLICATION_SUBJECT_MASTER_KEY` | Base64 of exactly 32 random bytes; wraps every person's encryption key and every browser's cache key. Keep it outside the database and never lose it: without it no encrypted field or export can be read |
| `APPLICATION_BLIND_INDEX_KEY` | Base64 of at least 32 random bytes, for the keyed hashes that look up encrypted names, emails and phones and Telegram accounts. Never change it |
| `APPLICATION_TELEGRAM_BOT_ID` | Optional. The numeric id of the Telegram bot whose Mini App signs users in (the part of its token before the colon). Leave it unset to turn Telegram sign-in off |
| `APPLICATION_TELEGRAM_BOT_TOKEN` | Optional, a secret. The token of that same bot, used only to send Telegram notifications and confirmation links. Leave it unset and nothing is sent to Telegram. Set it whenever Telegram sign-in is on, or accounts created through Telegram get no warning before a dormant account is deleted and can't delete their account or export their data |
| `APPLICATION_TELEGRAM_BOT_USERNAME` | Optional. That bot's username, without the `@`, for the confirmation links the bot sends, which open the bot's main Mini App (set BookkMe as it in BotFather). Set it whenever Telegram sign-in is on, or accounts created through Telegram can't delete their account or export their data |
| `APPLICATION_APP_STORE_BUNDLE_ID` | Optional, like the next four, which belong together: set all five or none. The bundle id of your iOS app, to accept [subscriptions bought in the App Store](app-store.md) |
| `APPLICATION_APP_STORE_APP_ID` | That app's numeric Apple ID in App Store Connect |
| `APPLICATION_APP_STORE_KEY_ID` | The ID of an In-App Purchase key from App Store Connect |
| `APPLICATION_APP_STORE_ISSUER_ID` | The issuer ID that goes with the key |
| `APPLICATION_APP_STORE_PRIVATE_KEY` | A secret. The content of the key's `.p8` file; as a variable, on one line |
| `APPLICATION_GOOGLE_PLAY_PACKAGE_NAME` | Optional, and belongs together with the next one: set both or none. The package name of your Android app, to accept [subscriptions bought in Google Play](google-play.md) |
| `APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT` | A secret. The JSON key of a Google Cloud service account that may manage that app's orders; in an `.env` file, on one line in single quotes |
| `APPLICATION_STORE_PRODUCT_SUFFIX` | Optional. Added to the product names in both stores, for test apps with products of their own: `_dev` makes `online_booking_salon` into `online_booking_salon_dev` in Google Play, and `online_booking_salon.monthly` into `online_booking_salon_dev.monthly` in the App Store. Leave it unset for the released apps |

Emails go out from the Hostinger mailbox's own address. Hostinger keeps a copy of each one in the mailbox's Sent folder, and the server deletes copies older than 5 years once a week.

## Secret files

Two secrets are always read from files, by default as Docker secrets in `/run/secrets/`:

| Secret | Purpose |
|---|---|
| `signing_key_encryption_key` | Base64 of 32 random bytes (`openssl rand -base64 32`). Encrypts the keys the server signs access tokens with |
| `firebase_key` | Firebase service account key (a JSON file), for push notifications. The server does not start without it |

These seven are read from a file when their variable isn't set. Docker keeps a container's variables on the server's disk in plain text, so prefer the files in a Docker Swarm, whose secrets never reach a disk that way:

| Secret | Instead of |
|---|---|
| `subject_master_key` | `APPLICATION_SUBJECT_MASTER_KEY` |
| `blind_index_key` | `APPLICATION_BLIND_INDEX_KEY` |
| `email_code_secret` | `APPLICATION_EMAIL_CODE_SECRET` |
| `hostinger_mail_token` | `APPLICATION_HOSTINGER_MAIL_TOKEN` |
| `telegram_bot_token` | `APPLICATION_TELEGRAM_BOT_TOKEN`; an empty line means no token |
| `app_store_private_key` | `APPLICATION_APP_STORE_PRIVATE_KEY`; an empty line means no key |
| `google_play_service_account` | `APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT`; an empty line means no account |

To read a secret from another path, set the variable with `_FILE` at its end to that path, such as `APPLICATION_FIREBASE_KEY_FILE` or `APPLICATION_SUBJECT_MASTER_KEY_FILE`.

## Android app passkeys

The server accepts a passkey from an Android app only when the certificate the app is signed with is listed in `APPLICATION_PASSKEY_ORIGINS`. To use passkeys in an Android app you sign yourself:

1. Turn your signing certificate's SHA-256 fingerprint into a hash: `echo <fingerprint> | tr -d ':' | xxd -r -p | base64 | tr '+/' '-_' | tr -d '='`. If Google Play signs the app for you (Play App Signing), also do this with Play's certificate.
2. List it next to your domain and restart the server: `APPLICATION_PASSKEY_ORIGINS=https://<your domain>,android:apk-key-hash:<your hash>`.
3. List the same fingerprint in the Digital Asset Links file your domain serves at `/.well-known/assetlinks.json`.

The iOS app needs no entry of its own: it is accepted through `https://<your domain>`.

## Telegram sign-in

A Telegram Mini App can sign its users in with `POST /api/auth/telegram/sign_in`, sending the Mini App's `initData` as it received it. The server checks Telegram's signature with Telegram's public key and your bot id, so sign-in never needs the bot token, and accepts the data for one hour after Telegram issued it. Set `APPLICATION_TELEGRAM_BOT_ID` to turn it on.

The first sign-in of a Telegram user creates an account with their Telegram first and last name, after they accept the privacy policy and terms like any new user. Telegram doesn't share an email address, so the account gets the placeholder `<telegram user id>@telegramundeliverable.org`. The server never sends email to it: no notification emails or codes. The user can switch to a real address through the usual email change, and can add a passkey. They confirm deleting their account or exporting their data through Telegram, with or without a passkey, since the Mini App can't use one: the bot sends them a one-time button that opens the Mini App, valid for 5 minutes, and the server accepts it only from the Telegram account linked to theirs. Once they confirm, the bot changes that message to say so and removes the button; starting a new confirmation deletes the previous one if it was never confirmed. Deleting a business's client or exporting a business still needs a passkey. Telegram sign-in itself keeps the Telegram user id only as a keyed hash; the account's profile and its notification settings keep it encrypted under the user's own key, as the chat the bot writes notifications to, so deleting the account makes it unreadable. The user's Telegram username, when they have one, is kept encrypted in the profile too and refreshed on every Telegram sign-in, so a changed or removed username replaces the old one. When the user books with a business, the business's client record shows that username, so staff can contact the client on Telegram, and it follows later changes. Staff can also type a Telegram username on a client who has no account; it is stored encrypted like the client's other contacts, and if that person later books from their own account, the username from their profile replaces it, even when they have none. Nothing else from Telegram is stored except the name.

With `APPLICATION_TELEGRAM_BOT_TOKEN` set, the bot sends notifications to these users' private chats as plain text, in the language of the device they last signed in on. Telegram appears in their notification settings, turned on when the account is created; it is the only channel turned on, since the placeholder address gets no email. A bot can only write to someone who allowed it, so the app asks for that permission (the Mini App's `requestWriteAccess()`) right after sign-in and before turning the channel back on; if the user never allows it, the first notification the bot can't deliver turns the channel off. Account notifications, such as the warnings before a dormant account is deleted and a finished data export, go to Telegram even with the channel off while the account has no real email address. If the user blocks the bot, the server turns their Telegram channel off. Telegram receives the text of each notification it delivers, such as a business name and appointment time, so list it among your providers.

## Demo accounts

Someone who isn't ready to sign up can start a demo with `POST /api/auth/demo`: one request creates an account without an email address, signs the device in and, within moments, fills a sample business for it with services, ten fictional clients and about a week of bookings around today. The app can say what kind of business the user runs (beauty, fitness, tutoring or health, otherwise a general one with consultations and sessions), and the sample is written in the app's language (English, Ukrainian or Polish; Ukrainian when the app is in Russian, English for any other) and priced in a matching currency (EUR, UAH or PLN). A demo can also start empty: the business is there with online booking turned on, but without services, clients or bookings, for someone who wants to fill in their own. The demo lasts 14 days. Its business is marked as a demo, so the app can show a badge, and gets a random `demo-…` link; nobody can pick a link starting with `demo-`, and demo accounts can't pick a link at all. Demo accounts can do everything else a business does, invite staff and join other businesses included, but they can't book appointments as a client anywhere, since a demo is for trying BookkMe as a business and only real clients book; this also keeps them from being used to flood real businesses with requests. A demo account can own one business.

The device's sign-in is the demo's only credential: signing out or reinstalling the app ends it for good. To keep the account and everything in it, the user adds an email address, confirmed with a code, and a passkey, while the demo runs or within 7 days after it ended. A demo that was not kept is deleted 7 days after it ended, like a deleted account, and its businesses and bookings with it.

Demos need no setup. Creation is anonymous, so the server allows at most 1,000 demos running at once and refuses more with a 429 error until older ones end. To change that number while the server runs, set it in the database (`UPDATE authorization.demo_settings SET max_active_accounts = 200;`): it applies to the next demo started, `0` turns demos off, and `NULL` returns to 1,000. Separately, the nginx configurations in `deployment/` let each address start one demo a minute (bursts of 3), so keep a similar limit on `POST /api/auth/demo` if you use another reverse proxy.

## Creation limits

The server caps how much one business or one person can create. A request over a limit is refused with a 422 error naming the limit; a client import creates clients up to the limit and reports the rest as rejected.

| Limit | Default | Applies to | Raise it with |
|---|---|---|---|
| Active staff, the owner included (suspended staff don't count) | 100 | each business | `business.business.max_employees` |
| Clients | 20,000 | each business | `business.business.max_clients` |
| Services | 300 | each business | `business.business.max_services` |
| Service groups | 50 | each business | `business.business.max_service_groups` |
| Businesses a person owns (working at others doesn't count) | 20, 1 for a demo account | each person | `business.user_limits.max_businesses` (not for demo accounts) |
| Pending booking requests one person has at a business | 10 | each business | `appointments.appointment_settings.max_pending_requests_per_client` |
| Saved businesses | 100 | each account | fixed |
| Passkeys | 10 | each account | fixed |

Every column is empty by default, which means the default value. Set it to raise or lower the limit for one business or person, for example `UPDATE business.business SET max_clients = 50000 WHERE id = UNHEX(REPLACE('<business id>', '-', ''));`, and set it back to `NULL` to return to the default. A person gets their `business.user_limits` row the first time they create a business; for someone who has none yet, insert it (`INSERT INTO business.user_limits (user_id, max_businesses, created_at) VALUES (UNHEX(REPLACE('<user id>', '-', '')), 40, UTC_TIMESTAMP(6));`). Clients who book through the app are never refused, so a business can go past its client limit that way. Reinstating a suspended employee is refused while the business is full, and a client frees a place by withdrawing a pending request.

## Feature flags

A feature flag turns a feature on or off for everyone while the server runs, without a restart. A flag that is off, or that your version doesn't have, means the feature is off. The apps read the flags meant for them from `GET /api/billing/flags` and `GET /api/appointments/flags` when they start.

| Flag | Turns on | Used by |
|---|---|---|
| `subscription_required` | Owners need a paid subscription for online booking; while it is off, everyone can use everything. Not finished yet, so leave it off: no store is connected and nobody could buy one. | apps and server |

Every flag is off by default. To see and change them, use the database:

```sql
SELECT name, enabled FROM billing.feature_flag;
UPDATE billing.feature_flag SET enabled = TRUE WHERE name = '<name>';
```

Flags of the appointments service are in `appointments.feature_flag`; it has none today. Only change `enabled`. Updates of the server add and remove the flags themselves.
