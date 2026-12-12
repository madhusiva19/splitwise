"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import Card from "@/components/Card";
import ErrorBanner from "@/components/ErrorBanner";
import ConfirmDialog from "@/components/ConfirmDialog";
import AddMemberForm from "@/components/AddMemberForm";
import InviteLinkCard from "@/components/InviteLinkCard";
import Avatar from "@/components/Avatar";
import SplitWeightsEditor from "@/components/group/SplitWeightsEditor";
import { GroupResponse, deleteGroup, leaveGroup } from "@/lib/groups";
import { groupTypeLabel } from "@/lib/groupTypes";

interface GroupHeaderProps {
  groupId: string;
  group: GroupResponse;
  currentUserId: string;
  onGroupUpdated: (group: GroupResponse) => void;
  onMemberAdded: () => void;
}

export default function GroupHeader({ groupId, group, currentUserId, onGroupUpdated, onMemberAdded }: GroupHeaderProps) {
  const router = useRouter();
  const menuRef = useRef<HTMLDetailsElement>(null);

  const [showMemberForm, setShowMemberForm] = useState(false);
  const [showWeights, setShowWeights] = useState(false);
  const [showInvite, setShowInvite] = useState(false);
  const [deletingGroup, setDeletingGroup] = useState(false);
  const [deleteGroupError, setDeleteGroupError] = useState<string | null>(null);
  const [showDeleteGroupDialog, setShowDeleteGroupDialog] = useState(false);
  const [leavingGroup, setLeavingGroup] = useState(false);
  const [leaveGroupError, setLeaveGroupError] = useState<string | null>(null);
  const [showLeaveGroupDialog, setShowLeaveGroupDialog] = useState(false);

  async function handleConfirmDeleteGroup() {
    setDeleteGroupError(null);
    setDeletingGroup(true);

    try {
      await deleteGroup(groupId);
      router.push("/");
    } catch (err) {
      setDeleteGroupError(err instanceof Error ? err.message : "Failed to delete group");
      setDeletingGroup(false);
      setShowDeleteGroupDialog(false);
    }
  }

  async function handleConfirmLeaveGroup() {
    setLeaveGroupError(null);
    setLeavingGroup(true);

    try {
      await leaveGroup(groupId);
      router.push("/");
    } catch (err) {
      setLeaveGroupError(err instanceof Error ? err.message : "Failed to leave group");
      setLeavingGroup(false);
      setShowLeaveGroupDialog(false);
    }
  }

  return (
    <>
      <header className="mb-6">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h1 className="break-words font-sans text-2xl font-extrabold text-ink sm:text-3xl">{group.name}</h1>
            <p className="mt-0.5 font-sans text-sm text-ink-muted">
              {groupTypeLabel(group.groupType)} group · {group.members.length} {group.members.length === 1 ? "member" : "members"}
            </p>
          </div>
          {/* Rarely used and hard to undo, so it lives in a small menu instead of sitting in red on the page. */}
          <details ref={menuRef} className="relative shrink-0">
            <summary
              aria-label="Group options"
              className="flex h-10 w-10 cursor-pointer list-none items-center justify-center rounded-full border border-border bg-surface text-lg text-ink-muted transition-colors hover:text-ink focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary [&::-webkit-details-marker]:hidden"
            >
              ⋯
            </summary>
            <div className="absolute right-0 z-30 mt-2 w-44 overflow-hidden rounded-2xl border border-border bg-surface py-1 shadow-card dark:shadow-card-dark">
              {group.createdByUserId === currentUserId ? (
                <button
                  type="button"
                  onClick={() => {
                    menuRef.current?.removeAttribute("open");
                    setShowDeleteGroupDialog(true);
                  }}
                  disabled={deletingGroup}
                  className="block min-h-11 w-full px-4 py-2 text-left font-sans text-sm font-semibold text-negative transition-colors hover:bg-surface-muted disabled:opacity-60"
                >
                  {deletingGroup ? "Deleting…" : "Delete group"}
                </button>
              ) : (
                <button
                  type="button"
                  onClick={() => {
                    menuRef.current?.removeAttribute("open");
                    setShowLeaveGroupDialog(true);
                  }}
                  disabled={leavingGroup}
                  className="block min-h-11 w-full px-4 py-2 text-left font-sans text-sm font-semibold text-negative transition-colors hover:bg-surface-muted disabled:opacity-60"
                >
                  {leavingGroup ? "Leaving…" : "Leave group"}
                </button>
              )}
            </div>
          </details>
        </div>
        {deleteGroupError && <ErrorBanner className="mt-2" message={deleteGroupError} />}
        {leaveGroupError && <ErrorBanner className="mt-2" message={leaveGroupError} />}

        {/* Phones: a compact row of overlapping avatars. Larger screens: a chip with each name. */}
        <div className="mt-3 flex -space-x-1 sm:hidden" aria-label={`Members: ${group.members.map((m) => m.name).join(", ")}`}>
          {group.members.slice(0, 6).map((m) => (
            <span key={m.userId} className="rounded-full bg-bg ring-2 ring-bg">
              <Avatar name={m.name} size="md" />
            </span>
          ))}
          {group.members.length > 6 && (
            <span className="flex h-9 w-9 items-center justify-center rounded-full bg-surface-muted font-sans text-xs font-semibold text-ink-muted ring-2 ring-bg">
              +{group.members.length - 6}
            </span>
          )}
        </div>
        <div className="mt-3 hidden flex-wrap items-center gap-2 sm:flex">
          {group.members.map((m) => (
            <span
              key={m.userId}
              className="inline-flex items-center gap-1.5 rounded-full border border-border bg-surface py-1 pl-1 pr-3 font-sans text-sm text-ink/80"
            >
              <Avatar name={m.name} size="sm" />
              {m.name}
            </span>
          ))}
        </div>

        <div className="mt-3 flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={() => setShowInvite((s) => !s)}
            className="inline-flex min-h-10 items-center rounded-full bg-primary-soft px-4 py-2 font-sans text-sm font-semibold text-primary transition-opacity hover:opacity-80 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            {showInvite ? "Hide invite" : "Invite link / QR"}
          </button>
          <button
            type="button"
            onClick={() => setShowMemberForm((s) => !s)}
            className="inline-flex min-h-10 items-center rounded-full border border-border bg-surface px-4 py-2 font-sans text-sm font-semibold text-primary transition-colors hover:bg-surface-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          >
            {showMemberForm ? "Cancel" : "+ Add member"}
          </button>
          {group.createdByUserId === currentUserId && group.members.length > 1 && (
            <button
              type="button"
              onClick={() => setShowWeights((s) => !s)}
              className="inline-flex min-h-10 items-center rounded-full border border-border bg-surface px-4 py-2 font-sans text-sm font-semibold text-primary transition-colors hover:bg-surface-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
            >
              {showWeights ? "Close weights" : "Split weights"}
            </button>
          )}
        </div>
      </header>

      {showInvite && (
        <Card className="mb-6">
          <InviteLinkCard groupId={groupId} groupName={group.name} onClose={() => setShowInvite(false)} />
        </Card>
      )}

      {showMemberForm && (
        <Card className="mb-6">
          <AddMemberForm
            groupId={groupId}
            existingMembers={group.members}
            onAdded={(updated) => {
              onGroupUpdated(updated);
              setShowMemberForm(false);
              onMemberAdded();
            }}
            onCancel={() => setShowMemberForm(false)}
          />
        </Card>
      )}

      {showWeights && (
        <Card className="mb-6">
          <SplitWeightsEditor
            groupId={groupId}
            members={group.members}
            onSaved={(updated) => {
              onGroupUpdated(updated);
              setShowWeights(false);
            }}
            onCancel={() => setShowWeights(false)}
          />
        </Card>
      )}

      <ConfirmDialog
        open={showDeleteGroupDialog}
        title={`Delete "${group.name}"?`}
        description="This permanently removes all its expenses, settlements, and history for everyone in the group. This can't be undone."
        confirmationPhrase={group.name}
        confirmLabel="Delete group"
        confirmingLabel="Deleting…"
        confirming={deletingGroup}
        onConfirm={handleConfirmDeleteGroup}
        onCancel={() => setShowDeleteGroupDialog(false)}
      />

      <ConfirmDialog
        open={showLeaveGroupDialog}
        title={`Leave "${group.name}"?`}
        description="You'll lose access to its expenses and history. You can only leave once you're fully settled up."
        confirmLabel="Leave group"
        confirmingLabel="Leaving…"
        confirming={leavingGroup}
        onConfirm={handleConfirmLeaveGroup}
        onCancel={() => setShowLeaveGroupDialog(false)}
      />
    </>
  );
}
