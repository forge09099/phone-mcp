# phone-mcp

Turn an Android phone into an MCP server, so an AI agent can operate the phone itself: see the screen, read the UI tree, tap, swipe, type, and launch apps.

The phone runs a small Kotlin app (`app-src`) that serves MCP over HTTP on port 8930 with a bearer token. A thin Python client (`client/phone_mcp.py`) talks to it from a laptop on the same LAN.

## What it does

13 tools, all verified live on a Samsung Note20:

- `device_info`, `battery` — phone state
- `screenshot` — see the screen
- `ui_tree` — read the accessibility tree
- `tap`, `swipe`, `long_press`, `back`, `home`, `recents` — gestures
- `input_text` — type into the focused field
- `launch_app`, `list_apps` — app control

## Security model

- The bearer token is generated on the phone at first run (random, stored in the app's private storage) — never hardcoded, never in the repo.
- The server is meant to be reached only on a trusted network (LAN or a private tailnet), never exposed to the public internet.
- Accessibility service is the hands; it only does what the connected agent asks.

## Build

Open `app-src` in Android Studio (or build with Gradle) and install the APK on the phone. Enable the accessibility service for the app, then point the Python client at `http://<phone-ip>:8930` with the token from the app.

## Status

Working v1, built November 2026. The phone-side agent loop (an on-device assistant calling its own local MCP server) is still experimental — the thin client is the reliable path today.
