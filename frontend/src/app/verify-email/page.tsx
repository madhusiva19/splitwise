"use client";

import { useEffect, useRef, useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import AuthCard from "@/components/AuthCard";
import Field from "@/components/Field";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import { postAuthPath } from "@/lib/invite";
import {
  PendingVerification,
  clearPending,
  loadPending,
  normalizeCode,
  resendCode,
  savePending,
  secondsUntilResend,
  verifyCode,
} from "@/lib/verification";

// Step two of sign-up: enter the 6-digit code that was emailed. A right code signs you in.
export default function VerifyEmailPage() {
  const router = useRouter();
  const [pending, setPending] = useState<PendingVerification | null>(null);
  const [emailInput, setEmailInput] = useState("");
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [verifying, setVerifying] = useState(false);
  const [resending, setResending] = useState(false);
  const [waitSeconds, setWaitSeconds] = useState(0);
  const [loaded, setLoaded] = useState(false);
  const codeRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const p = loadPending();
    setPending(p);
    setLoaded(true);
    if (p && !p.emailSent) {
      setError("We couldn't send the email just now. Press \"Send a new code\" to try again.");
    }
  }, []);

  // Resend countdown.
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

  const email = pending?.email ?? "";

  async function handleVerify(e: FormEvent) {
    e.preventDefault();
    if (code.length !== 6) {
      setError("Enter the 6-digit code from the email.");
      return;
    }
    setError(null);
    setInfo(null);
    setVerifying(true);
    try {
      await verifyCode(email, code);
      clearPending();
      router.push(postAuthPath());
    } catch (err) {
      setError(err instanceof Error ? err.message : "That code didn't work");
      setVerifying(false);
      setCode("");
      codeRef.current?.focus();
    }
  }

  async function handleResend() {
    if (!email) return;
    setError(null);
    setInfo(null);
    setResending(true);
    try {
      const res = await resendCode(email);
      savePending(res);
      setPending(loadPending());
      setCode("");
      if (res.emailSent) {
        setInfo(`A new code is on its way to ${res.email}. The old one no longer works.`);
      } else {
        setError("We couldn't send the email. Please try again in a minute.");
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't send a new code");
    } finally {
      setResending(false);
    }
  }

  function handleUseEmail(e: FormEvent) {
    e.preventDefault();
    const value = emailInput.trim().toLowerCase();
    if (!value.includes("@")) {
      setError("Enter the email you signed up with.");
      return;
    }
    setError(null);
    // No code is known to have been sent in this browser, so allow "Send a new code" now.
    const p: PendingVerification = { email: value, emailSent: true, resendAfterSeconds: 0, sentAt: Date.now() };
    savePending(p);
    setPending(p);
  }

  if (!loaded) {
    return <AuthCard mode="verify">{null}</AuthCard>;
  }

  // Opened directly (or storage was cleared): ask which email to verify.
  if (!pending) {
    return (
      <AuthCard mode="verify">
        <form onSubmit={handleUseEmail} className="space-y-5" noValidate>
          <p className="font-sans text-sm text-ink-muted">
            Which email did you sign up with? We&rsquo;ll let you enter its code, or send a new one.
          </p>
          <Field
            label="Email"
            type="email"
            value={emailInput}
            onChange={setEmailInput}
            placeholder="you@example.com"
            required
            autoComplete="email"
          />
          {error && <ErrorBanner message={error} />}
          <Button type="submit" fullWidth>
            Continue
          </Button>
        </form>
      </AuthCard>
    );
  }

  return (
    <AuthCard mode="verify">
      <form onSubmit={handleVerify} className="space-y-5" noValidate>
        <div>
          <h2 className="font-sans text-lg font-bold text-ink">Check your email</h2>
          <p className="mt-1 font-sans text-sm text-ink-muted">
            We sent a 6-digit code to <span className="font-semibold text-ink">{email}</span>. It expires in 10
            minutes. Check your spam folder if you can&rsquo;t find it.
          </p>
        </div>

        <label className="block">
          <span className="block font-sans text-sm font-medium text-ink-muted">Verification code</span>
          <input
            ref={codeRef}
            value={code}
            onChange={(e) => setCode(normalizeCode(e.target.value))}
            inputMode="numeric"
            autoComplete="one-time-code"
            pattern="\d{6}"
            maxLength={40}
            placeholder="123456"
            aria-describedby="code-help"
            className="mt-1.5 w-full rounded-xl border border-transparent bg-surface-muted px-4 py-3 text-center font-mono text-2xl tracking-[0.5em] text-ink outline-none transition-colors focus:border-primary focus:ring-2 focus:ring-primary/20"
          />
          <span id="code-help" className="sr-only">
            Six digits from the email
          </span>
        </label>

        {error && <ErrorBanner message={error} />}
        {info && (
          <p role="status" className="rounded-xl bg-positive/10 px-3 py-2 font-sans text-sm text-ink">
            {info}
          </p>
        )}

        <Button type="submit" fullWidth loading={verifying} loadingLabel="Checking…" disabled={code.length !== 6}>
          Verify and continue
        </Button>

        <div className="flex items-center justify-between font-sans text-sm">
          <button
            type="button"
            onClick={handleResend}
            disabled={resending || waitSeconds > 0}
            className="rounded-full font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:cursor-not-allowed disabled:text-ink-muted disabled:opacity-70"
          >
            {resending ? "Sending…" : waitSeconds > 0 ? `Send a new code (${waitSeconds}s)` : "Send a new code"}
          </button>
          <Link
            href="/signup"
            onClick={() => clearPending()}
            className="rounded-full text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            Wrong email?
          </Link>
        </div>
      </form>
    </AuthCard>
  );
}
