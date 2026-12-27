# OpenSMS — Agent Instructions

## Organization Standards

Read and follow:

- https://github.com/Open-Layer/.github/blob/main/AGENTS.md
- https://github.com/Open-Layer/.github/blob/main/CONTRIBUTING.md

Report any inability to access these documents.

## Project Overview

OpenSMS is an Android app that replaces the default
messaging app and also works as an SMS gateway, through
a REST API on the local network.

## Approved Scope (v1)

- Messaging app: SMS, dual SIM and search.
- Embedded REST API to send SMS.
- Message queue and delivery status.
- Message history through the API, disabled by default.
- Bulk and scheduled sending through the API.
- Webhook notifications of the sent messages.
- Requests to send through a Firebase project of each
  user, disabled by default.

Approved for the versions after 1.0, in this order: number
blocking, forwarding incoming SMS through webhooks,
diagnostic file, MMS and writing to groups. A version does
not include MMS or groups until a maintainer has tested
them on real phones.

Out of scope: relay or cloud server, multiple phones,
backup and restore.

See docs/adr/0001-product-scope-v1.md, the ADR 0020 and
0024 for the bulk and scheduled sending, the ADR 0027 for
Firebase, the ADR 0030 for what v1.0 does not have, and
the ADR 0033 for what comes after it.

## Project-Specific Requirements

- Protect phone numbers and message content.
- Prevent unauthorized SMS transmission.
- Consider rate limiting and abuse prevention.
- Prevent duplicate message transmission.
- Consider retries and idempotency.
- Respect Android permission and background
  execution restrictions.
- Never send real SMS or MMS messages during automated
  tests.
- Only `:core:telephony` may call the Android SMS and
  MMS APIs.
- Never log message content, full phone numbers or
  tokens.
- Do not copy, translate or adapt code or resources from
  GPL projects, including Traccar SMS Gateway and Fossify
  Messages. See
  docs/adr/0002-license-and-reference-policy.md.
- docs/openapi.yaml is the contract of the API. Change it
  together with the code. The tests compare them.
- The API uses HTTP without encryption by an explicit
  maintainer decision. Keep the controls listed in
  docs/adr/0006-api-authentication-and-transport.md.

## Architecture

Kotlin, Jetpack Compose and Material 3, with `minSdk` 29
and modules split by responsibility.

The app is in apps/mobile, the website in apps/website and
the documentation in docs. See
docs/adr/0028-repository-layout-and-website-hosting.md.

Before opening a pull request that changes the app, run
`./gradlew check assembleDebug assembleRelease` in
apps/mobile. It needs JDK 17 and the Android SDK platform
37.0. If it changes the website, run `npm run check` and
`npm run build` in apps/website.

A change of apps/website in main is published.

Read docs/adr/README.md before changing code. Record new
decisions there.

## Current Status

The v1 decisions are approved and recorded. The app sends,
receives, shows and notifies SMS. The gateway sends SMS to
one or many people with one or two SIMs, now or at a
date, tells their status, cancels, retries, reads the
history and notifies through webhooks. It also accepts
requests through Firebase.

Version 1.0.0 is on Google Play. The functions of the
ADR 0033 are in main, and no version has them yet. CI
signs the versions. See docs/releases.md.

The issues before December 24, 2026 are in
https://github.com/Open-Layer/OpenSMS-legacy. See
docs/adr/0029-new-repository.md.

Do not implement unapproved decisions.
