/**
 * Hands the bundled frontend to the native windows: through the app scheme {@code nex://} of the webview
 * ({@link com.zyneonstudios.apex.nexapp.server.FrontendAssets}) or, where the webview can't serve it yet, through the
 * minimal loopback {@link com.zyneonstudios.apex.nexapp.server.AssetServer}. All backend calls go through the IPC
 * bridge in {@link com.zyneonstudios.apex.nexapp.ipc}.
 */
package com.zyneonstudios.apex.nexapp.server;
