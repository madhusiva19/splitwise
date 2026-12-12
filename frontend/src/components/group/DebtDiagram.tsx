"use client";

import { useEffect, useMemo, useState } from "react";
import Avatar from "@/components/Avatar";
import Card from "@/components/Card";
import SegmentedControl from "@/components/SegmentedControl";
import { useCurrency } from "@/lib/currency";
import { computePairwiseDebts, Debt } from "@/lib/debtGraph";
import {
  BalanceResponse,
  ExpenseResponse,
  listSettlements,
  SettlementResponse,
  SettlementSuggestion,
} from "@/lib/expenses";
import { GroupMember } from "@/lib/groups";
import { formatAmount } from "@/lib/format";

type View = "after" | "before";

interface DebtDiagramProps {
  groupId: string;
  members: GroupMember[];
  expenses: ExpenseResponse[] | null;
  balances: BalanceResponse[] | null;
  suggestions: SettlementSuggestion[] | null;
}

const WIDTH = 440;
const HEIGHT = 340;
const CX = WIDTH / 2;
const CY = HEIGHT / 2;
const NODE_R = 22;

function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return "?";
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

function shortName(name: string): string {
  return name.length > 12 ? `${name.slice(0, 11)}…` : name;
}

// Who owes whom, drawn as arrows between the group's members. "After" is the backend's
// simplified settle-up plan (the fewest payments that clear everyone); "before" is every
// real pairwise debt from the expenses, less what has already been paid back.
export default function DebtDiagram({ groupId, members, expenses, balances, suggestions }: DebtDiagramProps) {
  const { symbol } = useCurrency();
  const [view, setView] = useState<View>("after");
  const [recorded, setRecorded] = useState<SettlementResponse[] | null>(null);

  // Refetched when balances change, which is what happens after a settlement is recorded.
  useEffect(() => {
    listSettlements(groupId)
      .then(setRecorded)
      .catch(() => setRecorded(null));
  }, [groupId, balances]);

  const beforeDebts = useMemo<Debt[] | null>(
    () => (expenses && recorded ? computePairwiseDebts(expenses, recorded) : null),
    [expenses, recorded]
  );
  const afterDebts = useMemo<Debt[] | null>(
    () =>
      suggestions
        ? suggestions.map((s) => ({ fromUserId: s.fromUserId, toUserId: s.toUserId, amount: s.amount }))
        : null,
    [suggestions]
  );

  const debts = (view === "before" ? beforeDebts : afterDebts) ?? [];
  const netById = useMemo(() => new Map((balances ?? []).map((b) => [b.userId, b.netBalance])), [balances]);

  const nodes = useMemo(() => {
    // Only show people who are in a debt in either view, so a big group where most are settled
    // doesn't turn into a ring of unconnected dots.
    const involved = new Set<string>();
    [...(beforeDebts ?? []), ...(afterDebts ?? [])].forEach((d) => {
      involved.add(d.fromUserId);
      involved.add(d.toUserId);
    });
    const list = members.filter((m) => involved.has(m.userId));
    const radius = Math.min(CX, CY) - NODE_R - 38;
    return list.map((m, i) => {
      const angle = -Math.PI / 2 + (2 * Math.PI * i) / list.length;
      return { member: m, x: CX + radius * Math.cos(angle), y: CY + radius * Math.sin(angle) };
    });
  }, [members, beforeDebts, afterDebts]);

  const nodeById = new Map(nodes.map((n) => [n.member.userId, n]));
  const nameOf = (id: string) => members.find((m) => m.userId === id)?.name ?? "Someone";
  const maxAmount = Math.max(1, ...debts.map((d) => d.amount));

  const loading = expenses === null || balances === null || suggestions === null;
  if (loading) return null;
  if (nodes.length === 0) {
    return (
      <Card className="mb-6">
        <p className="font-sans text-sm text-ink-muted">Everyone is settled up. Nothing to draw.</p>
      </Card>
    );
  }

  const summary = `${debts.length} ${debts.length === 1 ? "payment" : "payments"} ${
    view === "before" ? "owed between members" : "to settle everything"
  }`;

  return (
    <Card className="mb-6">
      <div className="mb-3 flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="font-sans text-sm font-semibold text-ink">Who owes whom</h2>
          <p className="mt-0.5 font-sans text-xs text-ink-muted" aria-live="polite">
            {view === "after"
              ? `Simplified: ${summary}.`
              : `Before simplifying: ${summary}.`}
            {beforeDebts && afterDebts && beforeDebts.length > afterDebts.length && view === "after"
              ? ` Down from ${beforeDebts.length}.`
              : ""}
          </p>
        </div>
        <SegmentedControl
          label="Debt view"
          options={[
            { value: "after", label: "Simplified" },
            { value: "before", label: "Before" },
          ]}
          value={view}
          onChange={setView}
        />
      </div>

      <svg
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        className="mx-auto hidden h-auto w-full max-w-[440px] sm:block"
        role="img"
        aria-label={`Diagram of who owes whom. ${summary}. The same information is listed below.`}
      >
        <defs>
          {/* userSpaceOnUse keeps every arrowhead the same size, however thick its line is. */}
          <marker
            id="debt-arrow"
            viewBox="0 0 10 10"
            refX="8"
            refY="5"
            markerUnits="userSpaceOnUse"
            markerWidth="12"
            markerHeight="12"
            orient="auto-start-reverse"
            className="text-primary"
          >
            <path d="M0 0 L10 5 L0 10 z" fill="currentColor" />
          </marker>
        </defs>

        {debts.map((d) => {
          const from = nodeById.get(d.fromUserId);
          const to = nodeById.get(d.toUserId);
          if (!from || !to) return null;
          const dx = to.x - from.x;
          const dy = to.y - from.y;
          const len = Math.hypot(dx, dy) || 1;
          const ux = dx / len;
          const uy = dy / len;
          // Stop at the node edge (a little further on the arrow end, for the arrowhead).
          const x1 = from.x + ux * NODE_R;
          const y1 = from.y + uy * NODE_R;
          const x2 = to.x - ux * (NODE_R + 3);
          const y2 = to.y - uy * (NODE_R + 3);
          const mx = (x1 + x2) / 2;
          const my = (y1 + y2) / 2;
          const label = `${symbol}${formatAmount(d.amount)}`;
          const labelW = label.length * 7.6 + 12;
          return (
            <g key={`${d.fromUserId}-${d.toUserId}`} className="text-primary">
              <line
                x1={x1}
                y1={y1}
                x2={x2}
                y2={y2}
                stroke="currentColor"
                strokeWidth={1.5 + (d.amount / maxAmount) * 3}
                strokeLinecap="round"
                opacity={0.75}
                markerEnd="url(#debt-arrow)"
              />
              <rect
                x={mx - labelW / 2}
                y={my - 9}
                width={labelW}
                height={18}
                rx={9}
                className="fill-surface stroke-border"
              />
              <text x={mx} y={my + 4} textAnchor="middle" className="fill-ink font-sans text-[13px] font-semibold">
                {label}
              </text>
            </g>
          );
        })}

        {nodes.map(({ member, x, y }) => {
          const net = netById.get(member.userId) ?? 0;
          const tone = net > 0.004 ? "text-positive" : net < -0.004 ? "text-negative" : "text-ink-muted";
          return (
            <g key={member.userId} className={tone}>
              <circle cx={x} cy={y} r={NODE_R} className="fill-surface" stroke="currentColor" strokeWidth={2} />
              <text x={x} y={y + 4} textAnchor="middle" className="fill-ink font-sans text-[13px] font-bold">
                {initials(member.name)}
              </text>
              {/* The name goes on the outer side of the circle: arrows run towards the middle, so
                  a name above the top half (or below the bottom half) is never crossed by one. */}
              <text
                x={x}
                y={y < CY - 4 ? y - NODE_R - 7 : y + NODE_R + 14}
                textAnchor="middle"
                className="fill-ink-muted font-sans text-[13px]"
              >
                {shortName(member.name)}
              </text>
            </g>
          );
        })}
      </svg>

      <p className="mt-1 hidden font-sans text-xs text-ink-muted sm:block">
        <span className="text-positive">Green</span> is owed money, <span className="text-negative">red</span> owes
        money. An arrow points to who gets paid.
      </p>

      {debts.length > 0 && (
        <>
          {/* Phones: the diagram is too small to read, so each payment is a card instead. */}
          <ul className="mt-1 space-y-2 sm:hidden" aria-label="Who pays whom">
            {debts.map((d) => (
              <li
                key={`${d.fromUserId}-${d.toUserId}`}
                className="flex items-center gap-3 rounded-2xl bg-surface-muted p-3"
              >
                <span className="flex shrink-0 items-center">
                  <Avatar name={nameOf(d.fromUserId)} size="md" />
                  <span aria-hidden="true" className="px-1 font-sans text-sm text-ink-muted">
                    →
                  </span>
                  <Avatar name={nameOf(d.toUserId)} size="md" />
                </span>
                <span className="min-w-0 flex-1 font-sans text-sm text-ink">
                  <span className="font-semibold">{nameOf(d.fromUserId)}</span> pays{" "}
                  <span className="font-semibold">{nameOf(d.toUserId)}</span>
                </span>
                <span className="shrink-0 font-sans text-sm font-bold tabular-nums text-ink">
                  {symbol}
                  {formatAmount(d.amount)}
                </span>
              </li>
            ))}
          </ul>

          {/* Wider screens: the same information as plain text, under the diagram. */}
          <ul className="mt-3 hidden space-y-1 border-t border-border pt-3 sm:block" aria-label="Debts as a list">
            {debts.map((d) => (
              <li key={`${d.fromUserId}-${d.toUserId}`} className="font-sans text-sm text-ink">
                {nameOf(d.fromUserId)} pays {nameOf(d.toUserId)}{" "}
                <span className="font-semibold tabular-nums">
                  {symbol}
                  {formatAmount(d.amount)}
                </span>
              </li>
            ))}
          </ul>
        </>
      )}
    </Card>
  );
}
