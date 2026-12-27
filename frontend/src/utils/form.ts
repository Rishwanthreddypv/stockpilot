import { ApiError } from '../api/client';

export const validEmail = (value: string) => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim());
export const wholeNumber = (value: string | number, minimum = 1) =>
  value !== '' && Number.isSafeInteger(Number(value)) && Number(value) >= minimum;

export function showFormError(error: unknown, setErrors: (errors: Record<string, string>) => void) {
  if (error instanceof ApiError) setErrors(error.fieldErrors);
}

export function dateLabel(value: string | null | undefined) {
  if (!value) return '—';
  // The API returns a server-local date and time without a timezone.
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : new Intl.DateTimeFormat(undefined, {
    dateStyle: 'medium', timeStyle: 'short',
  }).format(date);
}
