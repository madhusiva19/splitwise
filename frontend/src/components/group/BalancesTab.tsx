"use client";

import { useMemo, useState } from "react";
import Card from "@/components/Card";
import Money from "@/components/Money";
import EmptyState from "@/components/EmptyState";
import ErrorBanner from "@/components/ErrorBanner";
import { CardListSkeleton } from "@/components/Skeleton";
import { downloadCsv } from "@/lib/csv";
import { useCurrency } from "@/lib/currency";
import DebtDiagram from "@/components/group/DebtDiagram";
import Icon3D from "@/components/Icon3D";
import { BalanceResponse, ExpenseResponse, SettlementSuggestion } from "@/lib/expenses";
import { downloadGroupSummaryPdf, GroupMember } from "@/lib/groups";
import { formatAmount } from "@/lib/format";

interface BalancesTabProps {
  groupId: string;
  groupName: string;
  balances: BalanceResponse[] | null;
  currentUserId: string;
  members: GroupMember[];
  expenses: ExpenseResponse[] | null;
  suggestions: SettlementSuggestion[] | null;
}

export default function BalancesTab({
  groupId,
  groupName,
  balances,
  currentUserId,
  members,
  expenses,
  suggestions,
}: BalancesTabProps) {
  const { code, symbol } = useCurrency();
  const [exportingPdf, setExportingPdf] = useState(false);
  const [pdfError, setPdfError] = useState<string | null>(null);

  const balanceSummary = useMemo(() => {
    if (!balances) return null;
    const mine = balances.find((b) => b.userId === currentUserId);
    return mine ? mine.netBalance : 0;
  }, [balances, currentUserId]);

  const sortedBalances = useMemo(() => {
    if (!balances) return null;
    return [...balances].sort((a, b) => Math.abs(b.netBalance) - Math.abs(a.netBalance));
  }, [balances]);

  function handleExportCsv() {
    if (!balances) return;

    const rows = balances.map((b) => {
      const status =
        b.netBalance > 0.004
          ? `is owed ${symbol}${formatAmount(b.netBalance)}`
          : b.netBalance < -0.004
          ? `owes ${symbol}${formatAmount(Math.abs(b.netBalance))}`
          : "settled up";
      return [b.userName, b.netBalance.toFixed(2), status];
    });

    const safeName = groupName.trim().replace(/[^a-z0-9]+/gi, "-").replace(/^-+|-+$/g, "") || "group";
    downloadCsv(`${safeName}-balances.csv`, ["Member", `Net balance (${code})`, "Status"], rows);
  }

  async function handleExportPdf() {
    setPdfError(null);
    setExportingPdf(true);
    try {
      await downloadGroupSummaryPdf(groupId);
    } catch (err) {
      setPdfError(err instanceof Error ? err.message : "Failed to export PDF");
    } finally {
      setExportingPdf(false);
    }
  }

  return (
    <div>
      {balances !== null && balances.length > 0 && (
        <>
          {balanceSummary !== null && Math.abs(balanceSummary) > 0.004 && (
            <div
              className={`mb-4 flex items-center gap-3 rounded-2xl px-4 py-3.5 ${
                balanceSummary > 0 ? "bg-positive/10" : "bg-negative/10"
              }`}
            >
              <Icon3D name="coin" size={40} idle />
              <p className="font-sans text-sm text-ink">
                {balanceSummary > 0 ? (
                  <>
                    Overall, you&rsquo;re owed{" "}
                    <span className="font-semibold text-positive">
                      {symbol}{formatAmount(balanceSummary)}
                    </span>
                  </>
                ) : (
                  <>
                    Overall, you owe{" "}
                    <span className="font-semibold text-negative">{symbol}{formatAmount(Math.abs(balanceSummary))}</span>
                  </>
                )}
              </p>
            </div>
          )}

          <div className="mb-4 flex items-center justify-end gap-4">
            <button
              type="button"
              onClick={handleExportCsv}
              className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              Export CSV
            </button>
            <button
              type="button"
              onClick={handleExportPdf}
              disabled={exportingPdf}
              className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:cursor-wait disabled:opacity-60"
            >
              {exportingPdf ? "Preparing PDF…" : "Export PDF summary"}
            </button>
          </div>
          {pdfError && <ErrorBanner className="mb-4" message={pdfError} />}

          <DebtDiagram groupId={groupId} members={members} expenses={expenses} balances={balances} suggestions={suggestions} />
        </>
      )}

      {balances === null ? (
        <CardListSkeleton count={3} />
      ) : balances.length === 0 ? (
        <EmptyState title="No balances yet" hint="Balances appear once expenses are added." />
      ) : (
        <ul className="space-y-3">
          {sortedBalances!.map((b) => {
            const isSettled = Math.abs(b.netBalance) < 0.004;
            return (
              <li key={b.userId}>
                <Card
                  className={`border-l-[3px] ${
                    isSettled
                      ? "border-l-border"
                      : b.netBalance > 0
                      ? "border-l-positive"
                      : "border-l-negative"
                  }`}
                >
                  <div className="flex items-center justify-between gap-3">
                    <div>
                      <span className="block font-sans text-sm font-medium text-ink">{b.userName}</span>
                      <span className="block font-sans text-xs text-ink-muted">
                        {isSettled ? "Settled up" : b.netBalance > 0 ? "Is owed" : "Owes"}
                      </span>
                      {b.disputedAmount > 0.004 && (
                        <span className="mt-0.5 block font-sans text-xs text-negative">
                          {symbol}{formatAmount(b.disputedAmount)} in dispute, not counted
                        </span>
                      )}
                    </div>
                    <Money amount={b.netBalance} showSign />
                  </div>
                </Card>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
