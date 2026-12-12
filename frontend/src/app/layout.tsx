import type { Metadata, Viewport } from "next";
import localFont from "next/font/local";
import "./globals.css";
import { Icon3DDefs } from "@/components/Icon3D";

// Poppins, self-hosted from the @fontsource/poppins package rather than next/font/google, so
// building the app never depends on reaching Google's servers (Docker and CI builds broke whenever
// that download failed). Poppins has no variable file, so each weight the app uses is listed.
// (next/font needs the paths written out literally, so no helper function here.)
const poppins = localFont({
  src: [
    { path: "../../node_modules/@fontsource/poppins/files/poppins-latin-400-normal.woff2", weight: "400", style: "normal" },
    { path: "../../node_modules/@fontsource/poppins/files/poppins-latin-500-normal.woff2", weight: "500", style: "normal" },
    { path: "../../node_modules/@fontsource/poppins/files/poppins-latin-600-normal.woff2", weight: "600", style: "normal" },
    { path: "../../node_modules/@fontsource/poppins/files/poppins-latin-700-normal.woff2", weight: "700", style: "normal" },
    { path: "../../node_modules/@fontsource/poppins/files/poppins-latin-800-normal.woff2", weight: "800", style: "normal" },
  ],
  display: "swap",
  variable: "--font-poppins",
});

// Peace Sans (one weight, SIL Open Font License) is only for the "Splitwise" wordmark.
const peaceSans = localFont({
  src: "../../node_modules/@fontsource/peace-sans/files/peace-sans-latin-400-normal.woff2",
  weight: "400",
  style: "normal",
  display: "swap",
  variable: "--font-peace-sans",
});

export const metadata: Metadata = {
  title: "Splitwise",
  description: "Group expense splitting, kept simple.",
};

// Colours the phone's browser bar to match the app.
export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#f4f2fa" },
    { media: "(prefers-color-scheme: dark)", color: "#18171d" },
  ],
};

export default function RootLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  return (
    <html lang="en" className={`${poppins.variable} ${peaceSans.variable}`} suppressHydrationWarning>
      <body>
        {/* Runs before paint so an explicit stored theme choice applies immediately,
            instead of flashing the default light theme first. */}
        <script
          dangerouslySetInnerHTML={{
            __html:
              "try{var t=localStorage.getItem('theme');if(t==='light'||t==='dark'){document.documentElement.setAttribute('data-theme',t);}}catch(e){}",
          }}
        />
        <Icon3DDefs />
        <a
          href="#main"
          className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-[60] focus:rounded-full focus:bg-primary focus:px-4 focus:py-2 focus:font-sans focus:text-sm focus:font-semibold focus:text-on-primary"
        >
          Skip to content
        </a>
        {children}
      </body>
    </html>
  );
}
