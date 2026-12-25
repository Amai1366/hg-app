import { build } from 'esbuild';
import { copyFile, mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
const here = path.dirname(fileURLToPath(import.meta.url));
const out = path.resolve(here, '../../app/src/main/assets/kurocat-pet');
await mkdir(out, { recursive: true });
await build({
  absWorkingDir: here,
  entryPoints: ['src/main.ts'],
  outfile: path.join(out, 'pet.js'),
  bundle: true, format: 'iife', platform: 'browser', target: 'chrome90',
  minify: true, legalComments: 'inline', sourcemap: false,
  banner: { js: '/*! KuroCat visual engine, Copyright (c) 2026 KuroCat Contributors (MIT); Three.js Authors (MIT); HUE adaptations GPL-3.0-only. License texts alongside source. */' },
});
await copyFile(path.join(here,'index.html'), path.join(out,'index.html'));
for (const license of ["KuroCat-LICENSE.txt","Three.js-LICENSE.txt"]) await copyFile(path.join(here,license),path.join(out,license));
