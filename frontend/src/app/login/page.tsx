"use client";

import { useEffect, useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import AuthCard from "@/components/AuthCard";
import Field from "@/components/Field";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import { postAuthPath } from "@/lib/invite";
import { apiFetch, ApiError } from "@/lib/api";
import { clearLegacyAuthStorage, AuthResponse } from "@/lib/auth";
import { resendCode, savePending } from "@/lib/verification";

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);

  // Arriving from a password reset (/login?reset=1).
  useEffect(() => {
    if (new URLSearchParams(window.location.search).get("reset") === "1") {
      setNotice("Password changed, and every device was signed out. Log in with your new password.");
      window.history.replaceState(null, "", "/login");
    }
  }, []);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setLoading(true);

    try {
      // The backend sets the auth cookies on this response; nothing to store here.
      await apiFetch<AuthResponse>("/auth/login", {
        method: "POST",
        body: JSON.stringify({ email, password }),
      });
      clearLegacyAuthStorage();
      router.push(postAuthPath());
    } catch (err) {
      // Right password, but the sign-up code was never entered: send a fresh code and go to
      // the code page.
      if (err instanceof ApiError && err.code === "EMAIL_NOT_VERIFIED") {
        try {
          savePending(await resendCode(email));
        } catch {
          // e.g. a code was sent moments ago: that one still works, so carry on
          savePending({ email: email.trim().toLowerCase(), emailSent: true, resendAfterSeconds: 60 });
        }
        router.push("/verify-email");
        return;
      }
      setError(err instanceof Error ? err.message : "Login failed");
      setLoading(false);
    }
  }

  return (
    <AuthCard mode="login">
      <form onSubmit={handleSubmit} className="space-y-5" noValidate>
        {notice && (
          <p role="status" className="rounded-xl bg-positive/10 px-3 py-2 font-sans text-sm text-ink">
            {notice}
          </p>
        )}
        <Field
          label="Email"
          type="email"
          value={email}
          onChange={setEmail}
          placeholder="you@example.com"
          required
          autoComplete="email"
        />
        <Field
          label="Password"
          type="password"
          value={password}
          onChange={setPassword}
          placeholder="••••••••"
          required
          autoComplete="current-password"
        />
        <div className="-mt-3 text-right">
          <Link
            href="/forgot-password"
            className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            Forgot password?
          </Link>
        </div>

        {error && <ErrorBanner message={error} />}

        <Button type="submit" fullWidth loading={loading} loadingLabel="Logging in…">
          Log in
        </Button>
      </form>
    </AuthCard>
  );
}
