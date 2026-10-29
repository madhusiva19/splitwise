import { apiFetch, authedFetch } from "./api";

function receiptPath(groupId: string, expenseId: string): string {
  return `/groups/${groupId}/expenses/${expenseId}/receipt`;
}

async function throwOnError(res: Response, fallback: string): Promise<void> {
  if (res.ok) return;
  const body = await res.json().catch(() => ({ message: res.statusText }));
  throw new Error(body.message || fallback);
}

// Multipart upload. authedFetch (not apiFetch) because the success response has no JSON body;
// no Content-Type is set so the browser adds the multipart boundary itself.
export async function uploadReceipt(groupId: string, expenseId: string, file: File): Promise<void> {
  const formData = new FormData();
  formData.append("file", file);

  const res = await authedFetch(receiptPath(groupId, expenseId), { method: "POST", body: formData });
  await throwOnError(res, "Failed to upload receipt");
}

// Fetched as a blob rather than used as a plain <img src> so an expired access token is
// refreshed and retried like any other request, instead of showing a broken image.
export async function fetchReceiptObjectUrl(groupId: string, expenseId: string): Promise<string> {
  const res = await authedFetch(receiptPath(groupId, expenseId));
  await throwOnError(res, "Failed to load receipt");
  const blob = await res.blob();
  return URL.createObjectURL(blob);
}

export function deleteReceipt(groupId: string, expenseId: string): Promise<void> {
  return apiFetch<void>(receiptPath(groupId, expenseId), { method: "DELETE" });
}
