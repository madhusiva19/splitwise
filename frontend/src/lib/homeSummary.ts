import type { GroupSummaryResponse } from "./groups";

export interface CurrencyTotals {
  currency: string;
  symbol: string;
  owed: number; // what others owe you, across groups
  owe: number; // what you owe others, across groups
}

// Below this a balance is rounding dust, not money.
const EPSILON = 0.005;

export function isSettled(balance: number): boolean {
  return Math.abs(balance) < EPSILON;
}

/**
 * Adds up your position across all groups. Currencies are never mixed: Rs.100 and $100 are
 * different amounts, so each currency gets its own totals.
 */
export function totalsByCurrency(groups: GroupSummaryResponse[]): CurrencyTotals[] {
  const byCurrency = new Map<string, CurrencyTotals>();
  for (const g of groups) {
    if (isSettled(g.yourBalance)) continue;
    const t = byCurrency.get(g.currency) ?? { currency: g.currency, symbol: g.currencySymbol, owed: 0, owe: 0 };
    if (g.yourBalance > 0) t.owed += g.yourBalance;
    else t.owe += -g.yourBalance;
    byCurrency.set(g.currency, t);
  }
  return Array.from(byCurrency.values());
}
