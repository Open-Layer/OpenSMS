# Releases and the signing key

How to create the key of OpenSMS, keep it, and sign a version with it. The decisions are in [ADR 0013](adr/0013-distribution-and-signing.md) and [ADR 0031](adr/0031-signing-in-ci.md).

Android only installs an update if it has the same key as the app that is on the phone:

- **If the key is lost,** nobody can update the app outside Google Play. Each person has to remove it and install it again.
- **If somebody else gets it,** they can make an app that Android accepts as an update of OpenSMS.

Only a maintainer creates and keeps the key. Never put the file or its password in the repository, an issue, a message or a conversation with an AI assistant.

## Create the key

Only once, on the computer of a maintainer. It needs Java 17 and the [command line of GitHub](https://cli.github.com), with the account of a maintainer.

1. Create a password of 20 characters or more in a password manager, only with letters without accents and numbers.
2. Create the key. It asks for the password twice and does not show it. The key lasts 30 years.

   ```bash
   mkdir -m 700 ~/OpenSMS-key
   ```

   ```bash
   keytool -genkeypair -storetype PKCS12 -keystore ~/OpenSMS-key/opensms.p12 -alias opensms -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=OpenSMS, O=Grupo EFE\, S.A."
   ```

3. Save its certificate, which is public. The fingerprint of the key comes from it.

   ```bash
   keytool -exportcert -keystore ~/OpenSMS-key/opensms.p12 -alias opensms -file ~/OpenSMS-key/opensms.crt
   ```

4. Copy the folder `OpenSMS-key` to two USB drives, and keep them in different places of the organization. The password stays in the password manager, and never next to the key.
5. Check each copy, with the name of the drive instead of `USB`. It asks for the password, and the fingerprint has to be the same in all of them.

   ```bash
   keytool -list -keystore /Volumes/USB/OpenSMS-key/opensms.p12
   ```

## Configure GitHub

Only once, and in this order. The approval has to exist before the key arrives.

1. Create the environment `release`. The team `maintainers` has to approve each use.

   ```bash
   echo "{\"reviewers\":[{\"type\":\"Team\",\"id\":$(gh api orgs/Open-Layer/teams/maintainers -q .id)}],\"deployment_branch_policy\":{\"protected_branches\":false,\"custom_branch_policies\":true}}" | gh api -X PUT repos/Open-Layer/OpenSMS/environments/release --input - --silent
   ```

2. Allow only the branch `main`.

   ```bash
   gh api -X POST repos/Open-Layer/OpenSMS/environments/release/deployment-branch-policies -f name=main -f type=branch --silent
   ```

3. Send the key. GitHub encrypts it, and nobody can read it again there.

   ```bash
   base64 < ~/OpenSMS-key/opensms.p12 | gh secret set SIGNING_KEYSTORE_BASE64 --env release -R Open-Layer/OpenSMS
   ```

4. Send the password. The command asks for it and does not show it.

   ```bash
   gh secret set SIGNING_KEYSTORE_PASSWORD --env release -R Open-Layer/OpenSMS
   ```

5. Save the fingerprint, which is public. With it, CI rejects any other key.

   ```bash
   gh variable set SIGNING_CERTIFICATE_SHA256 --env release -R Open-Layer/OpenSMS --body "$(shasum -a 256 ~/OpenSMS-key/opensms.crt | cut -c1-64)"
   ```

When the two copies are checked and CI has signed a version, delete the folder `OpenSMS-key` of the computer.

## Make a signed version

1. In a pull request, change `versionName` in `apps/mobile/app/build.gradle.kts` with [SemVer](https://semver.org), add 1 to `versionCode`, and move the changes of `CHANGELOG.md` to the new version. Google Play does not accept the same `versionCode` twice.
2. When it is in `main`, start the workflow. This does not publish anything.

   ```bash
   gh workflow run release.yml -R Open-Layer/OpenSMS
   ```

3. Wait for the first job, which runs all the checks. Then open the run in the [Actions tab](https://github.com/Open-Layer/OpenSMS/actions/workflows/release.yml), choose **Review deployments** and approve it. Check first that the commit is the one that you want.
4. Download `opensms-signed` from the same page. It has the APK, the bundle and `SHA256SUMS`. GitHub deletes them after 30 days, and until then anyone who can read the repository can download them.

A maintainer decides when to publish. The bundle (`.aab`) is for Google Play. The APK and `SHA256SUMS` are for the release of GitHub, with the tag `v` and the version.

## Give the key to Google Play

Google signs what it delivers, and creates its own key for each new app. With that key, a person could not change between Google Play and the APK of GitHub without removing the app.

Before the first version in the open test or in production:

1. In Play Console, open **Protected with Play > Play Store distribution > Go to Play app signing** and choose **Change key**.
2. Choose to provide a copy of the key from a Java keystore, and follow the steps of Google with `opensms.p12`. Its tool encrypts the key on the computer. Never send the file without that tool.
3. Check that the SHA-256 fingerprint of the app signing key is the one of OpenSMS.
4. In **Android developer verification > Package names**, check that `app.opensms` is registered with the same fingerprint. Some countries already require it for some stores, and Google will extend it from 2027.

These steps come from the documentation of Google, read on 2026-12-24: [app signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en) and [developer verification](https://developer.android.com/developer-verification). Nobody has tried them yet with OpenSMS. Google now offers signatures that resist quantum computers with its own keys, and does not say if they work with the key of the developer. Read what the form says before you change it.

## If something goes wrong

| Problem | What to do |
|---|---|
| CI says that it is not the key of OpenSMS | The secret and the fingerprint are of different keys. Send again the key of the copies. Do not change the fingerprint so that it passes. |
| CI says that the password was incorrect | Repeat the step 4 of [Configure GitHub](#configure-github). |
| The computer or a drive is lost | Make another copy from the one that is left. If somebody could also have the password, the key is not safe. |
| Somebody else could have the key | Delete the two secrets of the environment, do not publish more versions, and decide the change of key in an ADR. Google Play can change it, and `apksigner rotate` does it for the APK. |

`apps/mobile/scripts/test-sign-release.sh` tests the signature with a key that only exists during the test. It needs `ANDROID_HOME`, and `./gradlew assembleRelease bundleRelease` before it.
