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
  Chore,
  ChoreRepeat,
  REPEAT_OPTIONS,
  assignChore,
  createChore,
  deleteChore,
  dueLabel,
  isOverdue,
  listChores,
  markChoreDone,
  reopenChore,
  sortOpenChores,
  todayLocal,
} from "@/lib/chores";

interface ChoresTabProps {
  groupId: string;
  members: GroupMember[];
  currentUserId: string;
}

const selectClass =
  "rounded-lg border border-transparent bg-surface-muted px-2.5 py-1.5 font-sans text-sm text-ink outline-none focus:border-primary focus:ring-2 focus:ring-primary/20";

export default function ChoresTab({ groupId, members, currentUserId }: ChoresTabProps) {
  const [chores, setChores] = useState<Chore[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [title, setTitle] = useState("");
  const [assignee, setAssignee] = useState("");
  const [dueDate, setDueDate] = useState("");
  const [repeat, setRepeat] = useState<ChoreRepeat>("NONE");
  const [rotate, setRotate] = useState(false);
  const [adding, setAdding] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);
  const today = todayLocal();

  useEffect(() => {
    listChores(groupId)
      .then(setChores)
      .catch((err) => setError(err instanceof Error ? err.message : "Couldn't load the chores"));
  }, [groupId]);

  function replace(updated: Chore) {
    setChores((prev) => (prev ? prev.map((c) => (c.id === updated.id ? updated : c)) : prev));
  }

  async function handleAdd(e: FormEvent) {
    e.preventDefault();
    if (!title.trim()) {
      setError("Enter the chore.");
      return;
    }
    if (rotate && !assignee) {
      setError("Pick who starts, so the chore can take turns from them.");
      return;
    }
    setError(null);
    setAdding(true);
    try {
      const created = await createChore(groupId, {
        title: title.trim(),
        assignedToUserId: assignee || null,
        dueDate: dueDate || null,
        repeat,
        rotate: repeat !== "NONE" && rotate,
      });
      setChores((prev) => (prev ? [created, ...prev] : [created]));
      setTitle("");
      setAssignee("");
      setDueDate("");
      setRepeat("NONE");
      setRotate(false);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Couldn't add the chore");
    } finally {
      setAdding(false);
    }
  }

  async function run(choreId: string, action: () => Promise<Chore | void>) {
    setError(null);
    setBusyId(choreId);
    try {
      const result = await action();
      if (result) replace(result);
    } catch (err) {
      setError(err instanceof Error ? err.message : "That didn't work — please try again");
    } finally {
      setBusyId(null);
    }
  }

  const open = sortOpenChores((chores ?? []).filter((c) => !c.done));
  const done = (chores ?? []).filter((c) => c.done);
  const nameOf = (c: Chore) => (c.assignedToUserId === currentUserId ? "You" : c.assignedToName ?? "Anyone");

  return (
    <div className="space-y-6">
      <Card>
        <form onSubmit={handleAdd} className="space-y-3" noValidate>
          <Field label="Chore" type="text" value={title} onChange={setTitle} placeholder="Clean the kitchen" required />
          <div className="grid grid-cols-2 gap-3">
            <label className="block">
              <span className="block font-sans text-sm font-medium text-ink-muted">Whose turn</span>
              <select value={assignee} onChange={(e) => setAssignee(e.target.value)} className={`mt-1.5 w-full ${selectClass}`}>
                <option value="">Anyone</option>
                {members.map((m) => (
                  <option key={m.userId} value={m.userId}>
                    {m.userId === currentUserId ? "Me" : m.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="block">
              <span className="block font-sans text-sm font-medium text-ink-muted">Due</span>
              <input
                type="date"
                value={dueDate}
                onChange={(e) => setDueDate(e.target.value)}
                className={`mt-1.5 w-full ${selectClass}`}
              />
            </label>
          </div>
          <label className="block">
            <span className="block font-sans text-sm font-medium text-ink-muted">Repeats</span>
            <select
              value={repeat}
              onChange={(e) => {
                setRepeat(e.target.value as ChoreRepeat);
                if (e.target.value === "NONE") setRotate(false);
              }}
              className={`mt-1.5 w-full ${selectClass}`}
            >
              {REPEAT_OPTIONS.map((o) => (
                <option key={o.value} value={o.value}>
                  {o.label}
                </option>
              ))}
            </select>
          </label>
          {repeat !== "NONE" && (
            <label className="flex items-start gap-2 font-sans text-sm text-ink">
              <input type="checkbox" checked={rotate} onChange={(e) => setRotate(e.target.checked)} className="mt-1 h-4 w-4" />
              <span>
                Take turns
                <span className="block text-xs text-ink-muted">Each time it is done, it passes to the next person.</span>
              </span>
            </label>
          )}
          <Button type="submit" fullWidth loading={adding} loadingLabel="Adding…">
            Add chore
          </Button>
        </form>
      </Card>

      {error && <ErrorBanner message={error} />}

      {chores === null ? (
        <CardListSkeleton count={3} />
      ) : chores.length === 0 ? (
        <EmptyState
          title="No chores yet"
          hint="Add one above, give it a person and a date, and make it repeat if it's a regular job."
          icon={<Icon3D name="shield" size={64} idle />}
        />
      ) : (
        <>
          <section aria-label="To do">
            <h2 className="mb-2 font-sans text-sm font-semibold text-ink">To do ({open.length})</h2>
            {open.length === 0 ? (
              <p className="font-sans text-sm text-ink-muted">All done. Nice.</p>
            ) : (
              <ul className="space-y-2">
                {open.map((c) => {
                  const overdue = isOverdue(c.dueDate, today);
                  return (
                    <li key={c.id}>
                      <Card className="!p-4">
                        <div className="flex items-start gap-3">
                          <button
                            type="button"
                            onClick={() => run(c.id, () => markChoreDone(groupId, c.id))}
                            disabled={busyId === c.id}
                            aria-label={`Mark ${c.title} as done`}
                            className="mt-0.5 h-6 w-6 shrink-0 rounded-full border-2 border-border transition-colors hover:border-primary focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                          />
                          <div className="min-w-0 flex-1">
                            <p className="break-words font-sans text-base font-semibold text-ink">{c.title}</p>
                            <p className="mt-0.5 font-sans text-xs text-ink-muted">
                              <span className={overdue ? "font-semibold text-negative" : undefined}>{dueLabel(c.dueDate, today)}</span>
                              {" · "}
                              {nameOf(c)}
                              {c.repeat !== "NONE" && ` · ${c.repeat === "DAILY" ? "every day" : "every week"}${c.rotate ? ", taking turns" : ""}`}
                            </p>
                            {c.lastCompletedByName && (
                              <p className="mt-0.5 font-sans text-xs text-ink-muted">Last done by {c.lastCompletedByName}</p>
                            )}
                            <label className="mt-2 flex items-center gap-2 font-sans text-xs text-ink-muted">
                              Whose turn:
                              <select
                                value={c.assignedToUserId ?? ""}
                                disabled={busyId === c.id}
                                onChange={(e) => run(c.id, () => assignChore(groupId, c.id, e.target.value || null))}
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
                            onClick={() => run(c.id, async () => {
                              await deleteChore(groupId, c.id);
                              setChores((prev) => (prev ? prev.filter((x) => x.id !== c.id) : prev));
                            })}
                            disabled={busyId === c.id}
                            aria-label={`Remove ${c.title}`}
                            className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full font-sans text-xs text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                          >
                            ✕
                          </button>
                        </div>
                      </Card>
                    </li>
                  );
                })}
              </ul>
            )}
          </section>

          {done.length > 0 && (
            <section aria-label="Done">
              <h2 className="mb-2 font-sans text-sm font-semibold text-ink">Done ({done.length})</h2>
              <ul className="space-y-2">
                {done.map((c) => (
                  <li key={c.id}>
                    <Card className="!p-4">
                      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
                        <p className="min-w-0 break-words font-sans text-sm text-ink-muted line-through">{c.title}</p>
                        <span className="font-sans text-xs text-ink-muted">
                          {c.lastCompletedByName ? `done by ${c.lastCompletedByName}` : "done"}
                        </span>
                      </div>
                      <div className="mt-2 flex gap-4">
                        <button
                          type="button"
                          onClick={() => run(c.id, () => reopenChore(groupId, c.id))}
                          disabled={busyId === c.id}
                          className="touch-target rounded-full font-sans text-sm font-semibold text-primary transition-colors hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        >
                          Put back
                        </button>
                        <button
                          type="button"
                          onClick={() => run(c.id, async () => {
                            await deleteChore(groupId, c.id);
                            setChores((prev) => (prev ? prev.filter((x) => x.id !== c.id) : prev));
                          })}
                          disabled={busyId === c.id}
                          className="touch-target rounded-full font-sans text-sm font-semibold text-ink-muted transition-colors hover:text-negative focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary disabled:opacity-50"
                        >
                          Remove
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
