"use client";

import { useEffect, useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import Card from "@/components/Card";
import Field from "@/components/Field";
import PageShell from "@/components/PageShell";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import { AuthResponse, changePassword, getCurrentUser } from "@/lib/auth";

// Account settings. For now: who you're signed in as, and changing your password.
export default function AccountPage() {
  const router = useRouter();
  const [me, setMe] = useState<AuthResponse | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    getCurrentUser()
      .then((user) => {
        if (!user) router.replace("/login");
        else setMe(user);
      })
      .catch((err) => setLoadError(err instanceof Error ? err.message : "Failed to load your account"));
  }, [router]);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setDone(false);
    if (!current || !next) {
      setError("Fill in your current and new password.");
      return;
    }
    if (next !== confirm) {
      setError("The two new passwords don't match.");
      return;
    }
    setError(null);
    setSaving(true);
    try {
      await changePassword(current, next);
      setCurrent("");
      setNext("");
      setConfirm("");
      setDone(true);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't change the password");
    } finally {
      setSaving(false);
    }
  }

  if (loadError) {
    return (
      <PageShell narrow>
        <ErrorBanner message={loadError} />
      </PageShell>
    );
  }
  if (!me) return null;

  return (
    <PageShell narrow>
      <header className="mb-8">
        <Link
          href="/"
          className="rounded-full font-sans text-sm text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          ← Back to groups
        </Link>
        <h1 className="mt-2 font-sans text-2xl font-extrabold text-ink sm:text-3xl">Account</h1>
        <p className="mt-1 font-sans text-sm text-ink-muted">
          Signed in as <span className="font-semibold text-ink">{me.name}</span> ({me.email})
        </p>
      </header>

      <Card>
        <h2 className="font-sans text-lg font-bold text-ink">Change password</h2>
        <p className="mt-1 font-sans text-sm text-ink-muted">
          Other devices will be signed out. You stay signed in here.
        </p>

        <form onSubmit={handleSubmit} className="mt-5 space-y-5" noValidate>
          <Field
            label="Current password"
            type="password"
            value={current}
            onChange={setCurrent}
            placeholder="••••••••"
            required
            autoComplete="current-password"
          />
          <Field
            label="New password"
            type="password"
            value={next}
            onChange={setNext}
            placeholder="••••••••"
            required
            minLength={8}
            autoComplete="new-password"
            hint="8 to 72 characters. Common passwords aren't allowed."
          />
          <Field
            label="Confirm new password"
            type="password"
            value={confirm}
            onChange={setConfirm}
            placeholder="••••••••"
            required
            autoComplete="new-password"
          />

          {error && <ErrorBanner message={error} />}
          {done && (
            <p role="status" className="rounded-xl bg-positive/10 px-3 py-2 font-sans text-sm text-ink">
              Password changed. Every other device has been signed out, and we emailed you a confirmation.
            </p>
          )}

          <Button type="submit" loading={saving} loadingLabel="Saving…">
            Change password
          </Button>
        </form>

        <p className="mt-5 font-sans text-xs text-ink-muted">
          Forgot your current password? Log out and use &ldquo;Forgot password?&rdquo; on the login page.
        </p>
      </Card>
    </PageShell>
  );
}
