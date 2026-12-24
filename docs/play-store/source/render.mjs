// Creates the images for Google Play. See ../README.md.
// Use: node docs/play-store/source/render.mjs <folder with the captures>
import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { createRequire } from 'node:module';
import { tmpdir } from 'node:os';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, '..');
const captures = process.argv[2] && resolve(process.argv[2]);
// The website already has it, so this folder does not need its own packages.
const sharp = createRequire(join(here, '../../../apps/website/package.json'))('sharp');
const chrome = process.env.CHROME ?? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome';

const texts = {
  en: {
    feature: 'The messaging app your own systems can use too',
    message: 'Hi Julia, your order 1024 is ready. We are open until 6 pm.',
    captures: {
      '1-messages': 'All your SMS, easy to find',
      '2-conversation': 'Answer here, or from the notification',
      '3-new-message': 'Write to one person, or to several',
      '4-api': 'Turn on the API, and your systems can send SMS',
      '5-operation': 'See what happens to each message',
      '6-settings': 'You control how it works',
    },
  },
  es: {
    feature: 'La app de mensajes que también usan tus sistemas',
    message: 'Hola, Julia. Tu pedido 1024 ya está listo. Te esperamos hasta las 6.',
    captures: {
      '1-messages': 'Todos tus SMS, fáciles de encontrar',
      '2-conversation': 'Responde aquí, o desde la notificación',
      '3-new-message': 'Escribe a una persona, o a varias',
      '4-api': 'Activa la API, y tus sistemas podrán enviar SMS',
      '5-operation': 'Mira qué pasa con cada mensaje',
      '6-settings': 'Tú controlas cómo funciona',
    },
  },
};

const work = mkdtempSync(join(tmpdir(), 'opensms-play-'));

async function render(parameters, width, height, output) {
  const address = `${pathToFileURL(join(here, 'image.html'))}?${new URLSearchParams(parameters)}`;
  const raw = join(work, 'image.png');
  execFileSync(chrome, [
    '--headless',
    '--no-first-run',
    '--disable-gpu',
    `--user-data-dir=${join(work, 'profile')}`,
    '--allow-file-access-from-files',
    '--hide-scrollbars',
    '--force-device-scale-factor=1',
    '--virtual-time-budget=3000',
    `--window-size=${width},${height}`,
    `--screenshot=${raw}`,
    address,
  ], { stdio: 'ignore' });
  // Google Play does not accept transparency in these images.
  await sharp(raw).removeAlpha().png({ compressionLevel: 9 }).toFile(output);
}

try {
  // The part of the icon that Android shows. Google Play rounds its corners.
  const icon = join(here, '../../brand/icon.svg');
  await sharp(icon, { density: 768 }).extract({ left: 192, top: 192, width: 768, height: 768 })
    .resize(512, 512).ensureAlpha().png({ compressionLevel: 9 }).toFile(join(target, 'icon.png'));

  for (const [language, text] of Object.entries(texts)) {
    const folder = join(target, language);
    mkdirSync(folder, { recursive: true });
    await render({ kind: 'feature', text: text.feature, message: text.message }, 1024, 500, join(folder, 'feature-graphic.png'));
    if (!captures) continue;
    for (const [name, title] of Object.entries(text.captures)) {
      const capture = pathToFileURL(join(captures, language, `${name}.png`)).href;
      await render({ kind: 'capture', text: title, capture }, 1080, 1920, join(folder, `${name}.png`));
    }
  }
} finally {
  rmSync(work, { recursive: true, force: true });
}
