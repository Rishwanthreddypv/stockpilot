export const roles = ['ADMIN', 'STAFF', 'MANAGER'] as const;
export type Role = (typeof roles)[number];
export const movementTypes = ['IN', 'OUT', 'ADJUSTMENT'] as const;
export type MovementType = (typeof movementTypes)[number];
export const movementStatuses = ['PENDING', 'PROCESSING', 'COMPLETED', 'FAILED'] as const;
export type MovementStatus = (typeof movementStatuses)[number];
export type Direction = 'INCREASE' | 'DECREASE';
export const alertStatuses = ['QUEUED', 'SENT', 'FAILED'] as const;
export type AlertStatus = (typeof alertStatuses)[number];
export type Channel = 'EMAIL' | 'SLACK';

export interface Page<T> {
  content: T[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
}
export interface ApiErrorBody {
  status: number;
  code: string;
  message: string;
  fieldErrors: Record<string, string>;
}
export interface LoginResponse {
  accessToken: string;
  tokenType: 'Bearer';
  expiresIn: number;
  role: Role;
}
export interface ItemInput {
  sku: string;
  name: string;
  unit: string;
  reorderLevel: number;
  reorderQty: number;
}
export interface Item extends ItemInput {
  id: number;
  onHand: number;
  lowStock: boolean;
  createdAt: string;
  updatedAt: string;
}
export interface MovementInput {
  itemId: number;
  type: MovementType;
  quantity: number;
  direction: Direction | null;
  reason: string | null;
  reference: string | null;
}
export interface Movement extends MovementInput {
  id: number;
  sku: string;
  status: MovementStatus;
  balanceAfter: number | null;
  failureReason: string | null;
  createdBy: string;
  createdAt: string;
  processedAt: string | null;
}
export interface StockAlert {
  id: number;
  itemId: number;
  sku: string;
  itemName: string;
  onHand: number;
  reorderLevel: number;
  reorderQty: number;
  channel: Channel;
  status: AlertStatus;
  lastError: string | null;
  createdAt: string;
  sentAt: string | null;
}
export interface Employee {
  id: number;
  name: string;
  email: string;
  role: Role;
  enabled: boolean;
  createdAt: string;
  updatedAt: string;
}
export interface CreateEmployee {
  name: string;
  email: string;
  role: Role;
  password: string;
}
export type UpdateEmployee = Pick<Employee, 'name' | 'email' | 'role' | 'enabled'>;
