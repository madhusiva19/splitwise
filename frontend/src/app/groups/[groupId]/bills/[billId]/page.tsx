"use client";

import { useEffect, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import Link from "next/link";
import PageShell from "@/components/PageShell";
import Card from "@/components/Card";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import { Skeleton } from "@/components/Skeleton";
import { getCurrentUser } from "@/lib/auth";
import { CurrencyContext } from "@/lib/currency";
import { getGroup, GroupResponse } from "@/lib/groups";
import {
  addBillItem,
  BillResponse,
  cancelBill,
  finalizeBill,
  getBill,
  removeBillItem,
  setClaim,
  subscribeToBill,
} from "@/lib/bills";
import { formatAmount } from "@/lib/format";

const inputClass =
  "rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20";

export default function LiveBillPage() {
  const router = useRouter();
  const params = useParams();
  const groupId = params.groupId as string;
  const billId = params.billId as string;

  const [group, setGroup] = useState<GroupResponse | null>(null);
  const [bill, setBill] = useState<BillResponse | null>(null);
  const [currentUserId, setCurrentUserId] = useState("");
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [newLabel, setNewLabel] = useState("");
  const [newPrice, setNewPrice] = useState("");

  useEffect(() => {
    let stop: (() => void) | null = null;
    let cancelled = false;

    getCurrentUser()
      .then(async (me) => {
        if (cancelled) return;
        if (!me) {
          router.replace("/login");
          return;
        }
        setCurrentUserId(me.userId);
        const [g, b] = await Promise.all([getGroup(groupId), getBill(groupId, billId)]);
        if (cancelled) return;
        setGroup(g);
        setBill(b);
        // Every event is the full bill, so a missed update is repaired by the next one and the
        // reconnect (which resends the current state) catches us up after a dropped connection.
        stop = subscribeToBill(groupId, billId, setBill);
      })
      .catch((err) => setLoadError(err instanceof Error ? err.message : "Failed to load the bill"));

    return () => {
      cancelled = true;
      stop?.();
    };
  }, [router, groupId, billId]);

  async function run(action: () => Promise<BillResponse>) {
    setActionError(null);
    setBusy(true);
    try {
      setBill(await action());
    } catch (err) {
      setActionError(err instanceof Error ? err.message : "Something went wrong");
    } finally {
      setBusy(false);
    }
  }

  async function handleAddItem(e: React.FormEvent) {
    e.preventDefault();
    const price = parseFloat(newPrice);
    if (!newLabel.trim() || !(price > 0)) {
      setActionError("An item needs a name and a price above zero");
      return;
    }
    await run(() => addBillItem(groupId, billId, { label: newLabel.trim(), price }));
    setNewLabel("");
    setNewPrice("");
  }

  async function handleCancel() {
    if (!window.confirm("Cancel this bill? Nothing will be added to the group.")) return;
    await run(() => cancelBill(groupId, billId));
  }

  if (!group || !bill) {
    return (
      <PageShell narrow>
        {loadError ? (
          <ErrorBanner message={loadError} />
        ) : (
          <div className="space-y-4">
            <Skeleton className="h-8 w-1/2" />
            <Skeleton className="h-24 w-full" />
          </div>
        )}
      </PageShell>
    );
  }

  const currency = { code: group.currency, symbol: group.currencySymbol };
  const money = (n: number) => `${currency.symbol}${formatAmount(n)}`;
  const isCreator = bill.createdByUserId === currentUserId;
  const isOpen = bill.status === "OPEN";
  const myShare = bill.shares.find((s) => s.userId === currentUserId);

  return (
    <CurrencyContext.Provider value={currency}>
      <PageShell narrow>
        <Link
          href={`/groups/${groupId}`}
          className="mb-6 inline-flex items-center gap-1 rounded-full font-sans text-sm text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          ← {group.name}
        </Link>

        <div className="mb-6">
          <h1 className="font-sans text-2xl font-extrabold text-ink sm:text-3xl">{bill.title}</h1>
          <p className="mt-1 font-sans text-sm text-ink-muted">
            {isOpen
              ? `${bill.createdByName} is paying. Tap the items you had.`
              : bill.status === "FINALIZED"
                ? `Split and added to ${group.name}.`
                : "This bill was cancelled."}
          </p>
        </div>

        {!isOpen && (
          <Card className="mb-6">
            <p className="font-sans text-sm text-ink">
              {bill.status === "FINALIZED"
                ? "This bill is now an expense in the group, so balances are up to date."
                : "Nothing was added to the group."}
            </p>
            <Link
              href={`/groups/${groupId}`}
              className="mt-3 inline-block font-sans text-sm font-semibold text-primary hover:opacity-80"
            >
              Back to the group →
            </Link>
          </Card>
        )}

        {actionError && <ErrorBanner className="mb-4" message={actionError} />}

        <ul className="space-y-3" aria-label="Bill items">
          {bill.items.map((item) => {
            const mine = item.claimants.some((c) => c.userId === currentUserId);
            return (
              <li key={item.id}>
                <Card className="!p-4">
                  <div className="flex items-start justify-between gap-3">
                    <div className="min-w-0">
                      <p className="truncate font-sans text-sm font-semibold text-ink">{item.label}</p>
                      <p className="mt-0.5 font-sans text-xs text-ink-muted" aria-live="polite">
                        {item.claimants.length === 0
                          ? "Nobody yet"
                          : item.claimants.map((c) => (c.userId === currentUserId ? "You" : c.userName)).join(", ")}
                        {item.claimants.length > 1 && ` · ${money(item.price / item.claimants.length)} each`}
                      </p>
                    </div>
                    <div className="flex shrink-0 items-center gap-3">
                      <span className="font-sans text-sm font-semibold tabular-nums text-ink">
                        {money(item.price)}
                      </span>
                      {isOpen && isCreator && bill.items.length > 1 && (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => run(() => removeBillItem(groupId, billId, item.id))}
                          aria-label={`Remove ${item.label}`}
                          className="inline-flex h-9 w-9 items-center justify-center rounded-full font-sans text-xs text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        >
                          ✕
                        </button>
                      )}
                    </div>
                  </div>
                  {isOpen && (
                    <button
                      type="button"
                      disabled={busy}
                      aria-pressed={mine}
                      onClick={() => run(() => setClaim(groupId, billId, item.id, !mine))}
                      className={`mt-3 min-h-11 w-full rounded-full px-4 py-2 font-sans text-sm font-semibold sm:w-auto transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50 ${
                        mine ? "bg-primary text-on-primary" : "bg-surface-muted text-ink-muted hover:text-ink"
                      }`}
                    >
                      {mine ? "✓ That’s mine" : "That’s mine"}
                    </button>
                  )}
                </Card>
              </li>
            );
          })}
        </ul>

        {isOpen && isCreator && (
          <form onSubmit={handleAddItem} className="mt-4 flex items-center gap-2">
            <input
              type="text"
              value={newLabel}
              onChange={(e) => setNewLabel(e.target.value)}
              placeholder="Forgot an item?"
              aria-label="New item name"
              maxLength={255}
              className={`min-w-0 flex-1 ${inputClass}`}
            />
            <input
              type="number"
              step="0.01"
              min="0"
              value={newPrice}
              onChange={(e) => setNewPrice(e.target.value)}
              placeholder="0.00"
              aria-label="New item price"
              className={`w-24 text-right ${inputClass}`}
            />
            <Button type="submit" variant="secondary" disabled={busy}>
              Add
            </Button>
          </form>
        )}

        <Card className="mt-6">
          <h2 className="font-sans text-sm font-semibold text-ink">Who owes what</h2>
          {bill.shares.length === 0 ? (
            <p className="mt-2 font-sans text-sm text-ink-muted">Nobody has claimed anything yet.</p>
          ) : (
            <ul className="mt-2 space-y-1" aria-live="polite">
              {bill.shares.map((s) => (
                <li key={s.userId} className="flex items-center justify-between font-sans text-sm text-ink">
                  <span className={s.userId === currentUserId ? "font-semibold" : ""}>
                    {s.userId === currentUserId ? "You" : s.userName}
                  </span>
                  <span className="tabular-nums">{money(s.amount)}</span>
                </li>
              ))}
            </ul>
          )}
          <div className="mt-3 space-y-0.5 border-t border-border pt-3 font-sans text-xs text-ink-muted">
            <p>Items {money(bill.itemsTotal)}</p>
            {bill.extraAmount > 0 && <p>Tax / tip {money(bill.extraAmount)}, split in proportion</p>}
            <p className="font-semibold text-ink">Total {money(bill.total)}</p>
          </div>
          {isOpen && myShare && (
            <p className="mt-3 font-sans text-sm text-ink">
              Your share so far: <span className="font-semibold">{money(myShare.amount)}</span>
            </p>
          )}
        </Card>

        {isOpen && isCreator && (
          <div className="mt-6 space-y-2">
            {bill.unclaimedItemCount > 0 && (
              <p className="font-sans text-sm text-ink-muted" aria-live="polite">
                Waiting on {bill.unclaimedItemCount} unclaimed {bill.unclaimedItemCount === 1 ? "item" : "items"}.
              </p>
            )}
            <div className="flex flex-wrap gap-2">
              <Button
                disabled={busy || bill.unclaimedItemCount > 0}
                onClick={() => run(() => finalizeBill(groupId, billId))}
              >
                Finalize and add expense
              </Button>
              <Button variant="ghost" disabled={busy} onClick={handleCancel}>
                Cancel bill
              </Button>
            </div>
          </div>
        )}
        {isOpen && !isCreator && (
          <p className="mt-6 font-sans text-sm text-ink-muted">
            {bill.createdByName} will finalize the bill once everything is claimed.
          </p>
        )}
      </PageShell>
    </CurrencyContext.Provider>
  );
}
