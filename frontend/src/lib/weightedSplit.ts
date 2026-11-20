// Preview of the backend's WEIGHTED split (ExpenseService.buildWeightedShares): each share is
// amount * weight / totalWeight rounded down to the cent, with the leftover cents handed out one
// at a time in participant order. Works in integer cents so the shares add up exactly.

export interface WeightedParticipant {
  userId: string;
  weight: number;
}

export function computeWeightedShares(amount: number, participants: WeightedParticipant[]): Map<string, number> | null {
  const totalWeight = participants.reduce((sum, p) => sum + p.weight, 0);
  const totalCents = Math.round(amount * 100);
  if (participants.length === 0 || !(totalWeight > 0) || !(totalCents > 0)) return null;

  // Weights have at most 2 decimals, so scale them to integers to avoid float drift in the floor.
  const scaled = participants.map((p) => Math.round(p.weight * 100));
  const scaledTotal = scaled.reduce((a, b) => a + b, 0);

  const cents = scaled.map((w) => Math.floor((totalCents * w) / scaledTotal));
  let leftover = totalCents - cents.reduce((a, b) => a + b, 0);
  for (let i = 0; leftover > 0; i = (i + 1) % cents.length, leftover--) cents[i] += 1;

  return new Map(participants.map((p, i) => [p.userId, cents[i] / 100]));
}
