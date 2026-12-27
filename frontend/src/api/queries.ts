import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../auth/authStore';
import { listPath, request } from './client';
import type { CreateEmployee, Employee, Item, ItemInput, Movement, MovementInput, Page, StockAlert, UpdateEmployee } from './types';

interface Filters { page: number; size?: number }
interface ItemFilters extends Filters { search?: string; lowOnly?: boolean }
interface HistoryFilters extends Filters {
  itemId?: string | null; type?: string | null; status?: string | null; channel?: string | null;
  dateFrom?: string; dateTo?: string; createdBy?: string;
}

function useList<T>(resource: string, filters: Filters, enabled = true) {
  return useQuery({
    queryKey: [resource, 'list', filters],
    queryFn: ({ signal }) => request<Page<T>>(listPath(resource, filters), { signal }),
    placeholderData: keepPreviousData,
    enabled,
  });
}

export const useItems = (filters: ItemFilters) => useList<Item>('items', filters);
export const useMovements = (filters: HistoryFilters) => useList<Movement>('movements', filters);
export const useAlerts = (filters: HistoryFilters, enabled = true) => useList<StockAlert>('alerts', filters, enabled);
export const useEmployees = (filters: Filters) => useList<Employee>('users', filters);

export function useRetryAlert() {
  const cache = useQueryClient();
  return useMutation({
    mutationFn: (id: number) => request<void>('/api/alerts/' + id + '/retry', { method: 'POST' }),
    onSuccess: () => cache.invalidateQueries({ queryKey: ['alerts'] }),
  });
}

function useDetail<T>(resource: string, id: number | null) {
  return useQuery({
    queryKey: [resource, 'detail', id],
    queryFn: ({ signal }) => request<T>('/api/' + resource + '/' + id, { signal }),
    enabled: id !== null,
  });
}
export const useItem = (id: number | null) => useDetail<Item>('items', id);
export const useMovement = (id: number | null) => useDetail<Movement>('movements', id);
export const useEmployee = (id: number | null) => useDetail<Employee>('users', id);

export function useSaveItem(id?: number) {
  const cache = useQueryClient();
  return useMutation({
    mutationFn: (body: ItemInput) => request<Item>(id ? '/api/items/' + id : '/api/items', { method: id ? 'PUT' : 'POST', body }),
    onSuccess: () => {
      void cache.invalidateQueries({ queryKey: ['items'] });
      void cache.invalidateQueries({ queryKey: ['alerts'] });
    },
  });
}
export function useDeleteItem() {
  const cache = useQueryClient();
  return useMutation({
    mutationFn: (id: number) => request<void>('/api/items/' + id, { method: 'DELETE' }),
    onSuccess: () => cache.invalidateQueries({ queryKey: ['items'] }),
  });
}
export function useCreateMovement() {
  const cache = useQueryClient();
  const token = useAuth((state) => state.session?.token);
  return useMutation({
    mutationFn: ({ body, key }: { body: MovementInput; key: string }) =>
      request<Movement>('/api/movements', { method: 'POST', body, idempotencyKey: key }),
    onSuccess: (movement) => {
      if (!token || useAuth.getState().session?.token !== token) return;
      cache.setQueryData(['movements', 'detail', movement.id], movement);
      void cache.invalidateQueries({ queryKey: ['movements', 'list'] });
    },
  });
}
export function useSaveEmployee(id?: number) {
  const cache = useQueryClient();
  return useMutation({
    mutationFn: (body: CreateEmployee | UpdateEmployee) => request<Employee>(
      id ? '/api/users/' + id : '/api/users', { method: id ? 'PUT' : 'POST', body },
    ),
    onSuccess: () => cache.invalidateQueries({ queryKey: ['users'] }),
  });
}
