"use client";

import { useCurrency } from "@/lib/currency";
import { formatAmount } from "@/lib/format";

interface MoneyProps {
  amount: number;
  showSign?: boolean;
}

export default function Money({ amount, showSign }: MoneyProps) {
  const { symbol } = useCurrency();
  const isNegative = amount < 0;
  const sign = isNegative ? "-" : showSign ? "+" : "";

  return (
    <span className={`font-sans font-semibold tabular-nums ${isNegative ? "text-negative" : "text-positive"}`}>
      {sign}{symbol}{formatAmount(Math.abs(amount))}
    </span>
  );
}
