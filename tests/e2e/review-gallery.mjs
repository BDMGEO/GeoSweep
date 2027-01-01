import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const output = fileURLToPath(new URL('../../verification-reports/', import.meta.url));
const escape = value => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');

// One offline file per job. No scripts, external requests or trace viewer required.
export default class ReviewGallery {
  cards = [];

  onTestEnd(test, result) {
    const images = [];
    for (const item of result.attachments) {
      if (item.contentType !== 'image/png') continue;
      const label = item.name === 'baseline' ? 'Reference' : item.name === 'preview' ? 'Proposed'
        : item.name.endsWith('-diff.png') ? 'Difference' : null;
      if (!label) continue;
      const bytes = item.body ?? readFileSync(item.path);
      images.push(`<figure><figcaption>${label}</figcaption>
        <img alt="${label}" src="data:image/png;base64,${bytes.toString('base64')}"></figure>`);
    }
    if (!images.length) return;
    this.cards.push({ title: test.title, status: result.status, images });
  }

  onEnd() {
    if (!this.cards.length) return;
    this.cards.sort((a, b) => Number(a.status === 'passed') - Number(b.status === 'passed')
      || a.title.localeCompare(b.title));
    const cards = this.cards.map(({ title, status, images }) =>
      `<section><h2>${escape(title)} <small class="${status}">${status}</small></h2>
      <div>${images.join('')}</div></section>`).join('');
    mkdirSync(output, { recursive: true });
    writeFileSync(path.join(output, 'review.html'), `<!doctype html><html lang="en">
      <meta charset="utf-8"><meta name="viewport" content="width=device-width">
      <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
      <title>GeoSweep site review</title><style>
      body{margin:3vw auto;padding:0 3vw;max-width:1600px;background:#090f1a;color:#f8fafc;font:16px system-ui}
      h2{font-size:1.1rem}small{color:#fbbf24;margin-left:1em}.passed{color:#34d399}
      section{border-top:1px solid #475569;padding:1rem 0}div{display:flex;gap:1rem;flex-wrap:wrap}
      figure{flex:1 1 300px;margin:0}figcaption{margin-bottom:.5rem;color:#cbd5e1}
      img{display:block;max-width:100%;border:1px solid #475569}
      </style><h1>GeoSweep site review</h1>${cards}</html>`);
  }
}
