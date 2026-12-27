# Declarations for Google Play

The answers for the forms of Play Console, for version 1.1.0. A maintainer has to read them, send them from the account of Grupo EFE, S.A., and be responsible for them. They are written in English because the reviewers of Google read them.

The rules were read on 2026-12-24. Google changes them, and the forms can use other words. If a question is not here, answer it with what the [privacy policy](../../apps/website/src/legal/privacy.en.md) says, and add it to this document.

The texts in boxes are ready to copy. Google does not say how long they can be, so each one has fewer than 500 characters.

## Before you send it

- [ ] A signed bundle, from the [Release workflow](../releases.md#make-a-signed-version).
- [ ] In Play Console, the upload key is [the one of OpenSMS](../releases.md#publish-a-version).
- [ ] The [two videos](#videos) and the [screenshots](README.md#images) show the version that you send, and Google can open the videos without an account. The ones of this folder are of version 1.0.0.
- [ ] The app works on a real phone. Photos and groups were tested with a real carrier, as [ADR 0033](../adr/0033-functions-after-v1.md) asks.
- [ ] The [privacy policy](https://opensms.app/privacy/) of the website has the functions of this version.
- [ ] Every answer of this document is still true for the version that you send.

## Store settings

| Field | Answer |
|---|---|
| App or game | App |
| Category | Communication |
| Tags | Only the ones about SMS and messages. Google accepts 5 at most, from its own list. |
| Price | Free |
| Languages | English (United States) by default, and Spanish (Latin America) |
| Email | `admin@opensms.app`, the one of the website. Anyone can see it. |
| Website | `https://opensms.app` |

## App content

| Declaration | Answer | Reason |
|---|---|---|
| Privacy policy | `https://opensms.app/privacy/` | It is public, and the settings of the app also open it. |
| Ads | No | There are no ads or libraries of ads. |
| Advertising ID | No | The app does not have the permission `AD_ID`. |
| Sign-in details | All the functions are available without special access | There are no accounts. Add the [instructions for the reviewer](#instructions-for-the-reviewer) if the form lets you. |
| Target age | 18 and over | The messages cost money, and the user is responsible for the ones that the API sends. |
| Appeals to children | No | |
| News | No | |
| Government | No | |
| Financial features | None | |
| Health | None | |

### Content rating

Choose the category for communication apps.

| Question | Answer |
|---|---|
| Violence, sex, bad language, drugs or gambling in the app | No |
| The users can communicate with each other | Yes, by SMS and MMS. Nobody moderates the messages, because they do not pass through the project. |
| The users can block other people | Yes. They block numbers, with the list of Android. |
| The app shares the location of the user with other users | No |
| The user can buy digital products | No |

### Data safety

For Google, "collect" is to send data off the phone, [even if the developer does not receive it](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en). Grupo EFE, S.A. receives nothing, but the API answers the systems of the user, and Firebase gets an identifier. For this reason, the answer cannot be "no data collected".

| Question | Answer | Reason |
|---|---|---|
| Does the app collect or share data? | Yes | |
| Is all the data encrypted in transit? | **No** | The API uses HTTP: [ADR 0006](../adr/0006-api-authentication-and-transport.md). The page of the app will say it. |
| Can the users ask for their data to be deleted? | No | The project does not have it. The user deletes it on the phone, and in their own systems. |
| Can the users create an account? | No | |

| Data | Collected | Shared | Temporary | Can the user choose? | Purpose |
|---|---|---|---|---|---|
| Messages: SMS or MMS | Yes | No | No | Yes | App functionality |
| Device or other IDs | Yes | No | No | Yes | App functionality |

- **SMS and MMS:** the API gives the number, the text, the files and the status of its messages to the systems that have a key. It gives all the messages of the phone only if the user allows it. The webhooks send the number and the status. They send the messages that arrive, with their text, only if the user turns it on for each webhook.
- **Device or other IDs:** the installation identifier of Firebase, [which its library sends to Google](https://firebase.google.com/docs/android/play-data-disclosure), only if the user turns on Firebase.
- **Not shared:** Google does not count what the user decides to send after a clear warning. The app shows one before it turns on the API, the history and Firebase, another one next to the address of each webhook, and another one before a webhook receives the messages that arrive.

Do not declare the rest, because it does not leave the phone:

- **Contacts:** the app only reads them to show names. The API does not have them.
- **Phone number:** the app can read the one of the SIM. The API does not give it.
- **Location, use of the app and errors:** the app does not read them or send them. The user can create a diagnostic file by hand and share it. It does not have messages, numbers, names, keys or addresses.

The photos, the videos and the other files of an MMS are part of the message, and for Google the type "SMS or MMS" includes its content. The app only opens the files that the user chooses. If the form asks for them apart, answer the same as for the messages.

## SMS permissions

[The rules](https://support.google.com/googleplay/android-developer/answer/10208820?hl=en) allow them for the default SMS app. Choose only **Default SMS handler**. The other uses of the list, such as backups or device automation, are not the ones of OpenSMS.

| Permission | What for |
|---|---|
| `RECEIVE_SMS` | To receive the messages, save them and notify them. |
| `READ_SMS` | To show the conversations and search in them. |
| `RECEIVE_MMS` | To receive the photos and the messages of the groups. It is new in version 1.1.0. |
| `SEND_SMS` | To send what the user writes, and what their systems ask for through the API. |

Core functionality:

```text
OpenSMS is an SMS app. The user chooses it as the default SMS app, and with it receives, reads, searches and sends SMS and MMS, in conversations, groups and notifications. Android gives the SMS permissions with that role: the app never asks for them before, and does not work without the role. If the user chooses another app, OpenSMS stops sending and reading.
```

The API, in the same form. Do not leave it out: a reviewer who finds it later could think that it was hidden.

```text
OpenSMS also has an optional API, off by default. The user turns it on after a warning, and gives a key to their own systems, such as a store, so that they send SMS with this phone. A permanent notification shows that it is on, with a button to turn it off. Those systems read other messages, or receive the new ones, only if the user allows each in its own dialog. The developer receives no message.
```

### Instructions for the reviewer

```text
No account is needed. Use a phone with a SIM.
1. Open OpenSMS and tap "Set as default app".
2. Tap + to write an SMS. Received messages appear in the list. In a conversation, + adds a photo.
Optional API:
3. In Settings, turn on "Use the API", read the warning and copy the key.
4. The API tab shows the address. From a computer on the same Wi-Fi, use the example of "How to use the API" with that key and your own number. The phone sends a real SMS.
5. "Turn off" in the notification stops it.
```

## Foreground service

The app has only one, of the type `specialUse`. Google [reviews each case](https://support.google.com/googleplay/android-developer/answer/13392821?hl=en), so choose the option to write your own.

What it does:

```text
It runs a small HTTP server inside the phone, so that the systems of the user on their local network can send SMS with this phone, and it sends the messages that are waiting. The user turns it on in the app. A permanent notification shows that it is on, and has a button to turn it off. It is off by default.
```

If Android delays it:

```text
The systems of the user cannot connect, and their requests fail. For example, a store could not tell a customer that an order is ready. The app cannot know when a request will come, so it cannot wait for a scheduled job.
```

If Android interrupts it:

```text
The address stops answering, and the messages that are waiting are not sent until it starts again. The queue is stored, and OpenSMS never repeats by itself a message that could have been sent. The user turned it on so that it answers at any time, and would only notice it when an SMS does not arrive.
```

Why another type is not enough:

```text
No other type describes a local server. "dataSync" stops after 6 hours a day and cannot start after a reboot. "connectedDevice" is for accessories, and "remoteMessaging" is to continue the messages of the user on another device. Here, a system of the user makes a request, and the phone answers it.
```

## Contacts

There is no form for them yet. From 2027-01-27, an app that targets Android 17 (API 37) [has to explain](https://support.google.com/googleplay/android-developer/answer/16909972?hl=en) why it needs `READ_CONTACTS`. OpenSMS targets API 36.

When it changes, this is the reason:

```text
OpenSMS is the default SMS app. It shows the name of each person in the list of conversations, in the notifications and in the search. The contact picker only gives the people that the user chooses one by one, so it cannot put names on the messages that arrive. Android gives the permission with the role of SMS app, and the user can remove it. The names stay on the phone.
```

## Videos

Google asks for one for the SMS permissions and another one for the service. It accepts a link to YouTube, which it prefers, or to a file.

| File | Form |
|---|---|
| [`videos/sms-app.mp4`](videos/sms-app.mp4) | SMS permissions |
| [`videos/foreground-service.mp4`](videos/foreground-service.mp4) | Foreground service |

If the app changes, record them again in English, on an emulator, with the invented data and the build of [the screenshots](README.md#images). Never record a real conversation or a key that works after the video. The key of these ones was deleted with its emulator.

**SMS app**

1. Open OpenSMS and make it the default app.
2. Receive an SMS and show its notification.
3. Open the conversation, answer it, and write a new message.
4. Search for a word.

**Service**

1. In **Settings**, turn on **Use the API**. Leave the warning on the screen for enough time to read it.
2. Show the notification, and the address in the **API** tab.
3. Go to the home screen. Send a request from a computer, and show that the message leaves the phone.
4. Tap **Turn off** in the notification. Repeat the request, and show that nobody answers.

## Why Google could reject it

- **HTTP without encryption.** The [User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en) asks to send personal data with modern cryptography. The maintainer accepted this risk in ADR 0006.
- **The API.** The SMS rules do not mention gateways, and they forbid the remote control of a phone. The answers say what the API does and who controls it.
- **The service.** The rules want a service to run only while it is necessary, and this one waits for requests until the user turns it off.

If it is rejected, do not change an answer so that it passes. Write the reason below, and decide what to do in an ADR. GitHub Releases is the other channel.

## Results

| Date | Version | Track | Result |
|---|---|---|---|
| 2026-12-24 | 1.0.0 (2) | Production | Approved and public |
| | 1.1.0 (3) | | Not sent yet |
