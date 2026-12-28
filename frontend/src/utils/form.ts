import { ApiError } from '../api/client';

export function validEmail(value: string): boolean {
  const email = value.trim();

  // An email must not contain spaces.
  if (email.length === 0 || [...email].some(char => /\s/.test(char))) {
    return false;
  }

  // There must be exactly one @ symbol.
  const atIndex = email.indexOf('@');

  if (atIndex <= 0 || atIndex !== email.lastIndexOf('@')) {
    return false;
  }

  // There must be a dot after @, with text on both sides.
  const dotIndex = email.indexOf('.', atIndex + 1);

  if (dotIndex <= atIndex + 1 || dotIndex === email.length - 1) {
    return false;
  }

  return true;
}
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
