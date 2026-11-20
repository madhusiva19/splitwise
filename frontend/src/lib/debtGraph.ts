import { ExpenseResponse, SettlementResponse } from "./expenses";

export interface Debt {
  fromUserId: string;
  toUserId: string;
  amount: number;
}

function toCents(amount: number): number {
  return Math.round(amount * 100);
}

// Who actually owes whom before any simplification: every expense makes each non-paying
// participant owe the payer their share, recorded settlements pay that back, and a pair that
// owes each other both ways is netted to a single direction. This is the "before" picture;
// the backend's settlement suggestions are the simplified "after".
export function computePairwiseDebts(expenses: ExpenseResponse[], settlements: SettlementResponse[]): Debt[] {
  // owes.get(a)?.get(b) = cents that a owes b
  const owes = new Map<string, Map<string, number>>();
  function add(from: string, to: string, cents: number) {
    if (from === to || cents === 0) return;
    const row = owes.get(from) ?? new Map<string, number>();
    row.set(to, (row.get(to) ?? 0) + cents);
    owes.set(from, row);
  }

  for (const expense of expenses) {
    for (const share of expense.shares) {
      if (share.status === "DISPUTED") continue; // not counted until resolved, like the balances
      add(share.userId, expense.paidByUserId, toCents(share.shareAmount));
    }
  }
  for (const s of settlements) {
    add(s.fromUserId, s.toUserId, -toCents(s.amount));
  }

  const debts: Debt[] = [];
  const seen = new Set<string>();
  for (const [a, row] of owes) {
    for (const b of row.keys()) {
      const key = [a, b].sort().join("|");
      if (seen.has(key)) continue;
      seen.add(key);
      const net = (owes.get(a)?.get(b) ?? 0) - (owes.get(b)?.get(a) ?? 0);
      if (net > 0) debts.push({ fromUserId: a, toUserId: b, amount: net / 100 });
      else if (net < 0) debts.push({ fromUserId: b, toUserId: a, amount: -net / 100 });
    }
  }
  return debts.sort((x, y) => y.amount - x.amount);
}
