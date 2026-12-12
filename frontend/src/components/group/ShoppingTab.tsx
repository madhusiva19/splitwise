"use client";

import { useEffect, useState, FormEvent } from "react";
import Card from "@/components/Card";
import Field from "@/components/Field";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import EmptyState from "@/components/EmptyState";
import Icon3D from "@/components/Icon3D";
import { CardListSkeleton } from "@/components/Skeleton";
import { GroupMember } from "@/lib/groups";
import {
  ShoppingItem,
  addShoppingItem,
  assignShoppingItem,
  deleteShoppingItem,
  expenseDescriptionFor,
  listShoppingItems,
  markShoppingItemBought,
  reopenShoppingItem,
} from "@/lib/shopping";

interface ShoppingTabProps {
  groupId: string;
  members: GroupMember[];
  currentUserId: string;
  /** "Add as expense": opens the add-expense form with this description. */
  onAddAsExpense: (description: string) => void;
}

const selectClass =
  "rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20";

export default function ShoppingTab({ groupId, members, currentUserId, onAddAsExpense }: ShoppingTabProps) {
  const [items, setItems] = useState<ShoppingItem[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [name, setName] = useState("");
  const [quantity, setQuantity] = useState("");
  const [assignee, setAssignee] = useState("");
  const [adding, setAdding] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);

  useEffect(() => {
    listShoppingItems(groupId)
      .then(setItems)
      .catch((err) => setError(err instanceof Error ? err.message : "Couldn't load the shopping list"));
  }, [groupId]);

  function replace(updated: ShoppingItem) {
    setItems((prev) => (prev ? prev.map((i) => (i.id === updated.id ? updated : i)) : prev));
  }

  async function handleAdd(e: FormEvent) {
    e.preventDefault();
    if (!name.trim()) {
      setError("Enter what to buy.");
      return;
    }
    setError(null);
    setAdding(true);
    try {
      const created = await addShoppingItem(groupId, name.trim(), quantity, assignee || null);
      setItems((prev) => (prev ? [created, ...prev] : [created]));
      setName("");
      setQuantity("");
      setAssignee("");
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't add the item");
    } finally {
      setAdding(false);
    }
  }

  async function run(itemId: string, action: () => Promise<ShoppingItem | void>) {
    setError(null);
    setBusyId(itemId);
    try {
      const result = await action();
      if (result) replace(result);
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work — please try again");
    } finally {
      setBusyId(null);
    }
  }

  const toBuy = (items ?? []).filter((i) => !i.bought);
  const bought = (items ?? []).filter((i) => i.bought);

  return (
    <div className="space-y-6">
      <Card>
        <form onSubmit={handleAdd} className="space-y-3" noValidate>
          <Field label="What to buy" type="text" value={name} onChange={setName} placeholder="Milk" required />
          <div className="grid grid-cols-2 gap-3">
            <Field label="How much" type="text" value={quantity} onChange={setQuantity} placeholder="2 L (optional)" />
            <label className="block">
              <span className="block font-sans text-sm font-medium text-ink-muted">Who buys it</span>
              <select value={assignee} onChange={(e) => setAssignee(e.target.value)} className={`mt-1.5 w-full ${selectClass}`}>
                <option value="">Anyone</option>
                {members.map((m) => (
                  <option key={m.userId} value={m.userId}>
                    {m.userId === currentUserId ? "Me" : m.name}
                  </option>
                ))}
              </select>
            </label>
          </div>
          <Button type="submit" fullWidth loading={adding} loadingLabel="Adding…">
            Add to list
          </Button>
        </form>
      </Card>

      {error && <ErrorBanner message={error} />}

      {items === null ? (
        <CardListSkeleton count={3} />
      ) : items.length === 0 ? (
        <EmptyState
          title="Nothing on the list"
          hint="Add what the group needs. Anyone can tick it off, and you can turn it into an expense."
          icon={<Icon3D name="receipt" size={64} idle />}
        />
      ) : (
        <>
          <section aria-label="To buy">
            <h2 className="mb-2 font-sans text-sm font-semibold text-ink">To buy ({toBuy.length})</h2>
            {toBuy.length === 0 ? (
              <p className="font-sans text-sm text-ink-muted">Everything is bought.</p>
            ) : (
              <ul className="space-y-2">
                {toBuy.map((item) => (
                  <li key={item.id}>
                    <Card className="!p-4">
                      <div className="flex items-start gap-3">
                        <button
                          type="button"
                          onClick={() => run(item.id, () => markShoppingItemBought(groupId, item.id))}
                          disabled={busyId === item.id}
                          aria-label={`Mark ${item.name} as bought`}
                          className="mt-0.5 h-6 w-6 shrink-0 rounded-full border-2 border-border transition-colors hover:border-primary focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        />
                        <div className="min-w-0 flex-1">
                          <p className="break-words font-sans text-base font-semibold text-ink">
                            {item.name}
                            {item.quantity && <span className="font-normal text-ink-muted"> · {item.quantity}</span>}
                          </p>
                          <label className="mt-1 flex items-center gap-2 font-sans text-xs text-ink-muted">
                            Buying:
                            <select
                              value={item.assignedToUserId ?? ""}
                              disabled={busyId === item.id}
                              onChange={(e) =>
                                run(item.id, () => assignShoppingItem(groupId, item.id, e.target.value || null))
                              }
                              className={selectClass}
                            >
                              <option value="">Anyone</option>
                              {members.map((m) => (
                                <option key={m.userId} value={m.userId}>
                                  {m.userId === currentUserId ? "Me" : m.name}
                                </option>
                              ))}
                            </select>
                          </label>
                        </div>
                        <button
                          type="button"
                          onClick={() => run(item.id, async () => {
                            await deleteShoppingItem(groupId, item.id);
                            setItems((prev) => (prev ? prev.filter((i) => i.id !== item.id) : prev));
                          })}
                          disabled={busyId === item.id}
                          aria-label={`Remove ${item.name}`}
                          className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full font-sans text-xs text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        >
                          ✕
                        </button>
                      </div>
                    </Card>
                  </li>
                ))}
              </ul>
            )}
          </section>

          {bought.length > 0 && (
            <section aria-label="Bought">
              <h2 className="mb-2 font-sans text-sm font-semibold text-ink">Bought ({bought.length})</h2>
              <ul className="space-y-2">
                {bought.map((item) => (
                  <li key={item.id}>
                    <Card className="!p-4">
                      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
                        <p className="min-w-0 break-words font-sans text-sm text-ink-muted line-through">
                          {item.name}
                          {item.quantity && ` · ${item.quantity}`}
                        </p>
                        <span className="font-sans text-xs text-ink-muted">
                          {item.boughtByName ? `bought by ${item.boughtByName}` : "bought"}
                        </span>
                      </div>
                      <div className="mt-2 flex gap-4">
                        <button
                          type="button"
                          onClick={() => onAddAsExpense(expenseDescriptionFor(item))}
                          className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
                        >
                          Add as expense
                        </button>
                        <button
                          type="button"
                          onClick={() => run(item.id, () => reopenShoppingItem(groupId, item.id))}
                          disabled={busyId === item.id}
                          className="touch-target rounded-full font-sans text-sm font-semibold text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        >
                          Put back
                        </button>
                      </div>
                    </Card>
                  </li>
                ))}
              </ul>
            </section>
          )}
        </>
      )}
    </div>
  );
}
