# 0032 — Google signs what the users install

- Status: Accepted
- Date: 2026-12-24
- Related issue: none. The maintainer decided it directly, while preparing the first version for Google Play.

## Context

[ADR 0013](0013-distribution-and-signing.md) decided to use the key of OpenSMS in Google Play and in GitHub, so that the users can move between the two channels. For that, a maintainer had to give Google a copy of the key before the first public version.

Google now creates several keys for each new app: one for Android 16 and earlier, and others for Android 17, which also resist quantum computers. Its [documentation](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en) does not say if the key of the developer works with the ones for Android 17. Nobody has installed OpenSMS from Google Play or GitHub yet, so the change does not affect anyone.

## Options

- **Give the key of OpenSMS to Google.** The project can always sign an update without Google. It needs a copy of the key outside the organization, and it is not clear that the users of Android 17 can change channel.
- **Keep the keys of Google.** There is nothing to configure, and the key of OpenSMS stays in the organization. GitHub depends on Google Play to have the same signature.

## Decision

- Google signs the app with its own keys. Nobody gives it the key of OpenSMS.
- The key of OpenSMS signs the bundles that a maintainer uploads. It is what Google calls the upload key.
- The release of GitHub has the signed, universal APK that a maintainer downloads from Play Console, with its checksum. It has the same signature as the app of Google Play.
- The APK that CI signs is only for tests. It is not published while the app is in Google Play.

## Consequences

- The users can move between Google Play and GitHub without removing the app.
- A version reaches GitHub after Google Play, and not before.
- If the key of OpenSMS is lost or somebody else gets it, a maintainer asks Google for a new one. The users do not notice it.
- If Google removes the app, the project cannot update the ones that are installed. Those users have to remove OpenSMS and install the APK that CI signs. Android keeps their messages, but they lose the settings, the API keys and the webhooks.
- If Google rejects the app before the first version, GitHub is the only channel, with the APK that CI signs.
- Google could change the app before it delivers it. The users trust it, as with any other app of Google Play.
- After the first public version, Google limits how to change its key.
- CI does not change. [The guide of the releases](../releases.md) has the new steps.

## Supersedes / Superseded by

Changes the key of [ADR 0013](0013-distribution-and-signing.md), and the use of the APK in [ADR 0031](0031-signing-in-ci.md).
