# GeoSweep review checks

## Site review

The Site review workflow runs web behavior, browser smoke and offline tests,
accessibility scans, and visual comparisons in parallel. The smoke and visual
job summaries link to galleries. Extract the artifact and open `review.html`
offline. The smoke gallery shows desktop and mobile pages. The visual gallery
pairs the base and proposed HUDs, including Layers and Settings. Failures come
first. The separate `site-visual-<sha>` artifact includes the Playwright report,
HUD bounds, screenshots, accessibility tree with coordinates, and failure traces.

Each PR run serves the base commit's site first and the proposed site second
in the same pinned Chromium container. Both use the proposed tests. Changes
to those tests or their fixtures therefore need review alongside any diff.
A manual run records and replays the selected revision for inspection.
Neither path writes to a branch. Baselines are temporary and platform-specific.

For local review, run the following from the repository root with Python,
Node 22, Git, and tar available. Leave port 4173 free. The first two commands
install the dependencies and browser.

```sh
npm --prefix tests/e2e ci
npm --prefix tests/e2e exec -- playwright install chromium
npm --prefix tests/e2e run review
```

The review command uses the current local `origin/main` as its reference.
Append `-- <commit>` to choose another Git revision. It exports the reference
site to a temporary directory and tests the working tree, including uncommitted
edits. The site checks and Node tests run while the browser builds its
reference. Open `verification-reports/review.html` for the combined gallery.

The Dover fixtures supply a plain map style, a local raster and fixed scan
metadata. They exercise MapLibre and the HUD without checking live imagery.
The separate nightly health workflow checks NWS and IEM.

## API contracts

Run these commands from the repository root in a Python environment with
`jsonschema==4.24.0` installed.

```sh
python tools/checks/validate_contracts.py
node --test contracts/consumer.test.mjs
```

With `pact-python==3.2.1` installed, run
`python tools/checks/verify_pact_provider.py --self-test` to exercise the
verifier on loopback. The second pass intentionally returns an invalid
CoverageJSON type. The command succeeds only if Pact detects that mismatch.

The schema check compares PortableConfig v1 with the published schema and
checks the bundled Android catalog against Catalog v2. The consumer tests
round-trip web settings and replay the Pact V4 examples through discovery
and point identify. The client requests JSON with longitude first in CRS84.

The two OpenAPI documents describe the subset expected by the client.
Spectral lints each document. Once a base revision contains a contract,
oasdiff checks for breaking changes against the PR base or previous push.

For runtime checks, dispatch API Contracts with `provider_base_url` set to an
owned test deployment reachable by the runner. The repository contains no
EDR bridge worker or pygeoapi server. The provider must expose a surface
collection with a temperature reading at Dover. Pact verifies both example
interactions and Schemathesis tests the two OpenAPI profiles. Leave the
input empty to run offline contract checks only.
