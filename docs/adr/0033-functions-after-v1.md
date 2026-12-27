# 0033 — Functions after v1.0

- Status: Accepted
- Date: 2026-12-26
- Related issue: none. The maintainer decided it directly. The work was in [#29](https://github.com/Open-Layer/OpenSMS-legacy/issues/29), [#36](https://github.com/Open-Layer/OpenSMS-legacy/issues/36), [#39](https://github.com/Open-Layer/OpenSMS-legacy/issues/39) to [#43](https://github.com/Open-Layer/OpenSMS-legacy/issues/43) and [#46](https://github.com/Open-Layer/OpenSMS-legacy/issues/46).

## Context

[ADR 0030](0030-smaller-scope-of-v1.md) removed five functions so that v1.0 did not wait for them, and said that adding one of them later needs a new ADR. Version 1.0.0 is built and signed, so they no longer delay it.

Three points were open in the previous decisions:

- [#29](https://github.com/Open-Layer/OpenSMS-legacy/issues/29) did not choose where the blocked numbers are.
- [ADR 0009](0009-webhooks.md) did not say where an incoming message waits until a system receives it.
- [ADR 0011](0011-default-sms-role-and-mms.md) did not define the phones and carriers that validate MMS.

## Options

**Blocked numbers**

- **The list of Android.** It is the same one that the phone app uses, and the default messaging app can read and change it. Android discards the messages of those numbers before OpenSMS receives them. The list stays if the user changes the messaging app.
- **A list of OpenSMS.** The app decides what to do with each message, but it has to store the messages that it hides, and the calls of those numbers still ring.

**Incoming messages that wait for a webhook**

- **Copy the text to the database of the gateway.** Simple, but it duplicates private messages outside the message store, against [ADR 0010](0010-persistence-and-data-protection.md).
- **Keep only the identifier of the message.** The phone reads the text from the message store when it sends the event. If the user deletes the message before, the event is not sent.

## Decision

OpenSMS will have these functions, in versions after 1.0.0 and in this order. Each one has its own pull request, and v1.0.0 does not change.

1. **Blocking numbers.** With the list of Android. The user blocks and unblocks a number from its conversation and from a list in the settings. OpenSMS does not store, notify or forward the messages of those numbers, because it never receives them.
2. **Forwarding incoming SMS through webhooks.** The event `message.received`, as [ADR 0009](0009-webhooks.md) decided:
   - It is off by default. Each webhook has its own switch for it, apart from the other events. Before turning it on, the phone says what leaves the phone and where, and the user has to accept.
   - The event has the sender, the text, the date and the SIM. It is signed and retried as the other events of [ADR 0023](0023-webhooks-of-the-messages.md).
   - The phone keeps only the identifier of the message until the system receives the event. The log never has the number or the text. If the user turns the switch off, the events that wait are deleted.
   - Only the messages that arrive while the API is on and the webhook has the switch on. The ones that arrived before are never sent.
3. **The diagnostic file,** as [ADR 0010](0010-persistence-and-data-protection.md) decided. The user creates it by hand, reads it on the phone and then shares or saves it. It has the versions, the phone model, the permissions, the settings and the counts and codes of the errors. It never has texts, numbers, names, keys, secrets or addresses of other systems, and a test checks it.
4. **MMS,** with the format of [ADR 0011](0011-default-sms-role-and-mms.md): receiving and sending in the app first, then the API and the webhooks as [ADR 0007](0007-rest-api-contract-v1.md), [ADR 0009](0009-webhooks.md) and [ADR 0018](0018-history-of-the-api.md) described them. The limits of [ADR 0012](0012-abuse-prevention-and-rate-limiting.md) do not come back ([ADR 0019](0019-no-sending-limits.md)).
5. **Writing to groups,** after MMS, only in the app.

A version does not include MMS or groups until a maintainer has tested them on real phones, with the carriers that the maintainer chooses. The automated tests still never send a real SMS or MMS.

## Consequences

- OpenSMS can be the only messaging app of more people when MMS and groups exist. Until then, photos and group messages are still lost.
- A number that the user blocks in OpenSMS is also blocked for calls, and a number blocked in the phone app is blocked in OpenSMS. A blocked message cannot be recovered.
- With `message.received`, private messages and verification codes leave the phone. Google Play asks for a prominent explanation and consent for it, and the declarations and the privacy policy have to change before the version that has it.
- If the user deletes a message before a system receives its event, that system never knows it. The history of the API does not have it either.
- The website, the texts of Google Play and the user guide change with the version that has each function, not before. The website is published as soon as it changes.
- The component that receives MMS stops being empty when MMS exists, and the app asks for the permission to receive them.

## Supersedes / Superseded by

Changes the scope of [ADR 0001](0001-product-scope-v1.md) and of [ADR 0030](0030-smaller-scope-of-v1.md). What ADR 0030 says about v1.0 still applies.
