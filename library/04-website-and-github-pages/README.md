# GeoSweep Static Website (`geosweep.app`)

Ready-to-deploy GitHub Pages repository for **GeoSweep** — Real-Time Earth Observation for Android, Home-Screen Widgets, and Android Auto.

## What's Included
- `index.html`, `privacy.html`, `terms.html`, `404.html`, `styles.css` — Instrument-grade static site using relative `./` paths so it works identically on both `https://<username>.github.io/<repo>/` and `https://geosweep.app/`.
- `.nojekyll` — Disables Jekyll so `.well-known/assetlinks.json` is served cleanly with `200 OK`.
- `.well-known/assetlinks.json` — Android App Links verification template (replace the two placeholder SHA-256 fingerprints before Play launch).
- `.github/workflows/deploy-pages.yml` — Automated GitHub Actions deployment workflow on push to `main`.
- `og-image-1200x630.png`, `favicon.ico`, `favicon-32x32.png`, `apple-touch-icon-180x180.png`, `icon-192x192.png`, `icon-512x512.png`, `site.webmanifest`, `robots.txt`, `sitemap.xml` — Complete SEO, Open Graph, and PWA asset set built from the approved GeoSweep Supercell v2 emblem.
- `CNAME.example` — Rename to `CNAME` once your `geosweep.app` DNS records are configured.

## Deploy to GitHub Pages (2 Minutes)
1. Create a public GitHub repository (e.g., `geosweep-site`) and push the contents of this folder to `main`.
2. In GitHub, open **Settings → Pages**:
   - Under **Build and deployment → Source**, select **GitHub Actions** (uses `.github/workflows/deploy-pages.yml`) — or choose **Deploy from a branch** (`main` / `/ (root)`).
3. Your preview site will go live immediately at `https://<your-username>.github.io/geosweep-site/`.

## Attaching Your Custom Domain (`geosweep.app`)
1. At your domain registrar, add GitHub Pages' four apex `A` records:
   - `185.199.108.153`
   - `185.199.109.153`
   - `185.199.110.153`
   - `185.199.111.153`
   *(Optional: add a `CNAME` record for `www` pointing to `<your-username>.github.io`.)*
2. Rename `CNAME.example` to `CNAME` and push to `main` (or enter `geosweep.app` in **Settings → Pages → Custom domain**).
3. Once DNS verifies, check **Enforce HTTPS** (required for `.app` HSTS compliance).
4. Update `.well-known/assetlinks.json` with your Play App Signing and local `release.jks` SHA-256 certificate fingerprints.
