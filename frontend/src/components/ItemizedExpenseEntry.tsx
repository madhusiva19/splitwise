"use client";

import { draftId } from "@/lib/draftId";
import { useEffect, useState } from "react";
import { useCurrency } from "@/lib/currency";
import { computeItemizedShares, ItemizedResult } from "@/lib/itemizedSplit";
import { GroupMember } from "@/lib/groups";
import { formatAmount } from "@/lib/format";

interface LineItem {
  id: string;
  label: string;
  price: string;
  assignedUserIds: string[];
}

interface ItemizedExpenseEntryProps {
  members: GroupMember[];
  onChange: (result: ItemizedResult | null) => void;
}

function newItem(): LineItem {
  return { id: draftId(), label: "", price: "", assignedUserIds: [] };
}

export default function ItemizedExpenseEntry({ members, onChange }: ItemizedExpenseEntryProps) {
  const { symbol } = useCurrency();
  const [items, setItems] = useState<LineItem[]>([newItem()]);
  const [extra, setExtra] = useState("");

  const memberOrder = members.map((m) => m.userId);
  const result = computeItemizedShares(items, extra, memberOrder);

  useEffect(() => {
    onChange(result);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [items, extra]);

  function updateItem(id: string, patch: Partial<LineItem>) {
    setItems((prev) => prev.map((it) => (it.id === id ? { ...it, ...patch } : it)));
  }

  function toggleAssignee(itemId: string, userId: string) {
    setItems((prev) =>
      prev.map((it) =>
        it.id === itemId
          ? {
              ...it,
              assignedUserIds: it.assignedUserIds.includes(userId)
                ? it.assignedUserIds.filter((id) => id !== userId)
                : [...it.assignedUserIds, userId],
            }
          : it
      )
    );
  }

  function removeItem(id: string) {
    setItems((prev) => (prev.length > 1 ? prev.filter((it) => it.id !== id) : prev));
  }

  const itemsSubtotal = items.reduce((sum, it) => sum + (parseFloat(it.price) || 0), 0);
  const extraAmount = parseFloat(extra) || 0;

  return (
    <div className="space-y-4 rounded-2xl border border-border px-4 py-3.5">
      <span className="block font-sans text-sm font-medium text-ink-muted">Line items</span>

      <div className="space-y-3">
        {items.map((item, index) => (
          <div key={item.id} className="space-y-2 border-b border-border pb-3 last:border-b-0 last:pb-0">
            <div className="flex items-center gap-2">
              <input
                type="text"
                value={item.label}
                onChange={(e) => updateItem(item.id, { label: e.target.value })}
                aria-label={`Item ${index + 1} name`}
                placeholder={`Item ${index + 1}`}
                className="min-w-0 flex-1 rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
              />
              <input
                type="number"
                step="0.01"
                value={item.price}
                onChange={(e) => updateItem(item.id, { price: e.target.value })}
                aria-label={`Item ${index + 1} price`}
                placeholder="0.00"
                className="w-24 rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 text-right font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
              />
              {items.length > 1 && (
                <button
                  type="button"
                  onClick={() => removeItem(item.id)}
                  aria-label={`Remove ${item.label || `item ${index + 1}`}`}
                  className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full font-sans text-xs text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
                >
                  ✕
                </button>
              )}
            </div>
            <div className="flex flex-wrap gap-1.5">
              {members.map((member) => {
                const selected = item.assignedUserIds.includes(member.userId);
                return (
                  <button
                    key={member.userId}
                    type="button"
                    onClick={() => toggleAssignee(item.id, member.userId)}
                    aria-pressed={selected}
                    className={`rounded-full px-3 py-1.5 font-sans text-xs transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary ${
                      selected
                        ? "bg-primary text-on-primary"
                        : "bg-surface-muted text-ink-muted hover:text-ink"
                    }`}
                  >
                    {member.name}
                  </button>
                );
              })}
            </div>
          </div>
        ))}
      </div>

      <button
        type="button"
        onClick={() => setItems((prev) => [...prev, newItem()])}
        className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
      >
        + Add item
      </button>

      <label className="block">
        <span className="block font-sans text-sm font-medium text-ink-muted">
          Tax / tip / extra <span className="text-ink-muted">(optional, split proportionally)</span>
        </span>
        <input
          type="number"
          step="0.01"
          value={extra}
          onChange={(e) => setExtra(e.target.value)}
          placeholder="0.00"
          className="mt-1.5 w-32 rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
        />
      </label>

      <div className="border-t border-border pt-3">
        {result === null ? (
          <p className="font-sans text-xs text-ink-muted">
            Add at least one priced item with someone assigned to it.
          </p>
        ) : (
          <>
            <p className="font-sans text-xs text-ink-muted">
              Subtotal {symbol}{formatAmount(itemsSubtotal)}
              {extraAmount > 0 ? ` + ${symbol}${formatAmount(extraAmount)} extra` : ""} ={" "}
              <span className="font-semibold text-ink">Total {symbol}{formatAmount(result.amount)}</span>
            </p>
            <ul className="mt-2 space-y-1">
              {result.shares.map((s) => {
                const member = members.find((m) => m.userId === s.userId);
                return (
                  <li key={s.userId} className="flex items-center justify-between font-sans text-sm text-ink">
                    <span>{member?.name ?? "Unknown"}</span>
                    <span className="tabular-nums">{symbol}{formatAmount(s.amount)}</span>
                  </li>
                );
              })}
            </ul>
          </>
        )}
      </div>
    </div>
  );
}
