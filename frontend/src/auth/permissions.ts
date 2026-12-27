import type { Role } from '../api/types';

export const navigation: { to: string; label: string; icon: string; roles?: Role[] }[] = [
  { to: '/', label: 'Dashboard', icon: '◫' },
  { to: '/inventory', label: 'Inventory', icon: '▤' },
  { to: '/movements/new', label: 'Stock Movements', icon: '⇄' },
  { to: '/movements', label: 'Movement History', icon: '◷' },
  { to: '/alerts', label: 'Low-Stock Alerts', icon: '◇', roles: ['ADMIN', 'MANAGER'] },
  { to: '/employees', label: 'Employees', icon: '♙', roles: ['ADMIN'] },
];

export const canEditInventory = (role: Role | undefined) => role === 'ADMIN';
export const canAdjust = (role: Role | undefined) => role === 'MANAGER';
export const canViewAlerts = (role: Role | undefined) => role === 'ADMIN' || role === 'MANAGER';
