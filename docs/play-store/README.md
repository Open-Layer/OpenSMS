# Google Play

The texts and images of the page of OpenSMS in Google Play go in this folder. The app is not in Google Play yet: the [declarations](declarations.md) say what the first submission needs and what to answer, and [ADR 0013](../adr/0013-distribution-and-signing.md) has the decisions.

## Addresses

| Field | English | Spanish |
|---|---|---|
| Website | `https://opensms.app` | `https://opensms.app/es/` |
| Privacy policy | `https://opensms.app/privacy` | `https://opensms.app/es/privacy` |
| Support | `https://opensms.app/support` | `https://opensms.app/es/support` |

The website must be online before the app goes to review.

## Texts

| File, in `en/` and `es/` | Field in Google Play | Limit |
|---|---|---|
| `title.txt` | App name | 30 characters |
| `short-description.txt` | Short description | 80 |
| `full-description.txt` | Full description | 4,000 |

Copy them as they are. Google Play does not read Markdown, so each paragraph is in one line. It has [rules for these texts](https://support.google.com/googleplay/android-developer/answer/9898842?hl=en): no emojis, lists of keywords, prices or comparisons with other apps.

The description has to say that OpenSMS is the default messaging app and what the API does, because Google compares it with the declarations.

## Images

| File | Size | Field in Google Play |
|---|---|---|
| `icon.png` | 512 x 512 | App icon |
| `en/feature-graphic.png`, `es/feature-graphic.png` | 1024 x 500 | Feature graphic |
| `en/1-messages.png` to `en/6-settings.png`, and the same in `es/` | 1080 x 1920 | Phone screenshots, in that order |

Google has [rules for these images](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en): no transparency, except in the icon, and no words such as "free", "new" or "best".

The videos for the reviewers of Google are in `videos/`. The [declarations](declarations.md#videos) say what they show.

To create the images again, you need Google Chrome and the packages of the website (`npm ci` in `apps/website`):

1. Open an emulator, never a real phone, and install a debug build with `-Popensms.realTransport=true`. Without it, the conversation says that it is a test version.
2. Set the size of the screen with `adb shell wm size 1080x1887`, and use the navigation by gestures.
3. Take each screen with invented data, in the two languages. Save them in a folder with the names of the table, in `en/` and `es/`.
4. Run this from the root of the repository. It cuts the status bar and adds the titles, which are in `source/render.mjs`:

```bash
node docs/play-store/source/render.mjs path/to/the/folder
```

## Rules

- Only write about what the submitted version does. If a function changes, change the texts and the declarations too.
- The screenshots only have invented names, texts and `555-01xx` numbers.
- Say that the project is not related to the other one with the same name, as [ADR 0001](../adr/0001-product-scope-v1.md) asks.
- The logo and its colors are in [brand](../brand/README.md).
- Never add keys, passwords or data of the developer account.
