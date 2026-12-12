import NavBar from "@/components/NavBar";

interface PageShellProps {
  children: React.ReactNode;
  /** Forms and settings read better in a narrow column. Everything else uses the screen. */
  narrow?: boolean;
}

// The persistent authenticated-page shell: nav bar + centered content column.
// Keeping this in one place means every page gets identical spacing/width for free.
export default function PageShell({ children, narrow }: PageShellProps) {
  return (
    <>
      <NavBar />
      <main id="main" tabIndex={-1} className="min-h-screen outline-none px-4 py-8 sm:py-10">
        <div className={`mx-auto ${narrow ? "max-w-2xl" : "max-w-2xl lg:max-w-5xl"}`}>{children}</div>
      </main>
    </>
  );
}
