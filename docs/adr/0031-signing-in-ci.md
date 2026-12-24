# 0031 — Signing the versions in CI

- Status: Accepted, partly superseded by [ADR 0032](0032-signing-key-of-google-play.md)
- Date: 2026-12-24
- Related issue: [#44 of OpenSMS-legacy](https://github.com/Open-Layer/OpenSMS-legacy/issues/44)

## Context

[ADR 0013](0013-distribution-and-signing.md) decided that CI builds the versions, that a maintainer authorizes them, and that Google Play and GitHub use the same key. It did not say how CI uses the key.

Whoever has the key can make an app that Android accepts as an update of OpenSMS. A build runs the code of many plugins and libraries, and any of them could read what the build can read.

## Options

- **Sign with Gradle.** It is the usual way and needs less code, but the whole build can read the key.
- **Sign in a separate job.** It needs a script, but the key is only next to the tools of Android and Java.

## Decision

- `release.yml` has two jobs. The first one tests and builds the app without any secret. The second one signs the result with `apksigner` and `jarsigner`, and does not run the code of the build.
- The key is in the environment `release` of GitHub. Only `main` can use it, and only after a member of the team `maintainers` approves each run.
- The job fails if the key is not the expected one. Its fingerprint is a public variable.
- Every pull request tests the script with a key that only exists during the test.
- The workflow starts by hand and publishes nothing. A maintainer downloads the files, sends the bundle to Google Play and creates the release of GitHub.

## Consequences

- Google creates its own key for each new app, unless the developer changes it. A maintainer has to give Google a copy of the key of OpenSMS before the first open test or production version. If not, the users cannot move between the two channels.
- Google recommends a different key to upload the bundles. OpenSMS uses only one: CI needs the key of the app anyway, for the APK of GitHub.
- Anyone who can read the repository can download the signed files of a run during 30 days, before they are published.
- An administrator of the repository can skip the approval, because GitHub allows it by default.
- [The guide of the releases](../releases.md) says how to create the key, keep it and use it.

## Supersedes / Superseded by

Completes [ADR 0013](0013-distribution-and-signing.md). With [ADR 0032](0032-signing-key-of-google-play.md), nobody gives the key to Google, and the APK of CI is only for tests.
