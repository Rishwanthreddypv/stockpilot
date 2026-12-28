import { useAuth } from '../auth/authStore';
import type { ApiErrorBody } from './types';

const defaultApiUrl = import.meta.env.DEV ? 'http://localhost:8082' : '';
const configuredUrl = import.meta.env.VITE_API_BASE_URL || defaultApiUrl;

// Walk backward over trailing slashes, then slice once.
let urlEnd = configuredUrl.length;
while (urlEnd > 0 && configuredUrl[urlEnd - 1] === '/') {
  urlEnd--;
}

export const apiBaseUrl = configuredUrl.slice(0, urlEnd);

export function rejectSession(token: string) {
  // A late response from an old request cannot clear a newer login.
  if (useAuth.getState().session?.token === token) useAuth.getState().signOut(true);
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public fieldErrors: Record<string, string> = {}) {
    super(message);
  }
}
interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: object;
  signal?: AbortSignal;
  public?: boolean;
  idempotencyKey?: string;
}
async function send(path: string, options: RequestOptions, accept: string) {
  const session = options.public ? null : useAuth.getState().session;
  const headers = new Headers({ Accept: accept });
  if (session) headers.set('Authorization', 'Bearer ' + session.token);
  if (options.body) headers.set('Content-Type', 'application/json');
  if (options.idempotencyKey) headers.set('Idempotency-Key', options.idempotencyKey);

  let response: Response;
  try {
    response = await fetch(apiBaseUrl + path, {
      method: options.method ?? 'GET', headers, signal: options.signal,
      body: options.body ? JSON.stringify(options.body) : undefined,
    });
  } catch (error) {
    if (options.signal?.aborted) throw error;
    throw new ApiError(0, 'Could not reach StockPilot. Check your connection and try again.');
  }

  if (response.status === 401 && session) rejectSession(session.token);
  return response;
}

async function readJson(response: Response) {
  const text = await response.text();
  let data: unknown = undefined;
  if (text) {
    try { data = JSON.parse(text); } catch { /* Non-JSON errors use the fallback below. */ }
  }
  if (!response.ok) {
    const error = data as Partial<ApiErrorBody> | undefined;
    const fallback = response.status === 403 ? 'You do not have permission for this action.'
      : response.status === 401 ? 'Sign in to continue.'
      : 'StockPilot could not complete the request.';
    throw new ApiError(response.status, error?.message || fallback, error?.fieldErrors);
  }
  return { text, data };
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const response = await send(path, options, 'application/json');
  const { text, data } = await readJson(response);
  if (response.status === 204 || (response.status === 202 && !text)) return undefined as T;
  if (data === undefined) throw new ApiError(0, 'StockPilot returned an unreadable response.');
  return data as T;
}

export async function getCsv(path: string) {
  const response = await send(path, {}, 'text/csv');
  if (!response.ok) await readJson(response);
  if (!response.headers.get('content-type')?.startsWith('text/csv')) {
    throw new ApiError(0, 'StockPilot returned an unreadable report.');
  }
  return response.blob();
}

export function listPath(resource: string, filters: object) {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(filters)) {
    if (value !== '' && value !== null && value !== undefined) params.set(key, String(value));
  }
  return '/api/' + resource + '?' + params.toString();
}
