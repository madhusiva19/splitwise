"use client";

import { useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import AuthCard from "@/components/AuthCard";
import Field from "@/components/Field";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import { clearLegacyAuthStorage } from "@/lib/auth";
import { savePending, signup } from "@/lib/verification";

export default function SignupPage() {
  const router = useRouter();
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    setLoading(true);

    try {
      // No session yet: the account is usable once the emailed code is entered.
      const pending = await signup(name, email, password);
      clearLegacyAuthStorage();
      savePending(pending);
      router.push("/verify-email");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Sign up failed");
      setLoading(false);
    }
  }

  return (
    <AuthCard mode="signup">
      <form onSubmit={handleSubmit} className="space-y-5" noValidate>
        <Field
          label="Name"
          type="text"
          value={name}
          onChange={setName}
          placeholder="Jane Doe"
          required
          autoComplete="name"
        />
        <Field
          label="Email"
          type="email"
          value={email}
          onChange={setEmail}
          placeholder="you@example.com"
          required
          autoComplete="email"
          hint="We'll email you a 6-digit code to confirm it's yours."
        />
        <Field
          label="Password"
          type="password"
          value={password}
          onChange={setPassword}
          placeholder="At least 8 characters"
          required
          minLength={8}
          autoComplete="new-password"
          hint="8 to 72 characters. A short phrase is easier to remember than symbols. Common passwords aren't allowed."
        />

        {error && <ErrorBanner message={error} />}

        <Button type="submit" fullWidth loading={loading} loadingLabel="Signing up…">
          Sign up
        </Button>
      </form>
    </AuthCard>
  );
}
