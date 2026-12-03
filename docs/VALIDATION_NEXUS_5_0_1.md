# NEXUS AI 5.0.1 — validation and continuation audit

Date: 2026-12-03
Base continued: GitHub `main` at `9a3bc8c` (NEXUS 5.0.0 self-evolving implementation by another AI), not a project restart.

## What was audited

- Self-awareness engine and internal inspection/configuration tools.
- Dynamic self-evolution extensions, generated scripts, plugin synchronization, tests and rollback.
- Security-core protected paths.
- Autonomy levels, permanent category grants, budgets, operational learning and kill-switch enforcement.
- Smart environment setup, official social connectors and creative studio.
- Plugin/skill state handling.

## Defects corrected in 5.0.1

1. Self-awareness reported a hardcoded `5.0.0` application version. It now uses `BuildConfig.VERSION_NAME`.
2. The emergency kill-switch did not block new agent/model runs globally. `AgentRunner` now checks it before budget checks or provider calls.
3. “Daily” autonomy spend was never reset after the date changed. Date-keyed reset is now persisted.
4. `maxRunsPerDay` in permanent category grants existed in configuration but was not enforced. It is now enforced.
5. Dynamic extension creation/upgrades could install executable commands without an additional direct confirmation. Creation/upgrade now requires explicit confirmation.
6. Dynamic extension rollback now requires explicit confirmation.
7. Reinstalling/upgrading a plugin reset it to enabled. Existing enabled/disabled state is now preserved.
8. Plugin/skill configuration returned success even when the target ID did not exist because a non-null Boolean was compared to null. Missing targets now return an error.
9. Dynamic plugins synchronized from self-evolution ran in the wrong working directory, so relative script paths were not reliably executable. Generated commands now enter the extension workspace first.
10. Instagram “publish” stopped after creating a media container. It now performs the required second `media_publish` call and reports failure if no creation id is returned.

## Security posture after the fixes

- `SecurityCoreGuard` still blocks autonomous modification of security/auth/risk/autonomy/evolution core files, the manifest, settings, keystore and ProGuard files.
- `RiskCategory.SECURITY` confirmations are still required for sensitive configuration, native-update proposals and smart setup installation.
- Dynamic evolution can create executable extensions only after confirmation. Generated extension versions are retained for rollback.
- Social publishing remains blocked unless a permanent category grant or other explicit authorization path permits it.
- Credentials are read through encrypted settings/connectors and are not embedded in source or test fixtures.

## Validation performed locally

- Baseline NEXUS 5.0.0 GitHub implementation: **1,387 unit tests, 0 failures, 0 errors, 1 skipped**.
- Final 5.0.1 local validation: **1,390 unit tests, 0 failures, 0 errors, 1 skipped**.
- `lintRelease` passed and the ARM64 release APK was produced successfully.
- The release APK was manually signed with the same certificate used by previous public releases.
- New APK SHA-256: `1b6f106e50aaa811314e4ca076d52fa41736616309a4672b2c6caa7da2f31548`.
- Signer certificate SHA-256: `a4a61ec5a3e000c8a1abc722cb34c3b904ba7e7fb43fc5c96dc48dc10c379a4a`.

## In-place update validation

The update test installed public NEXUS 4.2.0 (`versionCode=6`), updated it in place to public NEXUS 5.0.0 (`versionCode=7`), then installed signed NEXUS 5.0.1 (`versionCode=8`) with `adb install -r` without uninstalling. Android returned `Success`; `firstInstallTime` stayed `2026-12-03 01:46:26` while `lastUpdateTime` changed to `2026-12-03 01:57:56`, proving an in-place update rather than reinstall. Package name, signing certificate continuity and increasing `versionCode` were verified.

The emulator initially contained an older debug-signed 4.1.0 build, which correctly refused installation of the public release because Android does not allow certificate changes without uninstalling. That debug build is not representative of public installations. It was removed only inside the disposable emulator, then the public 4.2.0 APK was installed as the real baseline.

## Known limitations

- Physical Galaxy A54/Android 17 validation still requires the user's device.
- Real OAuth/social/provider API use requires the user's own accounts and credentials.
- GitHub release automation currently requires repository signing secrets (`RELEASE_KEYSTORE_BASE64`, passwords and alias). A manual local signed release remains valid; missing GitHub secrets affect only CI-created drafts.
- Dynamic extensions are powerful executable automation. Confirmations and audit reduce risk, but users should review command previews carefully.
