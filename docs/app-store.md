# App Store subscriptions

Owners buy a subscription for online booking in the iOS app. The server checks each purchase with Apple and follows its renewals, so it needs access to your app in App Store Connect. Without it everything else works, and a purchase is answered with "the store can't be reached" (`BILLING_STORE_UNAVAILABLE`).

- [Connect the App Store](#connect-the-app-store)
- [Test in the sandbox](#test-in-the-sandbox)
- [Before the app goes to review](#before-the-app-goes-to-review)

## Connect the App Store

One server serves one iOS app. An app with another bundle id, such as a development build, is another app for Apple, with its own products, id and notification addresses.

1. **Create a key.** In App Store Connect, open Users and Access, Integrations, and In-App Purchase under Keys, and generate a key. You need to be the Account Holder or an Admin. Apple lets you download the `.p8` file only once. Note the key ID and the issuer ID; a key made for the App Store Connect API doesn't work here.
2. **Create the products** as auto-renewable subscriptions of your app, with the ids that `GET /api/billing/plans` lists. The server refuses a product it doesn't know. A test app needs products with other ids, so give its server `APPLICATION_STORE_PRODUCT_SUFFIX`, which the listed ids of both stores then include.
3. **Set the five `APPLICATION_APP_STORE_*` settings** from [Configuration](configuration.md#settings) and restart the server. Give all five or none: with only some of them the server doesn't start and names the missing ones. The private key can stay as it is in a [secret file](configuration.md#secret-files). In an `.env` file it has to be on one line, which `tr -d '\n' < AuthKey_<key id>.p8` prints.
4. **Have Apple tell the server about renewals.** In App Store Connect, open your app, App Information, App Store Server Notifications. Set `https://<your domain>/api/billing/app-store/notifications` as both the production and the sandbox URL, and choose version 2. Apple needs HTTPS with TLS 1.2 or newer, and sends from `17.0.0.0/8`.
5. **Turn on the Billing Grace Period**, if you want owners to keep access while Apple retries a failed payment: your app, Subscriptions, Billing Grace Period. Without it, access ends with the paid period until the payment goes through.

The notification address needs no sign-in, because Apple signs every message and the server refuses anything else. Keep it reachable and limit it generously in your proxy: many notifications come from a few addresses, and Apple sends a refused one again only an hour later. The nginx configurations here allow 10 a second with bursts of 100.

If a notification never arrives, the server still asks Apple once a day about every subscription whose period has ended.

Purchases from Apple's sandbox are accepted everywhere, production included. Apple signs them too, and only TestFlight testers, your sandbox testers and App Review can make one.

## Test in the sandbox

The sandbox works with the real App Store Connect products but costs nothing. You need an iPhone with a development build and a Sandbox Apple Account, created in App Store Connect under Users and Access, Sandbox.

**Connect the local server.** Put the five settings of the app you run on the phone (its own bundle id and app id) in `deployment/dev/.env`, which Git ignores, and start the environment with its rollout script. The dev server sells products with the suffix `_dev`, such as `online_booking_salon_dev.monthly`, so the development app needs those in App Store Connect. The server log names the missing settings if it stops.

**Let Apple reach it.** Port 8090 of the dev environment forwards only the stores' notification addresses and answers 404 to everything else. Open a tunnel to that port only, for example:

```sh
cloudflared tunnel --url http://localhost:8090
```

Set the address it prints, followed by `/api/billing/app-store/notifications`, as the **sandbox** URL of that app, version 2. **Never open a tunnel to port 80:** the dev environment signs anyone in by email address alone. Close the tunnel when you are done.

Without a tunnel, purchases still work, but nothing tells the server about what happens later. In the sandbox Apple sends each notification only once, so one that fails is lost. The daily check, which also runs at every start, finds out about a subscription whose period ended, including a failed payment that went through later.

**Try each case.** A month lasts 5 minutes in the sandbox and a year one hour, and a subscription renews up to 12 times. The log has a line for each notification, such as `App Store sent DID_RENEW from Sandbox`, and `GET /api/billing/subscription` shows the result.

| Case | How | What the server should show |
|---|---|---|
| Buy | Buy a plan in the app | `ACTIVE`, with the tier's benefits |
| Renew | Wait for the period to end | `ACTIVE`, with a later end |
| Change tier | Pick a bigger plan, then a smaller one | The bigger one applies at once, the smaller one from the next period |
| Failed payment | On the phone, Settings, Developer, Sandbox Account, Manage, Account Settings: turn off Allow Purchases & Renewals, then wait for the period to end | `GRACE` with a Billing Grace Period (it can be turned on for the sandbox only), otherwise `EXPIRED`; `ACTIVE` again after you turn the setting on and Apple charges again |
| Cancel | Cancel it in the phone's subscription settings | `ACTIVE` without renewal until the period ends, then `EXPIRED` |
| Refund | Ask for a refund from the app's refund sheet with any reason; the sandbox approves it by itself | `EXPIRED` at once |

## Before the app goes to review

App Review buys with a sandbox account against your production server, so before you submit the app:

- the production server has all five settings of the released app and no product suffix;
- both notification URLs of that app point at the production server;
- the account you give App Review is a full one. A demo account can't buy a subscription.
