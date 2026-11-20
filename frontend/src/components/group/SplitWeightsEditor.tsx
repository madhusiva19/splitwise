"use client";

import { FormEvent, useState } from "react";
import Button from "@/components/Button";
import ErrorBanner from "@/components/ErrorBanner";
import { GroupMember, GroupResponse, updateWeights } from "@/lib/groups";

interface SplitWeightsEditorProps {
  groupId: string;
  members: GroupMember[];
  onSaved: (group: GroupResponse) => void;
  onCancel: () => void;
}

// Lets the group creator set each member's weight for "By weight" (income-fair) splits.
// Only the ratios matter: 60 and 40 split the same way as 3 and 2.
export default function SplitWeightsEditor({ groupId, members, onSaved, onCancel }: SplitWeightsEditorProps) {
  const [inputs, setInputs] = useState<Record<string, string>>(
    Object.fromEntries(members.map((m) => [m.userId, String(m.weight)]))
  );
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const parsed = members.map((m) => ({ userId: m.userId, weight: parseFloat(inputs[m.userId]) }));
  const valid = parsed.every((p) => Number.isFinite(p.weight) && p.weight >= 0.01 && p.weight <= 999999.99);
  const total = valid ? parsed.reduce((sum, p) => sum + p.weight, 0) : 0;

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    if (!valid) return;
    setError(null);
    setSaving(true);
    try {
      onSaved(await updateWeights(groupId, parsed));
    } catch (err) {
      setError(err instanceof Error ? err.message : "Failed to save weights");
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={handleSubmit} className="space-y-4">
      <div>
        <h2 className="font-sans text-sm font-semibold text-ink">Split weights</h2>
        <p className="mt-1 font-sans text-xs text-ink-muted">
          Used by the “By weight” split, so people can pay in proportion to what they earn. Only the ratios
          matter (60 and 40 is the same as 3 and 2). Existing expenses don’t change.
        </p>
      </div>

      {error && <ErrorBanner message={error} />}

      <ul className="space-y-2">
        {members.map((m) => {
          const weight = parseFloat(inputs[m.userId]);
          const percent = valid && total > 0 && Number.isFinite(weight) ? (weight / total) * 100 : null;
          return (
            <li key={m.userId} className="flex items-center justify-between gap-3">
              <label htmlFor={`weight-${m.userId}`} className="min-w-0 truncate font-sans text-sm text-ink">
                {m.name}
              </label>
              <div className="flex shrink-0 items-center gap-3">
                <span className="w-12 text-right font-sans text-xs tabular-nums text-ink-muted">
                  {percent !== null ? `${percent.toFixed(0)}%` : ""}
                </span>
                <input
                  id={`weight-${m.userId}`}
                  type="number"
                  step="0.01"
                  min="0.01"
                  value={inputs[m.userId] ?? ""}
                  onChange={(e) => setInputs((prev) => ({ ...prev, [m.userId]: e.target.value }))}
                  className="w-24 rounded-lg border border-transparent bg-surface-muted px-2 py-1 text-right font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20"
                />
              </div>
            </li>
          );
        })}
      </ul>

      <div className="flex gap-2">
        <Button type="submit" disabled={!valid} loading={saving} loadingLabel="Saving…">
          Save weights
        </Button>
        <Button type="button" variant="ghost" onClick={onCancel} disabled={saving}>
          Cancel
        </Button>
      </div>
    </form>
  );
}
