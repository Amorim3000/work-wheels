// Builds docs/TQS26-Product-Specification-v1.pdf from the editable sources:
//   doc/content/requirements/product-specification.md  and  diagrams/*.mmd
// Usage: cd doc/tools && npm install && node build-spec-pdf.mjs
// Needs a Chromium: set CHROME_PATH, or run `npx playwright-core install chromium` once.
import { chromium } from 'playwright-core';
import MarkdownIt from 'markdown-it';
import { readFileSync, writeFileSync, readdirSync, unlinkSync, mkdirSync, globSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { homedir } from 'node:os';

const here = dirname(fileURLToPath(import.meta.url));
const req = resolve(here, '../content/requirements');
const out = resolve(here, '../../docs/TQS26-Product-Specification-v1.pdf');
const exe = process.env.CHROME_PATH || globSync(`${homedir()}/.cache/ms-playwright/chromium-*/chrome-linux*/chrome`)[0];
if (!exe) throw new Error('No Chromium found: set CHROME_PATH');

const browser = await chromium.launch({ executablePath: exe });

// 1. Mermaid sources -> SVG (committed next to the sources so MkDocs can show them)
const mermaidJs = readFileSync(join(here, 'node_modules/mermaid/dist/mermaid.min.js'), 'utf8');
const dpage = await browser.newPage();
await dpage.setContent('<html><body></body></html>');
await dpage.addScriptTag({ content: mermaidJs });
await dpage.evaluate(() => mermaid.initialize({ startOnLoad: false, theme: 'neutral', securityLevel: 'strict' }));
for (const f of readdirSync(join(req, 'diagrams')).filter((n) => n.endsWith('.mmd'))) {
  const src = readFileSync(join(req, 'diagrams', f), 'utf8');
  const svg = await dpage.evaluate(async ([id, code]) => (await mermaid.render(id, code)).svg, ['d' + f.replace(/\W/g, ''), src]);
  writeFileSync(join(req, 'diagrams', f.replace(/\.mmd$/, '.svg')), svg);
}
await dpage.close();

// 2. Markdown -> HTML with a table of contents
const md = new MarkdownIt({ html: false, typographer: false });
let source = readFileSync(join(req, 'product-specification.md'), 'utf8');
source = source.replace(/\]\(\.\.\/architecture\/architecture\.png\)/, '](../architecture/architecture.svg)');
const tokens = md.parse(source, {});
// relative .md links do not work inside a PDF: point them at the repository on GitHub
const repoRoot = 'https://github.com/Amorim3000/work-wheels/blob/main/';
const base = ['doc', 'content', 'requirements'];
for (const t of tokens) for (const c of t.children ?? []) {
  if (c.type !== 'link_open') continue;
  const href = c.attrGet('href');
  if (!href || /^(https?:|#)/.test(href)) continue;
  const parts = [...base];
  for (const seg of href.split('/')) { if (seg === '..') parts.pop(); else if (seg !== '.') parts.push(seg); }
  c.attrSet('href', repoRoot + parts.join('/'));
}
const toc = [];
tokens.forEach((t, i) => {
  if (t.type === 'heading_open' && (t.tag === 'h1' || t.tag === 'h2') && i > 0) {
    const text = tokens[i + 1].content;
    const id = 'h' + toc.length;
    t.attrSet('id', id);
    toc.push({ level: t.tag, text, id });
  }
});
let body = md.renderer.render(tokens, md.options, {});
// wide diagrams on landscape pages
body = body.replace(/<p>(<img src="[^"]*(architecture\.svg)"[^>]*>)<\/p>/g, '<div class="wide">$1</div>');
const tocHtml = '<nav><h1 class="toc-title">Contents</h1>' + toc.map((e) => `<div class="${e.level}"><a href="#${e.id}">${e.text.replace(/</g, '&lt;')}</a></div>`).join('') + '</nav>';
const firstH1End = body.indexOf('<h1 id="h0"');
const html = `<!doctype html><html lang="en"><head><meta charset="utf-8"><title>Work Wheels product specification v1</title><style>
@page { size: A4; margin: 18mm 16mm 18mm 16mm; }
@page wide { size: A4 landscape; margin: 12mm; }
body { font: 9.5pt/1.4 "Liberation Sans", Arial, sans-serif; color: #111; }
h1 { font-size: 17pt; margin: 18pt 0 6pt; break-before: page; }
h1:first-of-type { break-before: auto; font-size: 22pt; }
h2 { font-size: 12.5pt; margin: 14pt 0 4pt; } h3 { font-size: 10.5pt; }
table { border-collapse: collapse; width: 100%; margin: 6pt 0 10pt; font-size: 8pt; break-inside: auto; }
tr { break-inside: avoid; } th, td { border: 0.5pt solid #888; padding: 2.5pt 4pt; vertical-align: top; text-align: left; }
th { background: #e8e8e8; } code { font-size: 8pt; background: #f1f1f1; padding: 0 2pt; }
img { max-width: 100%; max-height: 200mm; display: block; margin: 8pt auto; }
.wide { page: wide; break-before: page; break-after: page; } .wide img { max-height: 180mm; max-width: 272mm; }
nav { break-after: page; } nav .h1 { font-weight: bold; margin-top: 5pt; } nav .h2 { margin-left: 14pt; font-size: 8.5pt; line-height: 1.25; } nav .h1 { margin-top: 3pt; } nav a { color: #111; text-decoration: none; }
.toc-title { break-before: auto; } a { color: #1a4f9c; }
</style></head><body>${body.slice(0, firstH1End)}${tocHtml}${body.slice(firstH1End)}</body></html>`;
const tmp = join(req, '.spec-build.html');
writeFileSync(tmp, html);

// 3. HTML -> PDF
mkdirSync(dirname(out), { recursive: true });
const page = await browser.newPage();
await page.goto('file://' + tmp, { waitUntil: 'load' });
await page.pdf({
  path: out, preferCSSPageSize: true, printBackground: true, displayHeaderFooter: true,
  headerTemplate: '<div></div>',
  footerTemplate: '<div style="font:7pt Arial;width:100%;text-align:center;color:#555">Work Wheels product specification v1 (draft for review, 2026-11-19) · page <span class="pageNumber"></span> of <span class="totalPages"></span></div>',
});
await browser.close();
unlinkSync(tmp);
console.log('wrote', out);
