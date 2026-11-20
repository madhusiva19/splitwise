"use client";

import { useEffect, useRef, useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import AuthCard from "@/components/AuthCard";
import Field from "@/components/Field";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import {
  PendingVerification,
  RESET_KEY,
  clearPending,
  forgotPassword,
  loadPending,
  normalizeCode,
  resetPassword,
  savePending,
  secondsUntilResend,
} from "@/lib/verification";

const linkClass =
  "rounded-full transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary";

// Forgot password: (1) enter your email, (2) enter the emailed code and a new password.
// A reset signs the account out on every device; you then log in with the new password.
export default function ForgotPasswordPage() {
  const router = useRouter();
  const [pending, setPending] = useState<PendingVerification | null>(null);
  const [loaded, setLoaded] = useState(false);
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [resending, setResending] = useState(false);
  const [waitSeconds, setWaitSeconds] = useState(0);
  const codeRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    setPending(loadPending(RESET_KEY));
    setLoaded(true);
  }, []);

  useEffect(() => {
    if (!pending) return;
    const tick = () => setWaitSeconds(secondsUntilResend(pending));
    tick();
    const id = setInterval(tick, 1000);
    return () => clearInterval(id);
  }, [pending]);

  useEffect(() => {
    if (pending) codeRef.current?.focus();
  }, [pending]);

  function remember(res: Awaited<ReturnType<typeof forgotPassword>>) {
    savePending(res, RESET_KEY);
    setPending(loadPending(RESET_KEY) ?? { ...res, sentAt: Date.now() });
  }

  async function handleRequest(e: FormEvent) {
    e.preventDefault();
    const value = email.trim();
    if (!value.includes("@")) {
      setError("Enter the email you use to log in.");
      return;
    }
    setError(null);
    setBusy(true);
    try {
      const res = await forgotPassword(value);
      remember(res);
      if (!res.emailSent) setError("We couldn't send the email just now. Press \"Send a new code\" to try again.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't send a code");
    } finally {
      setBusy(false);
    }
  }

  async function handleResend() {
    if (!pending) return;
    setError(null);
    setInfo(null);
    setResending(true);
    try {
      const res = await forgotPassword(pending.email);
      remember(res);
      setCode("");
      if (res.emailSent) setInfo("A new code is on its way. The old one no longer works.");
      else setError("We couldn't send the email. Please try again in a minute.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't send a new code");
    } finally {
      setResending(false);
    }
  }

  async function handleReset(e: FormEvent) {
    e.preventDefault();
    if (!pending) return;
    if (code.length !== 6) {
      setError("Enter the 6-digit code from the email.");
      return;
    }
    if (password !== confirm) {
      setError("The two passwords don't match.");
      return;
    }
    setError(null);
    setInfo(null);
    setBusy(true);
    try {
      await resetPassword(pending.email, code, password);
      clearPending(RESET_KEY);
      router.push("/login?reset=1");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't reset the password");
      setBusy(false);
    }
  }

  function startOver() {
    clearPending(RESET_KEY);
    setPending(null);
    setCode("");
    setPassword("");
    setConfirm("");
    setError(null);
    setInfo(null);
  }

  if (!loaded) {
    return <AuthCard mode="reset">{null}</AuthCard>;
  }

  if (!pending) {
    return (
      <AuthCard mode="reset">
        <form onSubmit={handleRequest} className="space-y-5" noValidate>
          <div>
            <h2 className="font-sans text-lg font-bold text-ink">Forgot your password?</h2>
            <p className="mt-1 font-sans text-sm text-ink-muted">
              Enter your email and we&rsquo;ll send you a 6-digit code to set a new one.
            </p>
          </div>
          <Field
            label="Email"
            type="email"
            value={email}
            onChange={setEmail}
            placeholder="you@example.com"
            required
            autoComplete="email"
          />
          {error && <ErrorBanner message={error} />}
          <Button type="submit" fullWidth loading={busy} loadingLabel="Sending…">
            Send code
          </Button>
          <p className="text-center font-sans text-sm">
            <Link href="/login" className={`${linkClass} text-ink-muted hover:text-ink`}>
              Back to log in
            </Link>
          </p>
        </form>
      </AuthCard>
    );
  }

  return (
    <AuthCard mode="reset">
      <form onSubmit={handleReset} className="space-y-5" noValidate>
        <div>
          <h2 className="font-sans text-lg font-bold text-ink">Check your email</h2>
          <p className="mt-1 font-sans text-sm text-ink-muted">
            If <span className="font-semibold text-ink">{pending.email}</span> has an account, we sent it a 6-digit
            code. It expires in 10 minutes. Check your spam folder if you can&rsquo;t find it.
          </p>
        </div>

        <label className="block">
          <span className="block font-sans text-sm font-medium text-ink-muted">Reset code</span>
          <input
            ref={codeRef}
            value={code}
            onChange={(e) => setCode(normalizeCode(e.target.value))}
            inputMode="numeric"
            autoComplete="one-time-code"
            pattern="\d{6}"
            maxLength={40}
            placeholder="123456"
            aria-describedby="reset-code-help"
            className="mt-1.5 w-full rounded-xl border border-transparent bg-surface-muted px-4 py-3 text-center font-mono text-2xl tracking-[0.5em] text-ink outline-none transition-colors focus:border-primary focus:ring-2 focus:ring-primary/20"
          />
          <span id="reset-code-help" className="sr-only">
            Six digits from the email
          </span>
        </label>

        <Field
          label="New password"
          type="password"
          value={password}
          onChange={setPassword}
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
        {info && (
          <p role="status" className="rounded-xl bg-positive/10 px-3 py-2 font-sans text-sm text-ink">
            {info}
          </p>
        )}

        <Button
          type="submit"
          fullWidth
          loading={busy}
          loadingLabel="Saving…"
          disabled={code.length !== 6 || !password || !confirm}
        >
          Set new password
        </Button>
        <p className="font-sans text-xs text-ink-muted">
          This signs you out on every device. You&rsquo;ll log in again with the new password.
        </p>

        <div className="flex items-center justify-between font-sans text-sm">
          <button
            type="button"
            onClick={handleResend}
            disabled={resending || waitSeconds > 0}
            className={`${linkClass} font-semibold text-primary hover:opacity-80 disabled:cursor-not-allowed disabled:text-ink-muted disabled:opacity-70`}
          >
            {resending ? "Sending…" : waitSeconds > 0 ? `Send a new code (${waitSeconds}s)` : "Send a new code"}
          </button>
          <button type="button" onClick={startOver} className={`${linkClass} text-ink-muted hover:text-ink`}>
            Wrong email?
          </button>
        </div>
      </form>
    </AuthCard>
  );
}
