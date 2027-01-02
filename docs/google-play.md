# Google Play subscriptions

Owners buy a subscription for online booking in the Android app. The server checks each purchase with Google, confirms it, and follows its renewals, so it needs access to your app in Google Play. Without it everything else works, and a purchase is answered with "the store can't be reached" (`BILLING_STORE_UNAVAILABLE`).

- [Connect Google Play](#connect-google-play)
- [Have Google tell the server about renewals](#have-google-tell-the-server-about-renewals)
- [Test with licence testers](#test-with-licence-testers)

## Connect Google Play

One server serves one Android app. An app with another package name, such as a development build, is another app for Google, with its own products and notifications.

1. **Create a service account.** In the Google Cloud console, pick or create a project and enable the Google Play Android Developer API. Under IAM & Admin, Service Accounts, create an account without any role in the project, then add a JSON key to it. The key is a secret: whoever has it can read and refund your orders.
2. **Let it into your app.** In Play Console, open Users and permissions, invite the account's email address, and give it these permissions for your app only: **View financial data** and **Manage orders and subscriptions**. It needs nothing else.
3. **Create the products.** In Play Console, create a subscription for each product id that `GET /api/billing/plans` lists, each with the two auto-renewing base plans `monthly` and `yearly`, and activate them. A free trial is an offer with the id `free-trial` on each base plan. The server refuses a product it doesn't know. If your test app's products have other ids, give its server `APPLICATION_STORE_PRODUCT_SUFFIX`, which the listed ids of both stores then include.
4. **Set both `APPLICATION_GOOGLE_PLAY_*` settings** from [Configuration](configuration.md#settings) and restart the server. With only one of them it doesn't start and names the missing one. The JSON key can stay as it is in a [secret file](configuration.md#secret-files). In an `.env` file it has to be on one line in **single** quotes, since double quotes break the file:

   ```sh
   echo "APPLICATION_GOOGLE_PLAY_SERVICE_ACCOUNT='$(jq -c . key.json)'" >> .env
   ```

The server confirms every purchase to Google, so the app must not. Google refunds a purchase nobody confirmed within three days; if it fails, the server tries again each day and at every start.

Grace period and account hold are set for each base plan in Play Console. Owners keep access during the grace period and lose it during account hold, until the payment goes through.

## Have Google tell the server about renewals

Google Play publishes each change to a Pub/Sub topic, and Pub/Sub sends it to the server.

1. **Create a topic** in the **same Google Cloud project as the service account**; Google accepts no account of another project in step 3. Its name can't start with `goog`. In the topic's permissions, give `google-play-developer-notifications@system.gserviceaccount.com` the role Pub/Sub Publisher.
2. **Let Pub/Sub sign in as the service account.** On that service account, give `service-<project number>@gcp-sa-pubsub.iam.gserviceaccount.com` the role Service Account Token Creator. You need the role Service Account User on it yourself to create the subscription.
3. **Create a subscription** to the topic:

   | Field | Value |
   |---|---|
   | Delivery type | Push |
   | Endpoint URL | `https://<your domain>/api/billing/google-play/notifications` |
   | Enable authentication | On |
   | Service account | The one from above, whose key the server has |
   | Audience | Your app's package name |
   | Enable payload unwrapping | Off |
   | Expiration period | Never expire. Otherwise Google deletes the subscription after 31 days without activity |
   | Acknowledgement deadline | 60 seconds, as the server asks Google Play before it answers |
   | Retry policy | Exponential backoff |

4. **Turn the notifications on.** In Play Console, open your app, Monetize with Play, Monetization setup, enable real-time notifications, enter the topic's full name (`projects/<project id>/topics/<topic>`), and choose subscriptions and voided purchases only. Save, then press **Send test notification**. The server log shows `Google Play sent testNotification for <package name>`.

The address needs no sign-in, because the server accepts only messages with a token that Google issued to your service account for your package name. When it refuses one, the log says why: `Expected audience does not match` means the Audience field isn't the package name, and `its token belongs to another account` that another service account was chosen. Keep the address reachable and limit it generously in your proxy; the nginx configurations here allow 10 a second with bursts of 100. Google needs HTTPS with a publicly trusted certificate.

Google sends a message again until the server accepts it, for 7 days by default. If one never arrives, the server still asks Google once a day about every subscription whose period has ended.

## Test with licence testers

Licence testers buy the real products without paying. Their purchases are accepted everywhere, production included, since only people you list can make one.

**Prepare Google Play.** Publish the app to a track, internal testing is enough, and activate the products. In Play Console, open Settings, License testing, and list the testers' Google accounts. A tester can then also buy in a development build with the same package name.

**Connect the local server.** Put both settings in `deployment/dev/.env`, which Git ignores, and start the environment with its rollout script. The dev server sells products with the suffix `_dev`, such as `online_booking_salon_dev`, so the development app needs those in Play Console. The server log names the missing setting if it stops.

**Let Google reach it.** Port 8090 of the dev environment forwards only the stores' notification addresses and answers 404 to everything else. Open a tunnel to that port only, for example:

```sh
cloudflared tunnel --url http://localhost:8090
```

Create a second push subscription on the same topic, with the address it prints followed by `/api/billing/google-play/notifications`, and delete it when you are done. **Never open a tunnel to port 80:** the dev environment signs anyone in by email address alone. Without a tunnel, purchases still work, and the daily check, which also runs at every start, finds out about a subscription whose period ended.

**Try each case.** In a test a month lasts 5 minutes and a year 30, and a subscription renews up to 6 times. The grace period lasts 5 minutes and account hold 10. The log has a line for each notification, such as `Google Play sent subscriptionNotification 2 for <package name>`, and `GET /api/billing/subscription` shows the result.

| Case | How | Type in the log | What the server should show |
|---|---|---|---|
| Buy | Buy a plan with the card that always approves | 4 | `ACTIVE`, with the tier's benefits. Still there after 10 minutes, or the purchase wasn't confirmed |
| Pending payment | Buy with the slow card that approves after a few minutes | 4, once paid | Nothing until it is paid (the app gets `BILLING_PURCHASE_PENDING`), then `ACTIVE` |
| Renew | Wait for the period to end | 2 | `ACTIVE`, with a later end |
| Change tier | Pick a bigger plan, then a smaller one | 4 | Never two active subscriptions; the app decides whether a change applies at once or from the next period |
| Failed payment | In the Play Store, Payments & subscriptions, Subscriptions, switch the subscription to the card that always declines | 6, then 5 | `GRACE`, then `EXPIRED` on hold; `ACTIVE` again (type 1) with a working card |
| Cancel | Cancel it in the Play Store | 3, then 13 | `ACTIVE` without renewal until the period ends, then `EXPIRED` |
| Refund and revoke | In Play Console, Order management, refund the order and end the subscription | 12 | `EXPIRED` at once |

Refunding an older payment without ending the subscription changes nothing here: Google leaves it active, and so does the server.
