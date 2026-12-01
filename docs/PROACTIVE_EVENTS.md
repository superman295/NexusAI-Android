# NEXUS AI proactive notification and event monitoring

## Android notification listener

`NexusAINotificationListener` is now declared in `AndroidManifest.xml` with the official `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` permission and the `android.service.notification.NotificationListenerService` intent action. Android therefore exposes NEXUS in **Settings → Notifications → Notification access** / **Acesso às notificações**.

The Persistent Agent panel includes:

- a button opening the official Android notification-access settings;
- permission state detection from the secure `enabled_notification_listeners` setting;
- live listener-connection detection (`onListenerConnected`/process binding);
- monitor enable/disable;
- monitored package selection using common chips (Gmail, WhatsApp, GitHub, Messages) plus exact package names for other apps;
- sender/title keywords;
- required and excluded content keywords;
- quiet hours;
- sensitive-content blocking;
- per-hour event budget;
- recent event decisions and trigger names.

A blank package list means all non-sensitive notification apps are eligible. Exact package names are required because Android does not expose a consistent cross-version UI model for a fully dynamic picker without additional permissions.

## Filtering, privacy and token protection

The listener deliberately ignores:

- NEXUS notifications themselves;
- group summaries;
- ongoing/foreground-service notifications;
- notifications with `VISIBILITY_SECRET`.

The monitor can additionally drop content matching sensitive terms such as password, token, OTP, verification code, card/CVV and similar private material. Existing SMS/OTP masking remains active before storage. Monitor history is bounded to the existing notification retention window and the last 200 decisions.

Before the model is involved, events pass through:

1. package selection;
2. sender/title filter;
3. include/exclude keyword filter;
4. quiet-hour filter;
5. per-hour durable event budget;
6. ten-minute duplicate-key suppression;
7. two-minute in-memory trigger rate limiting.

Only accepted events call `PersistentAgentEngine.recordEvent`. If no durable objective trigger matches, no model activation or token-consuming model call is made. When at least one objective matches, a real durable background task is materialized and the existing persistent-agent authorization, budgets and execution rules apply.

## Trigger names

Notification events use stable lowercase names:

- `notification` — any accepted notification;
- `notification.<package>` — accepted notification from a package, with invalid characters normalized;
- `gmail.message` — additionally emitted for Gmail package notifications.

Objectives should use exact lowercase trigger names. Prefix forms such as `notification` also match more specific `notification.<package>` events.

## Gmail API

`GmailEventPoller` uses the existing official Google connector and Gmail API (`searchMail`) rather than scraping notifications. Its first poll only creates a baseline of current message IDs so existing mail is not replayed. Later polls emit `gmail.message` with compact sender/subject evidence only for newly discovered IDs.

The poller is invoked by the periodic WorkManager recovery worker. Android/WorkManager normally has a minimum periodic interval of 15 minutes and may further delay execution because of Doze, OEM battery management or missing network. This is event-driven polling, not constant idle model use.

Full email bodies are not copied into the event. After activation, the authorized agent can use the official Gmail connector tools to read the relevant message, preserving least-privilege and reducing accidental data exposure.

## External APIs and webhook inboxes

`external_monitor_upsert` configures an HTTPS endpoint or webhook-inbox URL, a lowercase persistent event name and an interval of at least 15 minutes. Optional bearer credentials are sealed through the encrypted `SettingsStore`; URLs containing embedded usernames/passwords are rejected. Responses are capped before hashing and compared by SHA-256.

The first successful poll is only a baseline. Later response changes record the configured event and activate matching objectives. `external_monitor_list` never exposes stored bearer credentials and `external_monitor_delete` deletes them after confirmation.

This supports real webhook workflows through services that expose a webhook inbox/API endpoint for received payloads. Direct inbound Internet push to a phone is not reliably possible without a public server, port forwarding or a provider-owned relay. NEXUS therefore implements webhook consumption by polling authorized webhook inboxes/APIs, and it also preserves the pre-existing outbound signed webhook system. An MCP server, Termux script, SSH worker or other authorized automation can alternatively call `persistent_event` when it receives a real webhook.

## File monitors

`file_monitor_upsert` configures a user-confirmed absolute file or directory path, event name, recursion/hidden-file options and an interval of at least 15 minutes. The first scan is a baseline. Later new, changed or removed files create compact events containing paths and change type. File contents are not uploaded automatically; after activation, the authorized persistent agent can inspect the relevant file with normal file permissions and tool controls.

Scans are bounded to 5,000 files or 128 MiB of cumulative file sizes per poll to avoid excessive battery and I/O use. Android scoped-storage rules still apply.

## GitHub, schedules and MCP

Existing proactive event systems are preserved:

- GitHub Actions completion/failure polling emits `github.workflow.completed` or `github.workflow.failed` with durable run-level deduplication;
- interval-based persistent objectives continue through durable scheduling and WorkManager recovery;
- MCP/local/remote tools can inject real events through `persistent_event` after an actual external trigger;
- outbound signed webhooks remain available for notifying external services about NEXUS task events.

## Emulator validation performed

On a booted Android API 30 emulator:

1. `pm dump com.nexusai.android` showed `android.service.notification.NotificationListenerService` with the correct `BIND_NOTIFICATION_LISTENER_SERVICE` permission;
2. `cmd notification allow_listener com.nexusai.android/com.nexusai.phone.NexusAINotificationListener` enabled access;
3. `dumpsys notification` listed NEXUS under allowed, enabled and live notification listeners;
4. a real shell-posted notification (`Deploy finished`) was captured and recorded in `files/notification_monitor.json` as an accepted event with triggers `notification` and `notification.com.android.shell`;
5. a test persistent objective configured with `notification.com.android.shell` changed to `RUNNING`, recorded the event and materialized durable background task `bg_5263643a`.

The final task remained queued in the emulator because no real model/provider credential was configured. The wake-up path itself was proven end-to-end: Android notification → listener → privacy/filter/rate decisions → persistent event → matching objective → durable background task creation.

## Validation still required on the physical Galaxy A54

The development environment does not have the user's physical device or accounts. The user still needs to verify on the Galaxy A54:

- NEXUS appears in Samsung/Android notification-access settings and remains enabled after reboot;
- Gmail notifications arrive and are filtered as expected;
- Gmail OAuth/API polling works with the user's Google account;
- real objectives execute with real provider credentials;
- WhatsApp/GitHub or other selected apps behave as expected;
- One UI battery/background settings do not excessively delay periodic external-event polling.

No physical-device or real-account result is claimed here.
