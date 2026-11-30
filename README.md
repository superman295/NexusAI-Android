# NEXUS AI

NEXUS AI is an independent professional Android workspace for AI chat, programming, productivity and bounded multiagent collaboration. It is based on the audited OpenPhoneUse Advanced codebase but uses a separate applicationId, name, repository and visual identity.

See [NEXUS_IMPLEMENTATION.md](NEXUS_IMPLEMENTATION.md) for implemented functionality, architecture decisions and honest limitations.

## Build

```bash
./gradlew :app:assembleRelease
```

The release is ARM64-only and targets modern Samsung devices such as the Galaxy A54. Release signing configuration is intentionally outside the repository.
