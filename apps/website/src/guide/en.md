## Before you start

OpenSMS replaces the messaging app of your phone. You need Android 10 or later, and a SIM that can send SMS.

Before you change, keep in mind its limits:

- **No RCS chats.** Android does not offer them to other apps. They are the ones that show when the other person is typing.
- **No photos or group messages.** They are MMS, and they are lost while OpenSMS is the default app. If you need them, keep your current app.
- **Not for emergencies.** A message can arrive late or never. Call the emergency number of your country.

There is another open source project with the same name, which is also an SMS gateway. It is not related to this one. This is the OpenSMS of Grupo EFE, S.A., and its website is `opensms.app`.

## Install it and make it your messaging app

1. If you use RCS chats, turn them off in your current app. In Google Messages, touch your picture and open **Messages settings > RCS chats**. If you do not, other people can keep writing to you there, and you will not see it.
2. Install OpenSMS and open it.
3. Touch **Set as default app** and choose OpenSMS. If Android does not ask you, touch **Open settings** and choose it as the SMS app.
4. Turn on the notifications when the app offers it. Without them, the messages arrive, but OpenSMS cannot tell you.
5. If you see numbers instead of the names of your contacts, open **Settings > Contact names** and allow the access. It is optional: there you can also remove it.

The SMS that you already had appear by themselves, because Android stores them and not each app.

**To go back to another app,** choose it in the settings of Android, in the default apps. Your SMS stay on the phone. The API of OpenSMS stops, and the messages that were waiting are not sent.

## Read and write messages

- **Write.** Touch the **+** button and write a name or a number. To answer, open the conversation.
- **Write to several people.** Add them all in **To**. Each one receives a separate message and does not see the others. The screen tells you how many SMS it uses in total.
- **Choose the SIM.** With two SIMs, choose the one that sends each message, next to the text or in **From**.
- **Answer from the notification.** Touch **Reply** or **Mark as read**. If the phone is locked, it asks you to unlock it before it sends anything.
- **Search.** Touch **Search messages** and write a word, a name or a number.
- **Copy or delete.** Touch a message to see its options. To delete a conversation, press it for a moment in the list. It cannot be undone.

A long text uses several SMS, and so does one with emojis or some accents. Before you send it, the app shows how many they are, because the carrier charges each one.

## If a message was not sent

Below each message you can see what happened:

| What it says | What it means |
|---|---|
| **Waiting to be sent** or **Sending** | The phone has not finished yet. |
| **Sent** | The network accepted it. Some carriers do not say if it was delivered. |
| **Delivered** | The other phone has it. |
| **Not sent yet. It will be tried again.** | There was a problem that can pass, such as the signal. You do not have to do anything. |
| **Not sent**, with a reason | OpenSMS will not try again. Solve the reason and touch **Send again**. |
| **Could not confirm that it was sent** | It could have arrived. If you send it again, the other person could receive it twice. |

If there is no clear reason, check the credit of your SIM first.

## Use the API

The API lets your own systems send SMS through this phone: a shop, a server or a script. It is off until you turn it on. If you only want an app for your messages, you can skip the rest of this guide.

> **The API does not encrypt what it sends.** Someone else on the same network could read the messages and the API key, and use it to send SMS at your expense. Use it only on a network that you trust, such as the one of your home or your business, and never on a public one. From another place, use a VPN, which encrypts the connection.

1. Connect the phone and your system to the same network.
2. Open **Settings** and turn on **Use the API**.
3. Copy the API key and keep it in a safe place. The phone shows it only once.
4. Open the **API** tab. It has the address for your systems, such as `http://192.168.1.20:8080`.
5. In the same tab, touch **How to use it**. It has examples with the address of your phone, ready to copy.

Reserve that address for the phone in your router, so that it does not change. If your systems connect through a VPN of the phone, turn on **Settings > Connection > Allow VPN connections**.

While the API is on, Android shows a notification. You can turn it off there too.

The person who writes your system needs the [API guide](https://github.com/Open-Layer/OpenSMS/blob/main/docs/api-guide.md), with all the functions. For example, it can schedule messages.

## Decide what your systems can do

In **Settings > Keys and permissions**:

- **Create a key for each system.** If one leaks, or if you stop using a system, you change only that one. **Replace** gives you a new key, and **Revoke** removes it. The previous one stops working at once.
- **Read all your SMS** is off, so the systems only see the messages that were sent through the API. If you turn it on, any system with a key can read your private conversations and the codes of your bank.
- **Send to short and premium numbers** is off, because they can cost much more. The API never sends to emergency numbers.
- **Security log** shows what changed, and which addresses were blocked for using wrong keys.

## Prevent the phone from stopping the API

Many phones stop the apps that you are not using. Open **Settings > Connection > Battery saver**: the app says what to change in your phone and opens the settings of Android.

| Phone | What to change |
|---|---|
| Xiaomi, Redmi, POCO | In the settings of OpenSMS, turn on **Autostart** and choose **No restrictions** in the battery saver. |
| Samsung | In the battery settings, add OpenSMS to the apps that never sleep. |
| Huawei, Honor | In the battery settings, open **App launch**, manage OpenSMS manually and allow it to start and to run in the background. |
| Oppo, realme, OnePlus, vivo | In the battery settings of OpenSMS, allow it to start by itself and to work in the background. |
| Others | In the battery settings, choose not to optimize OpenSMS. |

The names can change with each version of Android.

If you use the phone only for the API, also turn on **Start when the phone turns on**, in **Settings > Connection**, and keep it plugged in. Without that option, the API stays off after a restart until you turn it on.

## Choose how the API sends

In **Settings > SIMs and sending**:

| Option | What it does | Default |
|---|---|---|
| **SIMs that the API uses** | With two SIMs, they take turns. Turn off the one that you want only for you. | All |
| **Pause in bulk sending** | The time between one message and the next, when a request is for several people. A long text waits more. | 10 seconds |
| **Attempts for each message** | How many times the phone tries, if the problem can pass. | 5 |
| **Wait for a SIM** | How long a message waits if no SIM can send. After that, it fails. | 24 hours |

If 3 messages in a row fail with one SIM, OpenSMS stops using it for the API and tells you. It can be the credit: check it, and touch **Use it again**.

## See what your systems sent

The **API** tab shows how many messages are waiting, sent or with errors. Touch a number to see them. Below, in **Activity**:

- **Operations** has each request, with its progress. Open one to cancel what was not sent.
- **Messages** has each person, with the result and the attempts. Open one that failed to send it again.
- **Events and errors** has each change, from the newest to the oldest.

OpenSMS deletes this activity after 30 days. You can change it in **Settings > Keep the activity**. Your conversations are not deleted.

## Connect it with other systems

- **Notices to your systems.** In **Settings > Notices to your systems**, add the address of a system, and the phone tells it what happens to each message that the API sends. It never sends the text. The [API guide](https://github.com/Open-Layer/OpenSMS/blob/main/docs/api-guide.md#receive-events) explains how to receive them.
- **Send from the internet, without a VPN.** With a free Firebase project of your own, your systems can send from any place. Google can read the numbers, the texts and the API key of those requests. The [Firebase guide](https://github.com/Open-Layer/OpenSMS/blob/main/docs/firebase-guide.md) has the steps.

## What depends on you

- **The cost.** Your carrier charges each SMS, also the ones of your systems. OpenSMS has no limit, so an error in your system can spend all your credit.
- **The rules of your carrier.** Many personal plans do not allow automatic sending, and the carrier can block the line. Ask before you send to many people.
- **The permission of the people.** Write only to those who agreed to receive your messages, and stop if they ask you to. The laws of your country can require more.
- **The keys.** Anyone who has one can send SMS at your expense. Never share it in a message, a picture or a public repository.

The [terms and conditions](/terms/) have the details, and the [privacy policy](/privacy/) says which data the app uses.

## More help

[Support](/support/) has the most common problems and how to write to us.
