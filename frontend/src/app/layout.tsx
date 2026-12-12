import type { Metadata, Viewport } from "next";
import localFont from "next/font/local";
import "./globals.css";
import { Icon3DDefs } from "@/components/Icon3D";

// Inter, self-hosted from the @fontsource-variable/inter package rather than next/font/google,
// so building the app never depends on reaching Google's servers (Docker and CI builds broke
// whenever that download failed). One variable file covers every weight.
const inter = localFont({
  src: "../../node_modules/@fontsource-variable/inter/files/inter-latin-wght-normal.woff2",
  weight: "100 900",
  style: "normal",
  display: "swap",
  variable: "--font-inter",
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
    <html lang="en" className={inter.variable} suppressHydrationWarning>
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
