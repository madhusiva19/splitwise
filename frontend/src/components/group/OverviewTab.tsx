"use client";

import { useEffect, useState } from "react";
import Card from "@/components/Card";
import Money from "@/components/Money";
import Avatar from "@/components/Avatar";
import { Skeleton } from "@/components/Skeleton";
import { useCurrency } from "@/lib/currency";
import { GroupResponse } from "@/lib/groups";
import { BalanceResponse, ExpenseResponse, SettlementSuggestion } from "@/lib/expenses";
import { ActivityItem } from "@/lib/activity";
import { Chore, listChores, todayLocal } from "@/lib/chores";
import { ShoppingItem, listShoppingItems } from "@/lib/shopping";
import { groupFeatures, groupTypeLabel } from "@/lib/groupTypes";
import { choreSummary, expenseAttention, monthSpending, myMoney, shoppingSummary } from "@/lib/dashboard";
import { formatAmount, formatWhen } from "@/lib/format";

export type OverviewTarget = "expenses" | "settle" | "chores" | "shopping" | "activity";

interface OverviewTabProps {
  group: GroupResponse;
  currentUserId: string;
  expenses: ExpenseResponse[] | null;
  balances: BalanceResponse[] | null;
  settlements: SettlementSuggestion[] | null;
  activity: ActivityItem[] | null;
  onOpen: (tab: OverviewTarget) => void;
}

interface Attention {
  key: string;
  text: string;
  tab: OverviewTarget;
  urgent?: boolean;
}

function plural(n: number, one: string, many: string): string {
  return `${n} ${n === 1 ? one : many}`;
}

export default function OverviewTab({ group, currentUserId, expenses, balances, settlements, activity, onOpen }: OverviewTabProps) {
  const { symbol } = useCurrency();
  const features = groupFeatures(group.groupType);
  const [chores, setChores] = useState<Chore[] | null>(null);
  const [shopping, setShopping] = useState<ShoppingItem[] | null>(null);

  // The extra lists belong to the group type. If one can't be loaded the card is just left out.
  useEffect(() => {
    if (features.chores) listChores(group.id).then(setChores).catch(() => setChores([]));
    if (features.shopping) listShoppingItems(group.id).then(setShopping).catch(() => setShopping([]));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [group.id, group.groupType]);

  const loading = !expenses || !balances || !settlements || (features.chores && !chores) || (features.shopping && !shopping);
  if (loading) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-28 w-full" />
        <Skeleton className="h-40 w-full" />
        <Skeleton className="h-32 w-full" />
      </div>
    );
  }

  const money = myMoney(balances, settlements, currentUserId);
  const attention: Attention[] = [];

  const exp = expenseAttention(expenses, currentUserId);
  if (exp.toConfirm > 0) {
    attention.push({ key: "confirm", tab: "expenses", text: `${plural(exp.toConfirm, "expense is", "expenses are")} waiting for you to confirm` });
  }
  if (exp.disputedOnYours > 0) {
    attention.push({ key: "dispute", tab: "expenses", urgent: true, text: `${plural(exp.disputedOnYours, "expense you paid has", "expenses you paid have")} a disputed share` });
  }
  if (features.chores && chores) {
    const c = choreSummary(chores, currentUserId, todayLocal());
    if (c.overdueMine > 0) attention.push({ key: "chore-late", tab: "chores", urgent: true, text: `${plural(c.overdueMine, "of your chores is", "of your chores are")} overdue` });
    if (c.dueTodayMine > 0) attention.push({ key: "chore-today", tab: "chores", text: `${plural(c.dueTodayMine, "chore is", "chores are")} yours to do today` });
    const othersLate = c.overdue - c.overdueMine;
    if (othersLate > 0) attention.push({ key: "chore-others", tab: "chores", text: `${plural(othersLate, "chore is", "chores are")} overdue for others` });
  }
  if (features.shopping && shopping) {
    const s = shoppingSummary(shopping, currentUserId);
    if (s.mine > 0) attention.push({ key: "shop-mine", tab: "shopping", text: `${plural(s.mine, "item", "items")} on the shopping list for you to buy` });
  }

  const month = monthSpending(expenses);
  const settled = Math.abs(money.net) < 0.005;

  return (
    <div className="space-y-6">
      <div className="grid gap-6 lg:grid-cols-2 lg:items-start">
      <div className="space-y-6">
      {/* Your money */}
      <Card>
        <p className="font-sans text-sm font-medium text-ink-muted">Your balance in {group.name}</p>
        <p className="mt-1 font-sans text-3xl font-extrabold">
          {settled ? <span className="text-ink">All settled up</span> : <Money amount={money.net} showSign />}
        </p>
        {!settled && (
          <p className="mt-1 font-sans text-sm text-ink-muted">{money.net > 0 ? "You are owed this." : "You owe this."}</p>
        )}
        {(money.toPay.length > 0 || money.toReceive.length > 0) && (
          <ul className="mt-4 space-y-2">
            {money.toPay.map((s) => (
              <li key={`${s.toUserId}`} className="flex items-center justify-between gap-3 font-sans text-sm text-ink">
                <span>Pay {s.toUserName}</span>
                <Money amount={-s.amount} />
              </li>
            ))}
            {money.toReceive.map((s) => (
              <li key={`${s.fromUserId}`} className="flex items-center justify-between gap-3 font-sans text-sm text-ink">
                <span>{s.fromUserName} pays you</span>
                <Money amount={s.amount} />
              </li>
            ))}
          </ul>
        )}
        {!settled && (
          <button
            type="button"
            onClick={() => onOpen("settle")}
            className="touch-target mt-4 rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            Settle up →
          </button>
        )}
      </Card>

      {/* Needs attention */}
      <section aria-label="Needs your attention">
        <h2 className="mb-2 font-sans text-sm font-semibold text-ink">Needs your attention</h2>
        {attention.length === 0 ? (
          <Card className="!p-4">
            <p className="font-sans text-sm text-ink-muted">Nothing needs you right now.</p>
          </Card>
        ) : (
          <ul className="space-y-2">
            {attention.map((a) => (
              <li key={a.key}>
                <button
                  type="button"
                  onClick={() => onOpen(a.tab)}
                  className="flex min-h-11 w-full items-center justify-between gap-3 rounded-2xl border border-border bg-surface px-4 py-3 text-left font-sans text-sm text-ink transition-colors hover:border-primary/40 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
                >
                  <span className={a.urgent ? "font-semibold text-negative" : undefined}>{a.text}</span>
                  <span aria-hidden="true" className="text-ink-muted">→</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </section>

      </div>

      <div className="space-y-6">
      {/* This month */}
      <Card>
        <div className="flex items-baseline justify-between gap-3">
          <h2 className="font-sans text-sm font-semibold text-ink">This month</h2>
        </div>
        <p className="mt-1 font-sans text-2xl font-extrabold text-ink">
          {symbol}
          {formatAmount(month.total)}
        </p>
        <p className="font-sans text-sm text-ink-muted">spent across {plural(month.count, "expense", "expenses")}</p>
        {month.byPayer.length > 0 && (
          <ul className="mt-4 space-y-2">
            {month.byPayer.map((p) => (
              <li key={p.userId} className="flex items-center justify-between gap-3 font-sans text-sm">
                <span className="flex min-w-0 items-center gap-2 text-ink">
                  <Avatar name={p.name} size="sm" />
                  <span className="truncate">{p.userId === currentUserId ? "You" : p.name} paid</span>
                </span>
                <span className="font-semibold tabular-nums text-ink">
                  {symbol}
                  {formatAmount(p.amount)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {/* Household and travel extras */}
      {(features.chores || features.shopping) && (
        <div className="grid gap-4 sm:grid-cols-2">
          {features.chores && chores && (
            <button
              type="button"
              onClick={() => onOpen("chores")}
              className="rounded-2xl border border-border bg-surface p-4 text-left transition-colors hover:border-primary/40 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              <p className="font-sans text-sm font-semibold text-ink">Chores</p>
              {(() => {
                const c = choreSummary(chores, currentUserId, todayLocal());
                return (
                  <p className="mt-1 font-sans text-sm text-ink-muted">
                    {c.open === 0 ? "Nothing to do" : `${plural(c.open, "to do", "to do")}`}
                    {c.overdue > 0 && <span className="font-semibold text-negative">{` · ${c.overdue} overdue`}</span>}
                  </p>
                );
              })()}
            </button>
          )}
          {features.shopping && shopping && (
            <button
              type="button"
              onClick={() => onOpen("shopping")}
              className="rounded-2xl border border-border bg-surface p-4 text-left transition-colors hover:border-primary/40 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              <p className="font-sans text-sm font-semibold text-ink">Shopping list</p>
              <p className="mt-1 font-sans text-sm text-ink-muted">
                {shoppingSummary(shopping, currentUserId).open === 0
                  ? "Nothing to buy"
                  : `${shoppingSummary(shopping, currentUserId).open} to buy`}
              </p>
            </button>
          )}
        </div>
      )}

      </div>
      </div>

      {/* Recent activity */}
      <section aria-label="Recent activity">
        <div className="mb-2 flex items-center justify-between gap-3">
          <h2 className="font-sans text-sm font-semibold text-ink">Recent activity</h2>
          <button
            type="button"
            onClick={() => onOpen("activity")}
            className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            See all
          </button>
        </div>
        {!activity ? (
          <Skeleton className="h-16 w-full" />
        ) : activity.length === 0 ? (
          <Card className="!p-4">
            <p className="font-sans text-sm text-ink-muted">Nothing has happened yet.</p>
          </Card>
        ) : (
          <ul className="space-y-2">
            {activity.slice(0, 5).map((a) => (
              <li key={a.id} className="rounded-2xl border border-border bg-surface px-4 py-3 font-sans text-sm text-ink">
                <p className="break-words">{a.message}</p>
                <p className="mt-0.5 text-xs text-ink-muted">{formatWhen(a.occurredAt)}</p>
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );
}
