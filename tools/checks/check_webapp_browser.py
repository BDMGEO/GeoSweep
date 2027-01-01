"""Optional Playwright smoke test against local files, without external requests."""

import argparse
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import mimetypes
from pathlib import Path
import threading
from urllib.parse import urlsplit

from playwright.sync_api import Page, Route, sync_playwright

SITE = Path(__file__).resolve().parents[2] / "site"
CORS = {"Access-Control-Allow-Origin": "*"}


class LocalSite(SimpleHTTPRequestHandler):
    """Local HTTP handler for the intercepted Playwright smoke test."""

    def log_message(self, *_args: object) -> None:
        """Suppress request logging from the local test server.

        Parameters
        ----------
        *_args : object
            Standard HTTP server logging arguments.
        """
        pass


def serve(route: Route) -> None:
    """Allow only local site files and deterministic map and weather fixtures.

    Parameters
    ----------
    route : Route
        Playwright route that describes the requested URL.
    """
    url = urlsplit(route.request.url)
    if url.hostname == "127.0.0.1":
        return route.continue_()
    if url.hostname == "geosweep.app":
        path = (SITE / url.path.lstrip("/")).resolve()
        if path.is_dir():
            path /= "index.html"
        if not path.is_relative_to(SITE) or not path.is_file():
            return route.abort()
        kind = mimetypes.guess_type(path.name)[0] or "application/octet-stream"
        if path.suffix in {".mjs", ".js"}:
            kind = "text/javascript"
        return route.fulfill(path=path, content_type=kind)
    if url.hostname == "static.cloudflareinsights.com":
        return route.fulfill(body="", content_type="text/javascript", headers=CORS)
    if url.hostname == "tiles.openfreemap.org":
        return route.fulfill(
            json={
                "version": 8,
                "sources": {},
                "layers": [
                    {"id": "base", "type": "background", "paint": {"background-color": "#14263a"}}
                ],
            },
            headers=CORS,
        )
    if url.hostname in {"mesonet.agron.iastate.edu", "iem.weather.im"}:
        if url.path.endswith(".json"):
            return route.fulfill(
                json={
                    "meta": {"site": "USCOMP", "product": "N0Q", "valid": "2026-01-01T12:00:00Z"}
                },
                headers=CORS,
            )
        return route.fulfill(path=SITE / "favicon-32x32.png", headers=CORS)
    if url.hostname == "weather.example.org":
        if url.path == "/collections":
            return route.fulfill(
                json={"collections": [{"id": "temp", "title": "Temperature"}]}, headers=CORS
            )
        if url.path == "/collections/temp/position":
            return route.fulfill(
                json={
                    "type": "Coverage",
                    "parameters": {"temp": {"unit": {"symbol": "degC"}}},
                    "ranges": {"temp": {"values": [10]}},
                },
                headers=CORS,
            )
    return route.abort()


def check(page: Page, port: int) -> None:
    """Run the browser smoke assertions and fail with collected page errors.

    Parameters
    ----------
    page : Page
        Playwright page used for the smoke test.
    port : int
        Local HTTP server port.

    Raises
    ------
    AssertionError
        A rendered page or control does not match the smoke-test contract.
    """
    errors: list[str] = []
    sent: list[str] = []
    page.on("pageerror", lambda error: errors.append(str(error)))
    page.on(
        "request", lambda request: sent.append(request.url) if "/position?" in request.url else None
    )
    page.route("**/*", serve)
    page.set_default_timeout(12000)
    page.goto("https://geosweep.app/open/?lat=40.2&lon=-105.1&zoom=11&preset=iem-nexrad-n0q")
    href = page.get_attribute("#web-map", "href")
    if href != "../app/?lat=40.20000&lon=-105.10000&zoom=11.0&preset=iem-nexrad-n0q":
        raise AssertionError(f"unexpected web-map href: {href!r}")
    # WebKit workers require a real local origin when the page is route-intercepted.
    page.goto(f"http://127.0.0.1:{port}/app/?" + urlsplit(href).query)
    page.wait_for_selector("#settings:enabled")
    coords = page.text_content("#coords")
    if coords is None or "40.200" not in coords:
        raise AssertionError(f"unexpected coordinates: {coords!r}")
    page.wait_for_selector('#frame-time:text-is("Latest")', state="attached", timeout=20000)
    page.wait_for_selector('#status[data-state="stale"]')
    status_box = page.locator("#status").bounding_box()
    if status_box is None or status_box["height"] < 48:
        raise AssertionError(f"status control is not at least 48px tall: {status_box!r}")
    page.click("#status")
    page.wait_for_selector("#diagnostic-sheet[open]")
    page.keyboard.press("Escape")
    page.click("#play")
    page.wait_for_selector('#status[data-state="history"]')
    page.click("#play")
    status_text = page.inner_text("#status")
    if "PAUSED" not in status_text:
        raise AssertionError(f"unexpected status text: {status_text!r}")
    page.locator("#scrub").press("End")
    page.wait_for_function("""() => {
        const local = new Intl.DateTimeFormat(undefined, {
            hour: 'numeric', minute: '2-digit', timeZoneName: 'short'
        }).format(Date.UTC(2026, 0, 1, 12));
        return document.querySelector('.status-copy').textContent === 'PAUSED ' + local;
    }""")
    page.click("#latest")
    page.wait_for_selector('#status[data-state="stale"]')
    for width, height in [(320, 568), (390, 844), (844, 390), (1280, 800)]:
        page.set_viewport_size({"width": width, "height": height})
        left, right, player = [
            page.locator(selector).bounding_box()
            for selector in ("#location", "#identify", "#playback")
        ]
        if left is None or right is None or player is None:
            raise AssertionError("bottom controls did not provide bounding boxes")
        if abs(left["y"] - right["y"]) >= 2:
            raise AssertionError("location and identify controls are not aligned")
        if left["y"] + left["height"] >= player["y"]:
            raise AssertionError("bottom controls overlap the playback control")
        if player["y"] + player["height"] > height:
            raise AssertionError("bottom controls extend beyond the viewport")
    page.click("#settings")
    page.click("#settings-diagnostics")
    page.wait_for_selector("#radar-health-title")
    history_button_count = page.locator(".radar-health-chart.is-history button").count()
    if history_button_count != 72:
        raise AssertionError(f"unexpected radar history button count: {history_button_count}")
    page.keyboard.press("Escape")
    page.click("#settings")
    page.click("#settings-offline")
    page.wait_for_selector("#offline-overview canvas:visible")
    page.keyboard.press("Escape")
    page.click("#settings")
    page.locator("#quick-history").press("Home")
    quick_history = page.get_attribute("#quick-history", "aria-valuetext")
    if quick_history != "360 minutes":
        raise AssertionError(f"unexpected quick history value: {quick_history!r}")
    page.click("#open-settings")
    settings_box = page.locator("#settings-sheet").bounding_box()
    if settings_box is None or settings_box["x"] >= 50:
        raise AssertionError(f"settings sheet did not open: {settings_box!r}")
    history_value = page.input_value("#settings-history")
    if history_value != "0":
        raise AssertionError(f"unexpected settings history value: {history_value!r}")
    page.locator("#settings-history").press("End")
    settings_history = page.get_attribute("#settings-history", "aria-valuetext")
    if settings_history != "30 minutes":
        raise AssertionError(f"unexpected settings history text: {settings_history!r}")
    page.click("#units")
    page.click('#settings-sheet button:text("Done")')
    page.click("#layers")
    page.click("#palette")
    palette_pressed = page.get_attribute("#palette", "aria-pressed")
    if palette_pressed != "true":
        raise AssertionError(f"palette did not enable: {palette_pressed!r}")
    page.click("#classic")
    classic_pressed = page.get_attribute("#palette", "aria-pressed")
    if classic_pressed != "false":
        raise AssertionError(f"classic palette did not enable: {classic_pressed!r}")
    page.click("#custom summary")
    page.fill("#edr-base", "https://weather.example.org")
    page.click("#browse-edr")
    page.select_option("#edr-results", "temp")
    page.click("#custom-add")
    page.wait_for_selector("#saved-services button")
    page.click('#layer-sheet button:text("Done")')
    page.click("#identify")
    page.click("#map canvas")
    page.select_option("#service", "0")
    if sent:
        raise AssertionError(f"unexpected position requests before query: {sent!r}")
    page.click("#query")
    page.wait_for_selector("#readings:visible")
    readings = page.inner_text("#readings")
    if len(sent) != 1 or "10 \u00b0C" not in readings:
        raise AssertionError(f"unexpected readings result: sent={sent!r}, readings={readings!r}")
    if page.context.cookies():
        raise AssertionError("browser context unexpectedly created cookies")
    if errors:
        raise AssertionError(f"browser page errors: {errors!r}")


def main() -> None:
    """Serve the local site and run the selected Playwright browser smoke test."""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", choices=["chromium", "webkit", "firefox"], default="chromium")
    parser.add_argument("--executable")
    args = parser.parse_args()
    handler = partial(LocalSite, directory=str(SITE))
    with ThreadingHTTPServer(("127.0.0.1", 0), handler) as server, sync_playwright() as playwright:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        options = (
            {"firefox_user_prefs": {"webgl.force-enabled": True}}
            if args.browser == "firefox"
            else {}
        )
        browser = getattr(playwright, args.browser).launch(
            **options,
            executable_path=args.executable,
            args=["--enable-unsafe-swiftshader"] if args.browser == "chromium" else [],
        )
        try:
            check(
                browser.new_page(service_workers="block", viewport={"width": 390, "height": 844}),
                server.server_port,
            )
        finally:
            browser.close()
            server.shutdown()
    print(f"{args.browser} web app smoke checks passed with intercepted services.")


if __name__ == "__main__":
    main()
