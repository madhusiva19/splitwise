"use client";

import { draftId } from "@/lib/draftId";
import { useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import Card from "@/components/Card";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import Icon3D from "@/components/Icon3D";
import { useCurrency } from "@/lib/currency";
import { BillResponse, createBill, listOpenBills } from "@/lib/bills";

interface LiveBillsSectionProps {
  groupId: string;
}

interface DraftItem {
  id: string;
  label: string;
  price: string;
}

function newDraftItem(): DraftItem {
  return { id: draftId(), label: "", price: "" };
}

const inputClass =
  "rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20";

// Bills that are still being claimed, plus the form to start a new one. Starting a bill sends
// you straight to its live page; everyone else gets a notification and joins from this list.
export default function LiveBillsSection({ groupId }: LiveBillsSectionProps) {
  const router = useRouter();
  const { symbol } = useCurrency();
  const [openBills, setOpenBills] = useState<BillResponse[]>([]);
  const [showForm, setShowForm] = useState(false);
  const [title, setTitle] = useState("");
  const [extra, setExtra] = useState("");
  const [items, setItems] = useState<DraftItem[]>([newDraftItem()]);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    listOpenBills(groupId)
      .then(setOpenBills)
      .catch(() => {
        // The section is optional; the rest of the tab works without it.
      });
  }, [groupId]);

  function updateItem(id: string, patch: Partial<DraftItem>) {
    setItems((prev) => prev.map((it) => (it.id === id ? { ...it, ...patch } : it)));
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    const filled = items.filter((it) => it.label.trim() || it.price.trim());
    const parsed = filled.map((it) => ({ label: it.label.trim(), price: parseFloat(it.price) }));
    if (!title.trim()) return setError("Give the bill a name, like “Dinner at Ocean Grill”");
    if (parsed.length === 0 || parsed.some((it) => !it.label || !(it.price > 0))) {
      return setError("Every item needs a name and a price above zero");
    }
    const extraAmount = extra.trim() ? parseFloat(extra) : 0;
    if (!(extraAmount >= 0)) return setError("Tax / tip can’t be negative");

    setSubmitting(true);
    try {
      const bill = await createBill(groupId, { title: title.trim(), extraAmount, items: parsed });
      router.push(`/groups/${groupId}/bills/${bill.id}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to start the bill");
      setSubmitting(false);
    }
  }

  return (
    <div className="mb-6">
      {openBills.length > 0 && (
        <ul className="mb-3 space-y-2">
          {openBills.map((bill) => (
            <li key={bill.id}>
              <Link
                href={`/groups/${groupId}/bills/${bill.id}`}
                className="flex items-center justify-between gap-3 rounded-2xl border border-primary/30 bg-primary-soft px-4 py-3 font-sans text-sm transition-opacity hover:opacity-90 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
              >
                <Icon3D name="receipt" size={34} />
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-semibold text-ink">{bill.title}</span>
                  <span className="block text-xs text-ink-muted">
                    Live bill from {bill.createdByName} · {bill.unclaimedItemCount} of {bill.items.length} items
                    unclaimed
                  </span>
                </span>
                <span className="shrink-0 font-semibold text-primary">Join →</span>
              </Link>
            </li>
          ))}
        </ul>
      )}

      {!showForm ? (
        <button
          type="button"
          onClick={() => setShowForm(true)}
          className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          + Split a bill live
        </button>
      ) : (
        <Card>
          <form onSubmit={handleSubmit} className="space-y-4">
            <p className="font-sans text-sm text-ink-muted">
              Enter the bill, then everyone opens it and taps what they had. You’ll be the one who paid.
            </p>
            {error && <ErrorBanner message={error} />}

            <input
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="What is it? e.g. Dinner at Ocean Grill"
              maxLength={255}
              aria-label="Bill name"
              className={`w-full ${inputClass}`}
            />

            <div className="space-y-2">
              {items.map((item, index) => (
                <div key={item.id} className="flex items-center gap-2">
                  <input
                    type="text"
                    value={item.label}
                    onChange={(e) => updateItem(item.id, { label: e.target.value })}
                    placeholder={`Item ${index + 1}`}
                    aria-label={`Item ${index + 1} name`}
                    maxLength={255}
                    className={`min-w-0 flex-1 ${inputClass}`}
                  />
                  <input
                    type="number"
                    step="0.01"
                    min="0"
                    value={item.price}
                    onChange={(e) => updateItem(item.id, { price: e.target.value })}
                    placeholder="0.00"
                    aria-label={`Item ${index + 1} price in ${symbol}`}
                    className={`w-24 text-right ${inputClass}`}
                  />
                  {items.length > 1 && (
                    <button
                      type="button"
                      onClick={() => setItems((prev) => prev.filter((it) => it.id !== item.id))}
                      aria-label={`Remove item ${index + 1}`}
                      className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full font-sans text-xs text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
                    >
                      ✕
                    </button>
                  )}
                </div>
              ))}
              <button
                type="button"
                onClick={() => setItems((prev) => [...prev, newDraftItem()])}
                className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
              >
                + Add item
              </button>
            </div>

            <label className="block">
              <span className="block font-sans text-sm font-medium text-ink-muted">
                Tax / tip / service charge <span className="text-ink-muted">(optional, split proportionally)</span>
              </span>
              <input
                type="number"
                step="0.01"
                min="0"
                value={extra}
                onChange={(e) => setExtra(e.target.value)}
                placeholder="0.00"
                className={`mt-1.5 w-32 ${inputClass}`}
              />
            </label>

            <div className="flex gap-2">
              <Button type="submit" loading={submitting} loadingLabel="Starting…">
                Start live bill
              </Button>
              <Button type="button" variant="ghost" onClick={() => setShowForm(false)} disabled={submitting}>
                Cancel
              </Button>
            </div>
          </form>
        </Card>
      )}
    </div>
  );
}
