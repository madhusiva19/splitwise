"use client";

import { useEffect, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import Link from "next/link";
import AuthCard from "@/components/AuthCard";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import { peekCurrentUser } from "@/lib/auth";
import {
  InvitePreview,
  acceptInvite,
  clearPendingInvite,
  previewInvite,
  savePendingInvite,
} from "@/lib/invite";

// Opened from a shared link or a scanned QR code. Not signed in: offer sign-up / log-in and
// remember the invite, so after signing up the visitor comes straight back here to accept.
export default function JoinPage() {
  const router = useRouter();
  const params = useParams<{ token: string }>();
  const token = decodeURIComponent(params.token);

  const [preview, setPreview] = useState<InvitePreview | null>(null);
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [joining, setJoining] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        // Remember the invite before anything else, so signing up or logging in returns here.
        savePendingInvite(token);
        const me = await peekCurrentUser();
        if (cancelled) return;
        setSignedIn(me !== null);
        if (me !== null) clearPendingInvite(); // already signed in: nothing to wait for
        const p = await previewInvite(token);
        if (!cancelled) setPreview(p);
      } catch (err) {
        if (!cancelled) {
          clearPendingInvite();
          setError(err instanceof Error ? err.message : "Couldn't open this invite");
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [token]);

  async function handleJoin() {
    setError(null);
    setJoining(true);
    try {
      const res = await acceptInvite(token);
      clearPendingInvite();
      router.replace(`/groups/${res.groupId}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't join the group");
      setJoining(false);
    }
  }

  const linkClass =
    "block w-full rounded-full px-4 py-3 text-center font-sans text-sm font-semibold transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary";

  return (
    <AuthCard mode="signup">
      {error ? (
        <div className="space-y-4">
          <ErrorBanner message={error} />
          <Link href="/" className={`${linkClass} border border-border text-ink`}>
            Go to my groups
          </Link>
        </div>
      ) : !preview || signedIn === null ? (
        <p role="status" className="text-center font-sans text-sm text-ink-muted">
          Opening your invitation…
        </p>
      ) : (
        <div className="space-y-5 text-center">
          <div>
            <p className="font-sans text-sm text-ink-muted">{preview.invitedByName} invited you to join</p>
            <h2 className="mt-1 break-words font-sans text-2xl font-extrabold text-ink">{preview.groupName}</h2>
            <p className="mt-1 font-sans text-sm text-ink-muted">
              {preview.memberCount} {preview.memberCount === 1 ? "member" : "members"} so far
            </p>
          </div>

          {signedIn ? (
            preview.alreadyMember ? (
              <Button fullWidth onClick={handleJoin} loading={joining} loadingLabel="Opening…">
                You&rsquo;re already in — open group
              </Button>
            ) : (
              <Button fullWidth onClick={handleJoin} loading={joining} loadingLabel="Joining…">
                Accept and join
              </Button>
            )
          ) : (
            <div className="space-y-3">
              <Link href="/signup" className={`${linkClass} bg-primary text-on-primary hover:opacity-90`}>
                Create an account to join
              </Link>
              <Link href="/login" className={`${linkClass} border border-border text-ink hover:bg-surface-muted`}>
                I already have an account
              </Link>
              <p className="font-sans text-xs text-ink-muted">
                After you sign up and confirm your email, you&rsquo;ll come straight back here to accept.
              </p>
            </div>
          )}
        </div>
      )}
    </AuthCard>
  );
}
