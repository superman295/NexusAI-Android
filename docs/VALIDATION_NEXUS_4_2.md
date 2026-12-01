# NEXUS AI 4.2.0 proactive monitoring validation

## Scope

Validation covered real notification-listener declaration and binding, notification filtering/recording, event-to-objective activation, external API/webhook-inbox polling, Gmail polling logic, local file monitoring, unit tests, lint and release packaging. No event or result was simulated as a substitute for implementation evidence.

## Emulator evidence — Android API 30

A debug build was installed on the booted `opu_alpha_api30` emulator.

Verified evidence:

1. `pm dump com.nexusai.android` contained `android.service.notification.NotificationListenerService` for `com.nexusai.android/com.nexusai.phone.NexusAINotificationListener` with permission `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE`.
2. `cmd notification allow_listener com.nexusai.android/com.nexusai.phone.NexusAINotificationListener` enabled the listener.
3. `dumpsys notification` showed NEXUS under:
   - Allowed notification listeners;
   - All notification listeners enabled for current profiles;
   - Live notification listeners.
4. A real shell-posted notification titled `Deploy finished` was captured.
5. `files/notification_monitor.json` contained an `accepted` history record for package `com.android.shell`, title `Deploy finished`, events `notification` and `notification.com.android.shell`.
6. A temporary validation objective with trigger `notification.com.android.shell` changed to `RUNNING`, recorded `Event notification.com.android.shell matched.` and materialized durable background task `bg_5263643a` titled `Persistent: Emulator notification validation`.

The materialized task remained queued because the emulator had no real model/provider credential. This still proves the proactive wake-up path end-to-end up to authorized durable task creation. It does not prove paid/model execution.

## Unit/integration evidence

Targeted tests cover:

- manifest declaration and package filtering;
- sender/include/exclude/quiet/sensitive filters;
- duplicate and rate limiting behavior;
- external HTTPS/webhook-inbox first-poll baseline and changed-response event activation;
- URL credential rejection and 15-minute minimum polling interval;
- file-monitor baseline, real new-file detection, event recording and durable objective activation;
- missing paths and short intervals rejection.

Final full local unit suite: **1,383 tests, 0 failures, 0 errors, 1 skipped**.

## Gmail validation boundary

The Gmail poller uses the existing official Google connector/Gmail API. Its first poll intentionally creates a baseline rather than replaying old mail. Real Gmail OAuth/account validation was not possible in this environment because no user Google account or physical device was available.

## Physical-device validation boundary

The following still require the user's Galaxy A54 and accounts:

- confirming Samsung notification-access settings show NEXUS after installation and reboot;
- receiving a real Gmail notification;
- Gmail OAuth/API polling with the user's account;
- executing a complete authorized task with a real model/provider credential;
- WhatsApp/GitHub package behavior;
- Samsung One UI battery/Doze timing.

These limitations are explicit and are not claimed as validated.

## Release packaging

- `lintRelease`: passed.
- `assembleRelease`: passed.
- Signed ARM64 APK SHA-256: `f2d80e7ecb3ae9c30eaa6330c85985b5582a41bf019d5f296cc0880a972467a3`.
- Signer certificate SHA-256 matched `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.
- Package metadata: `com.nexusai.android`, versionCode 6, versionName 4.2.0.
