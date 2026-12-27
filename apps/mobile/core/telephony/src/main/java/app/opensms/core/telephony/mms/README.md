# MMS format

Android sends and downloads MMS for an app, but the app has to write and read the messages itself. This folder has the code that does it.

It comes from the Android Open Source Project, as [ADR 0011](../../../../../../../../../../../../docs/adr/0011-default-sms-role-and-mms.md) decided. It is not code of OpenSMS, so it is in Java and keeps its style.

| | |
|---|---|
| Repository | `https://android.googlesource.com/platform/frameworks/base` |
| Folder | `telephony/common/com/google/android/mms` |
| Version | Tag `android-16.0.0_r1`, commit `99b01a65cc4c104933788b3143285ab6bae65827` |
| License | Apache-2.0. Each file keeps its header, with the copyright of Esmertec AG and of the Android Open Source Project |
| Files | The 3 of the folder and 21 of the 22 of `pdu` |

## What changed

`scripts/import-mms-format.sh`, in `apps/mobile`, downloads the files and makes all the changes. Nobody edits these files by hand.

- **Another package.** `com.google.android.mms` is now `app.opensms.core.telephony.mms`. Android has its own copy with the original name, and an app that used that name would get the copy of the phone, which the apps cannot use.
- **No annotations of the platform.** `@UnsupportedAppUsage` and its imports only exist inside Android.
- **One log line.** `PduParser` wrote bytes of a message to the log when it did not know the charset of a part. It now writes a fixed text, because OpenSMS never logs content of a message.
- **Three checks of sizes.** `PduParser` reserved memory with the sizes that the message says. A malformed message of a few bytes could ask for 2 GB and stop the app. It now refuses a size that is longer than the rest of the message.
- **A notice in each file,** after the license, which says that OpenSMS changed it.
- **Whitespace** that the checks of this repository refuse: at the end of a line, tabs in the indentation and an empty line at the end of a file. It was in 3 files, and the code is the same.

## What is not here

- `PduPersister.java`, which stores the messages in the message store. It needs the files of the folder `util` and the DRM of the platform, which nobody checked. OpenSMS will store the messages with its own code.
- The folder `util`.

## Rules

- The rest of OpenSMS uses this code only through `MmsFormat`. This code fails with an error on some messages that are not well formed, and `MmsFormat` never does.
- The other logs that write values of a message are behind `LOCAL_LOGV`, which is `false`. A test checks it. Do not turn it on.
- The tests are in `MmsFormatTest`. Their messages only have invented numbers and addresses, and some are damaged on purpose.
- The tests run without the `assert` of Java, because Android never runs them.
- To move to another version of Android, change the tag in the script, run it, and check the license of every file again.
- Do not add code from other MMS apps. See [ADR 0002](../../../../../../../../../../../../docs/adr/0002-license-and-reference-policy.md).
