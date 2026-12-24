# Google Play

The texts and images of the page of OpenSMS in Google Play go in this folder. The app is not in Google Play yet: [#45](https://github.com/Open-Layer/OpenSMS-legacy/issues/45) says what the first submission needs, and [ADR 0013](../adr/0013-distribution-and-signing.md) has the decisions.

## Addresses

| Field | English | Spanish |
|---|---|---|
| Website | `https://opensms.app` | `https://opensms.app/es/` |
| Privacy policy | `https://opensms.app/privacy` | `https://opensms.app/es/privacy` |
| Support | `https://opensms.app/support` | `https://opensms.app/es/support` |

The website must be online before the app goes to review.

## Images

| File | Size | Field in Google Play |
|---|---|---|
| `icon.png` | 512 x 512 | App icon |
| `en/feature-graphic.png`, `es/feature-graphic.png` | 1024 x 500 | Feature graphic |
| `en/1-messages.png` to `en/6-settings.png`, and the same in `es/` | 1080 x 1920 | Phone screenshots, in that order |

Google has [rules for these images](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en): no transparency, except in the icon, and no words such as "free", "new" or "best".

To create them again, you need Google Chrome and the packages of the website (`npm ci` in `apps/website`):

1. Open an emulator, never a real phone, and install a debug build with `-Popensms.realTransport=true`. Without it, the conversation says that it is a test version.
2. Set the size of the screen with `adb shell wm size 1080x1887`, and use the navigation by gestures.
3. Take each screen with invented data, in the two languages. Save them in a folder with the names of the table, in `en/` and `es/`.
4. Run this from the root of the repository. It cuts the status bar and adds the titles, which are in `source/render.mjs`:

```bash
node docs/play-store/source/render.mjs path/to/the/folder
```

## Rules

- Only write about what the submitted version does.
- The screenshots only have invented names, texts and `555-01xx` numbers.
- Say that the project is not related to the other one with the same name, as [ADR 0001](../adr/0001-product-scope-v1.md) asks.
- The logo and its colors are in [brand](../brand/README.md).
- Never add keys, passwords or data of the developer account.
