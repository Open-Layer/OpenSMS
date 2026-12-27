OpenSMS has no accounts, no ads and no analytics, and the project has no server that receives your data. Grupo EFE, S.A. never sees your messages, your contacts or your phone number.

Your data leaves the phone only when you send a message, or when you decide to connect your own systems.

From version 1.1, OpenSMS also has MMS, groups, blocked numbers, a diagnostic file, and webhooks for the messages that arrive. Version 1.0 does not have them.

## What OpenSMS uses

| Data | What for |
|---|---|
| Your messages: SMS and MMS, with their photos and other files | To receive, show, search and send them, because OpenSMS is your messaging app. |
| Your contacts | To show names instead of numbers, and to choose who to write to. It is optional. |
| The SIM cards: their name, carrier, number and status | To choose which one sends each message, and to know if it can send. |
| Notifications | To tell you that a message arrived, that the API is on, or that it stopped using a SIM. It is optional. |
| The numbers that you block | So that their messages and their calls do not arrive. It is the list of Android. |
| The network | For the MMS, which go through your carrier. Also for the API, its webhooks and Firebase, if you turn them on. |

OpenSMS does not use your location, your camera or your microphone. It only opens the files that you choose: the ones that you send in a message, and the one of Firebase. Before it sends a photo, it removes the place and the other data that the camera wrote in it.

## What stays on the phone

| Data | For how long |
|---|---|
| Your messages, in the message store of Android | Until you delete them. They stay there if you change to another app or uninstall OpenSMS. |
| What your systems sent through the API: the numbers, the text, the result, and the address of each system | 30 days. You can choose from 1 to 365. |
| The files of an MMS that your systems sent through the API | Until the phone sends it. Then they are in the message. |
| The result of the messages that you write on the phone, without the number or the text | The same. |
| The security log: changes in the API and its keys, and blocked addresses | The same. |
| The log of the notices that your systems received, without numbers or texts | 7 days, or fewer if you choose a shorter time. |
| What you set up: the API keys, the webhooks and the Firebase project | Until you delete it. OpenSMS keeps the record of a revoked key for the same time as the activity. |
| The numbers that you block, in the list of Android | Until you unblock them. They stay there if you change to another app or uninstall OpenSMS. |
| The last SIM card of each slot: its name, carrier, number and status | Until you uninstall OpenSMS. |

What has not finished yet stays until it finishes. If you delete a message, OpenSMS also deletes its number from the data of the API. A request can have many messages with the same text, so OpenSMS deletes the text when you delete all of them.

OpenSMS keeps this data in its private storage, which Android encrypts. It does not keep the API keys: only a hash, their last 4 characters, their name, and when they were created and last used. It encrypts the secrets of the webhooks with a key that Android protects. The backups of Android do not include any of it. Uninstalling the app deletes it.

Other apps that you allow to read your SMS can also read the messages of the message store.

## When your data leaves the phone

**When you send a message.** Your carrier and the carrier of the other person receive the number, the text and the files. In a group, each person sees the numbers of the others. SMS and MMS are not end-to-end encrypted.

**If you turn on the API.** It is off by default. The systems that have a key can send messages, read the ones that were sent through the API, and see the name, the carrier and the status of the SIMs, but not their number. They can read all the messages of the phone, with their photos and other files, only if you also allow it, with another option.

The API works in your local network and does not encrypt what it sends. Someone else on the same network could read it. Use it only on a network that you trust, or through a VPN.

**If you turn on Firebase.** It is off by default. Your systems can send the requests through the internet, with a Firebase project of your own. Google takes them to the phone, and can read the phone numbers, the texts and the API key. It also receives an identifier of this installation of the app. When you turn it off, the phone stops receiving them, but that identifier can stay in your project.

**If you add a webhook.** OpenSMS sends to that address the phone number and the status of the messages of the API, and the reference that your system wrote, without the text.

**If you also turn on "Messages that arrive" in a webhook.** It is off by default, and the phone asks you before. OpenSMS sends to that address each SMS and MMS that arrives while the API is on: the number of the sender, the text, the date, the SIM, and the name, the type and the size of its files. This includes private messages and verification codes. It does not send the files, the messages of the groups or the ones that you already had.

**If you share the diagnostic file.** You create it by hand and read it before. It has technical data, such as the version and the settings. It does not have messages, phone numbers, names, keys or addresses.

You choose those systems and those addresses. What they do with the data depends on who manages them.

We do not sell your data or share it with anyone.

## What you can do

- Remove the permission of the contacts or of the notifications, in the settings of Android.
- Turn off the API or Firebase, revoke the keys, and delete the webhooks.
- Choose for how many days OpenSMS keeps the activity of the API.
- Delete messages and conversations.
- Block and unblock numbers.
- Choose another messaging app, or uninstall OpenSMS.

We do not have a copy of your data, so there is nothing to ask us to delete.

## This website

It does not use cookies, analytics or forms. Cloudflare, which manages its address, and GitHub, which hosts it, can receive the IP address of each visitor, as happens with any website. GitHub [keeps it for security](https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages). We do not receive it.

## Changes

If this policy changes, we will publish the new version here, with its date. The code of the project keeps all the previous ones.
