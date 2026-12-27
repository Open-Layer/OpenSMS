# 0030 — Smaller scope of v1

- Status: Accepted, partly superseded by [ADR 0033](0033-functions-after-v1.md)
- Date: 2026-12-24
- Related issue: none. The maintainer decided it directly. The work was in [#29](https://github.com/Open-Layer/OpenSMS-legacy/issues/29), [#36](https://github.com/Open-Layer/OpenSMS-legacy/issues/36), [#39](https://github.com/Open-Layer/OpenSMS-legacy/issues/39) to [#43](https://github.com/Open-Layer/OpenSMS-legacy/issues/43) and [#46](https://github.com/Open-Layer/OpenSMS-legacy/issues/46).

## Context

[ADR 0001](0001-product-scope-v1.md) included functions that do not exist yet, and v1.0 had to wait for them. The largest one is MMS: it needs its own message format, depends on each carrier and cannot be validated without real phones.

## Options

- **Build them before v1.0.** The app is more complete, but the release waits for a lot of work and for tests with several carriers.
- **Leave them for a later version.** The release does not wait, but the project keeps promising them.
- **Remove them.** The scope is what the app already does.

## Decision

OpenSMS will not have these functions:

- MMS, in the app, in the API and in the webhooks.
- Writing to groups, because the messages of a group are MMS.
- Forwarding the incoming SMS through webhooks. The event `message.received` will not exist.
- Blocking numbers.
- The diagnostic file.

v1.0 does not wait for them. Adding one of them later needs a new ADR.

What the previous ADRs say about these functions no longer applies, also in the ones that do not link to this one. The rules that prevent sending real messages in the tests still include MMS.

## Consequences

- Photos and group messages are lost while OpenSMS is the default app. The app says so before it asks for the role, and the website before the installation.
- Some people cannot use OpenSMS as their only messaging app.
- A system can read the answers with the history of the API, if the user allows it, but the phone does not notify them.
- The numbers that the user blocks in Android stay blocked, because Android discards their messages before OpenSMS receives them. OpenSMS has no screen to change that list.
- To report a problem, the user has to describe it. There is still no telemetry or automatic crash reporting.
- The component that receives MMS stays in the app, empty, because Android only gives the messaging role to the apps that declare it.

## Supersedes / Superseded by

Changes the scope of [ADR 0001](0001-product-scope-v1.md). Removes the MMS and their attachments from [ADR 0007](0007-rest-api-contract-v1.md), [ADR 0010](0010-persistence-and-data-protection.md), [ADR 0011](0011-default-sms-role-and-mms.md), [ADR 0014](0014-testing-strategy-and-ci.md) and [ADR 0018](0018-history-of-the-api.md), the incoming messages from [ADR 0009](0009-webhooks.md), and the diagnostic file from [ADR 0010](0010-persistence-and-data-protection.md).

[ADR 0033](0033-functions-after-v1.md) adds these functions after v1.0.
