"use client";

import { useEffect, useState, FormEvent } from "react";
import { useRouter } from "next/navigation";
import Link from "next/link";
import Card from "@/components/Card";
import Field from "@/components/Field";
import PageShell from "@/components/PageShell";
import EmptyState from "@/components/EmptyState";
import Icon3D from "@/components/Icon3D";
import ErrorBanner from "@/components/ErrorBanner";
import Button from "@/components/Button";
import { CardListSkeleton } from "@/components/Skeleton";
import { SUPPORTED_CURRENCIES } from "@/lib/currency";
import { createGroup, listGroups, GroupSummaryResponse } from "@/lib/groups";
import SegmentedControl from "@/components/SegmentedControl";
import { GROUP_TYPES, GroupType, groupTypeHint, groupTypeLabel } from "@/lib/groupTypes";
import { getCurrentUser } from "@/lib/auth";
import Avatar from "@/components/Avatar";
import { formatAmount, formatToday, greeting } from "@/lib/format";
import { isSettled, totalsByCurrency } from "@/lib/homeSummary";

const TYPE_ICON: Record<GroupType, string> = { FRIENDS: "👥", HOUSEHOLD: "🏠", TRAVEL: "✈️" };
// Literal class names, so Tailwind's scanner finds them. Each group type gets its own colour.
const TYPE_STYLE: Record<GroupType, { edge: string; tile: string }> = {
  FRIENDS: { edge: "border-l-positive", tile: "bg-positive/15" },
  HOUSEHOLD: { edge: "border-l-primary", tile: "bg-primary-soft" },
  TRAVEL: { edge: "border-l-accent", tile: "bg-accent-soft" },
};

export default function HomePage() {
  const router = useRouter();
  const [name, setName] = useState<string | null>(null);
  const [groups, setGroups] = useState<GroupSummaryResponse[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [showForm, setShowForm] = useState(false);
  const [groupName, setGroupName] = useState("");
  const [groupCurrency, setGroupCurrency] = useState("LKR");
  const [groupType, setGroupType] = useState<GroupType>("FRIENDS");
  const [creating, setCreating] = useState(false);
  const [createError, setCreateError] = useState<string | null>(null);

  useEffect(() => {
    getCurrentUser()
      .then((me) => {
        if (!me) {
          router.replace("/login");
          return;
        }
        setName(me.name);
        refreshGroups();
      })
      .catch((err) => setLoadError(err instanceof Error ? err.message : "Failed to load your account"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [router]);

  async function refreshGroups() {
    setLoadError(null);
    try {
      const data = await listGroups();
      setGroups(data);
    } catch (err) {
      setLoadError(err instanceof Error ? err.message : "Failed to load groups");
    }
  }

  async function handleCreateGroup(e: FormEvent) {
    e.preventDefault();
    setCreateError(null);
    setCreating(true);

    try {
      await createGroup(groupName, groupCurrency, groupType);
      setGroupName("");
      setGroupCurrency("LKR");
      setGroupType("FRIENDS");
      setShowForm(false);
      await refreshGroups();
    } catch (err) {
      setCreateError(err instanceof Error ? err.message : "Failed to create group");
    } finally {
      setCreating(false);
    }
  }

  if (!name) return null;

  return (
    <PageShell>
      <header className="mb-8">
        <p className="font-sans text-sm text-ink-muted">{formatToday()}</p>
        <h1 className="font-sans text-2xl font-extrabold text-ink sm:text-3xl">
          {greeting()}, {name.split(" ")[0]}
        </h1>
        {groups && groups.length > 0 && (
          <p className="mt-1 font-sans text-sm text-ink-muted">{standingLine(groups)}</p>
        )}
      </header>

      {groups && groups.length > 0 && <BalanceHero groups={groups} />}

      <div className="mb-4 flex items-center justify-between gap-3">
        <h2 className="font-sans text-sm font-semibold text-ink">
          Your Groups
        </h2>
        <button
          type="button"
          onClick={() => setShowForm((s) => !s)}
          className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
        >
          {showForm ? "Cancel" : "+ New Group"}
        </button>
      </div>

      {showForm && (
        <Card className="mb-6">
          <form onSubmit={handleCreateGroup} className="space-y-4" noValidate>
            <Field
              label="Group name"
              type="text"
              value={groupName}
              onChange={setGroupName}
              placeholder="Goa Trip"
              required
            />

            <div>
              <SegmentedControl
                label="What is it for?"
                options={GROUP_TYPES.map((t) => ({ value: t.value, label: t.label }))}
                value={groupType}
                onChange={setGroupType}
              />
              <p className="mt-1.5 font-sans text-xs text-ink-muted">{groupTypeHint(groupType)}</p>
            </div>

            <label className="block">
              <span className="block font-sans text-sm font-medium text-ink-muted">Currency</span>
              <select
                value={groupCurrency}
                onChange={(e) => setGroupCurrency(e.target.value)}
                className="mt-1.5 w-full rounded-xl border border-transparent bg-surface-muted px-4 py-2.5 font-sans text-ink outline-none transition-colors focus:border-primary focus:ring-2 focus:ring-primary/20"
              >
                {SUPPORTED_CURRENCIES.map((c) => (
                  <option key={c.code} value={c.code}>
                    {c.code} — {c.label} ({c.symbol})
                  </option>
                ))}
              </select>
            </label>

            {createError && <ErrorBanner message={createError} />}

            <Button type="submit" fullWidth loading={creating} loadingLabel="Saving…">
              Create group
            </Button>
          </form>
        </Card>
      )}

      {loadError && <ErrorBanner className="mb-4" message={loadError} />}

      {groups === null ? (
        <CardListSkeleton count={3} />
      ) : groups.length === 0 ? (
        <EmptyState
          title="No groups yet"
          hint="Create a group above to start splitting expenses with friends."
          icon={<Icon3D name="coin" size={64} idle />}
        />
      ) : (
        <ul className="grid gap-3 md:grid-cols-2">
          {groups.map((group) => (
            <li key={group.id}>
              <Link
                href={`/groups/${group.id}`}
                className="block rounded-2xl focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
              >
                <Card className={`h-full border-l-4 ${(TYPE_STYLE[group.groupType] ?? TYPE_STYLE.FRIENDS).edge} transition-all hover:-translate-y-0.5 hover:border-primary/40 hover:shadow-md`}>
                  <div className="flex items-start gap-3">
                    <span
                      aria-hidden="true"
                      className={`flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl text-xl ${(TYPE_STYLE[group.groupType] ?? TYPE_STYLE.FRIENDS).tile}`}
                    >
                      {TYPE_ICON[group.groupType] ?? TYPE_ICON.FRIENDS}
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate font-sans text-base font-semibold text-ink">{group.name}</p>
                      <p className="font-sans text-xs text-ink-muted">
                        {groupTypeLabel(group.groupType)} · {group.memberCount}{" "}
                        {group.memberCount === 1 ? "member" : "members"} · {group.currency}
                      </p>
                    </div>
                  </div>
                  <div className="mt-4 flex items-end justify-between gap-3">
                    <div className="flex -space-x-1">
                      {group.memberNames.slice(0, 4).map((n, i) => (
                        <span key={`${n}-${i}`} className="rounded-full bg-surface ring-2 ring-surface">
                          <Avatar name={n} size="sm" />
                        </span>
                      ))}
                      {group.memberNames.length > 4 && (
                        <span className="flex h-7 min-w-7 items-center justify-center rounded-full bg-surface-muted px-1.5 font-sans text-[11px] font-semibold text-ink-muted ring-2 ring-surface">
                          +{group.memberNames.length - 4}
                        </span>
                      )}
                    </div>
                    <BalanceLine balance={group.yourBalance} symbol={group.currencySymbol} />
                  </div>
                </Card>
              </Link>
            </li>
          ))}
        </ul>
      )}
    </PageShell>
  );
}

function BalanceLine({ balance, symbol }: { balance: number; symbol: string }) {
  if (isSettled(balance)) {
    return <span className="font-sans text-sm font-medium text-ink-muted">Settled up</span>;
  }
  const owed = balance > 0;
  return (
    <span className="text-right">
      <span className="block font-sans text-[11px] text-ink-muted">{owed ? "you are owed" : "you owe"}</span>
      <span
        className={`font-sans text-base font-bold tabular-nums ${owed ? "text-positive" : "text-negative"}`}
      >
        {symbol}
        {formatAmount(Math.abs(balance))}
      </span>
    </span>
  );
}

// The "how do I stand overall" card. One row per currency, because amounts in different
// currencies can't be added together.
function BalanceHero({ groups }: { groups: GroupSummaryResponse[] }) {
  const totals = totalsByCurrency(groups);
  return (
    <section
      aria-label="Your overall balance"
      className="mb-8 overflow-hidden rounded-3xl bg-gradient-to-br from-primary to-[rgb(var(--color-primary-edge))] p-5 text-on-primary shadow-lg sm:p-6"
    >
      <p className="font-sans text-sm opacity-80">Overall</p>
      {totals.length === 0 ? (
        <p className="mt-1 font-sans text-2xl font-extrabold">You&apos;re all settled up 🎉</p>
      ) : (
        <div className="mt-2 space-y-4">
          {totals.map((t) => {
            const net = t.owed - t.owe;
            return (
              <div key={t.currency}>
                <p className="font-sans text-3xl font-extrabold tabular-nums sm:text-4xl">
                  {isSettled(net) ? "Even" : net > 0 ? "You are owed " : "You owe "}
                  {!isSettled(net) && `${t.symbol}${formatAmount(Math.abs(net))}`}
                </p>
                <div className="mt-2 flex flex-wrap gap-2 font-sans text-sm">
                  <span className="rounded-full bg-white/15 px-3 py-1">
                    Owed to you {t.symbol}
                    {formatAmount(t.owed)}
                  </span>
                  <span className="rounded-full bg-white/15 px-3 py-1">
                    You owe {t.symbol}
                    {formatAmount(t.owe)}
                  </span>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </section>
  );
}

// One plain sentence about where you stand, from the same numbers as the cards.
function standingLine(groups: GroupSummaryResponse[]): string {
  const owedIn = groups.filter((g) => !isSettled(g.yourBalance) && g.yourBalance > 0).length;
  const oweIn = groups.filter((g) => !isSettled(g.yourBalance) && g.yourBalance < 0).length;
  if (owedIn === 0 && oweIn === 0) return "Everything is settled up.";
  const groupsWord = (n: number) => `${n} ${n === 1 ? "group" : "groups"}`;
  if (owedIn && oweIn) return `You're owed in ${groupsWord(owedIn)} and owe in ${groupsWord(oweIn)}.`;
  return owedIn ? `You're owed in ${groupsWord(owedIn)}.` : `You owe in ${groupsWord(oweIn)}.`;
}
