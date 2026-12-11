import type { CapacitorConfig } from "@capacitor/cli";

// The Android app is a native shell around the running web app: it loads CAPACITOR_SERVER_URL.
// The web app already proxies /api to the backend and keeps auth in first-party cookies, so
// nothing else changes. mobile-web/ is only the offline fallback page.
//
//   Emulator, dev server on this computer:  http://10.0.2.2:3000   (default; 10.0.2.2 = this PC)
//   Real phone on the same Wi-Fi:           http://<this PC's LAN IP>:3000
//   Released app:                           https://your-deployed-site
const serverUrl = process.env.CAPACITOR_SERVER_URL || "http://10.0.2.2:3000";

const config: CapacitorConfig = {
  appId: "com.splitwise.app",
  appName: "Splitwise",
  webDir: "mobile-web",
  server: {
    url: serverUrl,
    cleartext: serverUrl.startsWith("http://"),
  },
};

export default config;
