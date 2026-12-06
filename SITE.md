# Run the GeoSweep website locally

The static website in [`site/`](site/) has no build step and can be served
directly over HTTP on Windows.

## Option 1: Launch from VS Code

1. Open the **Run and Debug** view (`Ctrl+Shift+D`).
2. Select **Site: Launch local web server (Edge)** or **Site: Launch local web server (Chrome)**.
3. Press **F5** (or click **Start Debugging**).

This runs the **Site: Start local web server** background task from
[`.vscode/tasks.json`](.vscode/tasks.json) (`python -u -m http.server 8000` in
`site/`) and opens `http://localhost:8000` in your browser.

To run only the server without launching a browser, open the Command Palette
(`Ctrl+Shift+P`), run **Tasks: Run Task**, and choose **Site: Start local web
server**.

To stop the background server task, open **Terminal** -> **Terminate Task...**
(`Ctrl+Shift+P` -> **Tasks: Terminate Task**) and select **Site: Start local web
server**.

## Option 2: Run from PowerShell

From a PowerShell terminal in the repository root:

```powershell
cd .\site
python -m http.server 8000
```

Then open **http://localhost:8000** in your browser. Press `Ctrl+C` in the
terminal to stop the server.

> **Note:** Serving over `http://localhost:8000` is recommended over opening
> `site/index.html` via `file://` so relative paths, `site.webmanifest`, and
> local assets resolve properly.
