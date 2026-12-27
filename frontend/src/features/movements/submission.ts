import { ApiError } from '../../api/client';
import type { MovementInput, MovementStatus } from '../../api/types';

export interface MovementAttempt { fingerprint: string; key: string }

// Only an identical retry of an uncertain attempt reuses its key.
export function movementAttempt(body: MovementInput, previous: MovementAttempt | null): MovementAttempt {
  const fingerprint = JSON.stringify(body);
  return previous?.fingerprint === fingerprint ? previous : { fingerprint, key: crypto.randomUUID() };
}

export function isUncertain(error: unknown) {
  return !(error instanceof ApiError) || error.status === 0 || error.status === 408 || error.status >= 500;
}

export function movementPending(status: MovementStatus | undefined) {
  return status === 'PENDING' || status === 'PROCESSING';
}
