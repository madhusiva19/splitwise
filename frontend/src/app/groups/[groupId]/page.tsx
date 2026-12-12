"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter, useParams } from "next/navigation";
import Link from "next/link";
import PageShell from "@/components/PageShell";
import ErrorBanner from "@/components/ErrorBanner";
import { Skeleton, CardListSkeleton } from "@/components/Skeleton";
import ActivityFeed from "@/components/ActivityFeed";
import Icon3D, { Icon3DName } from "@/components/Icon3D";
import GroupHeader from "@/components/group/GroupHeader";
import ExpensesTab from "@/components/group/ExpensesTab";
import BalancesTab from "@/components/group/BalancesTab";
import SettleTab from "@/components/group/SettleTab";
import RecurringTab from "@/components/group/RecurringTab";
import ShoppingTab from "@/components/group/ShoppingTab";
import ChoresTab from "@/components/group/ChoresTab";
import OverviewTab from "@/components/group/OverviewTab";
import { groupFeatures } from "@/lib/groupTypes";
import { getGroup, GroupResponse } from "@/lib/groups";
import { getCurrentUser } from "@/lib/auth";
import { CurrencyContext } from "@/lib/currency";
import {
  listExpenses,
  getBalances,
  getSettlementSuggestions,
  getCategoryBreakdown,
  getSpendingTrend,
  ExpenseResponse,
  BalanceResponse,
  SettlementSuggestion,
  CategoryBreakdown,
  SpendingTrendResponse,
} from "@/lib/expenses";
import {
  listRecurringExpenses,
  RecurringExpenseResponse,
} from "@/lib/recurringExpenses";
import { getGroupActivity, ActivityItem } from "@/lib/activity";

const TAB_ICONS: Record<string, Icon3DName> = {
  overview: "bell",
  expenses: "receipt",
  balances: "pie",
  settle: "coin",
  recurring: "repeat",
  shopping: "receipt",
  chores: "shield",
  activity: "clock",
};

type Tab = "overview" | "expenses" | "balances" | "settle" | "recurring" | "chores" | "shopping" | "activity";

export default function GroupDetailPage() {
  const router = useRouter();
  const params = useParams();
  const groupId = params.groupId as string;

  const [group, setGroup] = useState<GroupResponse | null>(null);
  const [expenses, setExpenses] = useState<ExpenseResponse[] | null>(null);
  const [balances, setBalances] = useState<BalanceResponse[] | null>(null);
  const [settlements, setSettlements] = useState<SettlementSuggestion[] | null>(null);
  const [categoryBreakdown, setCategoryBreakdown] = useState<CategoryBreakdown[] | null>(null);
  const [spendingTrend, setSpendingTrend] = useState<SpendingTrendResponse | null>(null);
  const [recurringExpenses, setRecurringExpenses] = useState<RecurringExpenseResponse[] | null>(null);
  const [activity, setActivity] = useState<ActivityItem[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [tab, setTab] = useState<Tab>("overview");
  const tabBarRef = useRef<HTMLElement>(null);

  // On a phone not every tab fits: keep the chosen one in view.
  useEffect(() => {
    tabBarRef.current
      ?.querySelector('[aria-current="page"]')
      ?.scrollIntoView({ inline: "center", block: "nearest", behavior: "smooth" });
  }, [tab, group]);
  const [currentUserId, setCurrentUserId] = useState("");
  // Set by "Add as expense" on the shopping list; the Expenses tab opens its form with it.
  const [expenseDraft, setExpenseDraft] = useState<string | null>(null);

  useEffect(() => {
    // Who-am-I first, so a logged-out visit redirects once instead of firing eight requests
    // that would each hit 401.
    getCurrentUser()
      .then((me) => {
        if (!me) {
          router.replace("/login");
          return;
        }
        setCurrentUserId(me.userId);
        if (groupId) loadAll();
      })
      .catch((err) => setLoadError(err instanceof Error ? err.message : "Failed to load your account"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [router, groupId]);

  async function loadAll() {
    try {
      const [g, e, b, s, c, t, r, a] = await Promise.all([
        getGroup(groupId),
        listExpenses(groupId),
        getBalances(groupId),
        getSettlementSuggestions(groupId),
        getCategoryBreakdown(groupId),
        getSpendingTrend(groupId),
        listRecurringExpenses(groupId),
        getGroupActivity(groupId),
      ]);
      setGroup(g);
      setExpenses(e);
      setBalances(b);
      setSettlements(s);
      setCategoryBreakdown(c);
      setSpendingTrend(t);
      setRecurringExpenses(r);
      setActivity(a);
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : "Failed to load group");
    }
  }

  // Shared by ExpensesTab (after add/edit/delete) — everything derived from expenses needs
  // to be refetched together so the balances/settlements/category chart update in lockstep.
  async function refreshAfterExpenseChange() {
    const [b, s, c, t, a] = await Promise.all([
      getBalances(groupId),
      getSettlementSuggestions(groupId),
      getCategoryBreakdown(groupId),
      getSpendingTrend(groupId),
      getGroupActivity(groupId),
    ]);
    setBalances(b);
    setSettlements(s);
    setCategoryBreakdown(c);
    setSpendingTrend(t);
    setActivity(a);
  }

  // Used by SettleTab after recording a settlement — no category breakdown involved, since
  // settlements don't change what was spent, only who's paid up.
  async function refreshAfterSettlement() {
    const [b, s, a] = await Promise.all([
      getBalances(groupId),
      getSettlementSuggestions(groupId),
      getGroupActivity(groupId),
    ]);
    setBalances(b);
    setSettlements(s);
    setActivity(a);
  }

  function handleRecurringExpenseCreated(template: RecurringExpenseResponse) {
    setRecurringExpenses((prev) => (prev ? [template, ...prev] : [template]));
  }

  function handleRecurringExpenseDeactivated(templateId: string) {
    setRecurringExpenses((prev) => (prev ? prev.filter((t) => t.id !== templateId) : prev));
  }

  if (!group) {
    return (
      <PageShell>
        {loadError ? (
          <ErrorBanner message={loadError} />
        ) : (
          <div className="space-y-4">
            <Skeleton className="h-8 w-1/2" />
            <Skeleton className="h-4 w-1/3" />
            <CardListSkeleton count={3} />
          </div>
        )}
      </PageShell>
    );
  }

  return (
    <CurrencyContext.Provider value={{ code: group.currency, symbol: group.currencySymbol }}>
    <PageShell>
      <Link
        href="/"
        className="mb-6 inline-flex items-center gap-1 rounded-full font-sans text-sm text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
      >
        ← Your groups
      </Link>

      <GroupHeader
        groupId={groupId}
        group={group}
        currentUserId={currentUserId}
        onGroupUpdated={setGroup}
        onMemberAdded={() => {
          getGroupActivity(groupId).then(setActivity).catch(() => {});
        }}
      />

      {loadError && <ErrorBanner className="mb-4" message={loadError} />}

      <div className="relative -mx-4 mb-6">
      <nav ref={tabBarRef} className="overflow-x-auto px-4 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden">
        <div className="inline-flex gap-1 whitespace-nowrap rounded-full border border-border bg-surface-muted p-1 font-sans text-sm">
          {(["overview", "expenses", "balances", "settle", "recurring", ...(groupFeatures(group.groupType).chores ? ["chores"] : []), ...(groupFeatures(group.groupType).shopping ? ["shopping"] : []), "activity"] as Tab[]).map((t) => (
            <button
              key={t}
              type="button"
              onClick={() => setTab(t)}
              className={`inline-flex items-center gap-1.5 rounded-full py-1.5 pl-2.5 pr-3.5 font-semibold transition-colors focus-visible:relative focus-visible:z-10 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary ${
                tab === t ? "bg-primary text-on-primary" : "text-ink-muted hover:text-ink"
              }`}
              aria-current={tab === t ? "page" : undefined}
            >
              <Icon3D name={TAB_ICONS[t]} size={20} />
              {t === "overview"
                ? "Overview"
                : t === "expenses"
                ? "Expenses"
                : t === "balances"
                ? "Balances"
                : t === "settle"
                ? "Settle up"
                : t === "recurring"
                ? "Recurring"
                : t === "chores"
                ? "Chores"
                : t === "shopping"
                ? "Shopping"
                : "Activity"}
            </button>
          ))}
        </div>
      </nav>
      {/* Fades the right edge on phones, so it is clear that more tabs are off-screen. */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-y-0 right-0 w-10 sm:hidden"
        style={{ background: "linear-gradient(to left, rgb(var(--color-bg)), rgb(var(--color-bg) / 0))" }}
      />
      </div>

      {tab === "overview" && (
        <OverviewTab
          group={group}
          currentUserId={currentUserId}
          expenses={expenses}
          balances={balances}
          settlements={settlements}
          activity={activity}
          onOpen={setTab}
        />
      )}

      {tab === "expenses" && (
        <ExpensesTab
          groupId={groupId}
          members={group.members}
          expenses={expenses}
          categoryBreakdown={categoryBreakdown}
          spendingTrend={spendingTrend}
          currentUserId={currentUserId}
          draftDescription={expenseDraft}
          onDraftUsed={() => setExpenseDraft(null)}
          onExpensesChanged={setExpenses}
          onDerivedDataChanged={refreshAfterExpenseChange}
        />
      )}

      {tab === "balances" && (
        <BalancesTab
          groupId={groupId}
          groupName={group.name}
          balances={balances}
          currentUserId={currentUserId}
          members={group.members}
          expenses={expenses}
          suggestions={settlements}
        />
      )}

      {tab === "settle" && (
        <SettleTab
          groupId={groupId}
          settlements={settlements}
          currentUserId={currentUserId}
          onSettled={refreshAfterSettlement}
        />
      )}

      {tab === "recurring" && (
        <RecurringTab
          groupId={groupId}
          members={group.members}
          templates={recurringExpenses}
          currentUserId={currentUserId}
          onCreated={handleRecurringExpenseCreated}
          onDeactivated={handleRecurringExpenseDeactivated}
        />
      )}

      {tab === "chores" && groupFeatures(group.groupType).chores && (
        <ChoresTab groupId={groupId} members={group.members} currentUserId={currentUserId} />
      )}

      {tab === "shopping" && groupFeatures(group.groupType).shopping && (
        <ShoppingTab
          groupId={groupId}
          members={group.members}
          currentUserId={currentUserId}
          onAddAsExpense={(description) => {
            setExpenseDraft(description);
            setTab("expenses");
          }}
        />
      )}

      {tab === "activity" && <ActivityFeed items={activity} />}
    </PageShell>
    </CurrencyContext.Provider>
  );
}
