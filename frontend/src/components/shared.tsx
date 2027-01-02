import { Alert, Badge, Button, Center, Group, Loader, Pagination, Paper, SimpleGrid, Stack, Text, Title } from '@mantine/core';
import type { ReactNode } from 'react';
import type { Page } from '../api/types';
import { ApiError } from '../api/client';

export function PageHeader({ title, description, action }: { title: string; description?: string; action?: ReactNode }) {
  return <Group justify="space-between" align="flex-start" gap="md">
    <div>
      <Title order={1}>{title}</Title>
      {description && <Text c="dimmed" mt={6}>{description}</Text>}
    </div>
    {action}
  </Group>;
}
export function LoadingState() {
  return <Center mih={130} role="status">
    <Group gap="sm">
      <Loader size="sm" />
      <Text size="sm" c="dimmed">Loading…</Text>
    </Group>
  </Center>;
}
export function ErrorState({ error, retry }: { error: unknown; retry?: () => void }) {
  const title = error instanceof ApiError && error.status === 403 ? 'Access denied' : 'Something went wrong';
  return <Alert color="red" title={title} role="alert">
    <Text size="sm">{error instanceof Error ? error.message : 'Please try again.'}</Text>
    {retry && <Button mt="xs" size="compact-sm" color="red" variant="light" onClick={retry}>Retry</Button>}
  </Alert>;
}
export function EmptyState({ message }: { message: string }) {
  return <Stack align="center" gap={4} py="xl">
    <Text fw={600}>{message}</Text>
  </Stack>;
}
const colors: Record<string, string> = {
  COMPLETED: 'teal', SENT: 'teal', FAILED: 'red', PROCESSING: 'blue', PENDING: 'yellow',
  QUEUED: 'yellow', 'Low stock': 'orange', 'In stock': 'teal', Enabled: 'teal', Disabled: 'gray',
  IN: 'teal', OUT: 'blue', ADJUSTMENT: 'grape', ADMIN: 'grape', MANAGER: 'blue', STAFF: 'gray',
};
export function StatusBadge({ status }: { status: string }) {
  const label = status === 'IN' || status === 'OUT' ? status
    : status === status.toUpperCase() ? status.charAt(0) + status.slice(1).toLowerCase() : status;
  return <Badge variant="light" color={colors[status] || 'gray'}>{label}</Badge>;
}
export function PageControls({ meta, page, onChange }: { meta: Page<unknown>['page']; page: number; onChange: (page: number) => void }) {
  return <Group justify="space-between" px="md" py="sm" gap="xs">
    <Text size="sm" c="dimmed">{meta.totalElements.toLocaleString()} results</Text>
    {meta.totalPages > 1 && <Pagination
      total={meta.totalPages}
      value={page + 1}
      onChange={(value) => onChange(value - 1)}
      size="sm"
    />}
  </Group>;
}
export function Details({ fields }: { fields: [string, ReactNode][] }) {
  return <SimpleGrid cols={{ base: 1, xs: 2 }} spacing="md">
    {fields.map(([label, value]) => <div key={label}>
      <Text c="dimmed" size="sm">{label}</Text>
      <Text component="div" fw={550} style={{ overflowWrap: 'anywhere' }}>{value ?? '—'}</Text>
    </div>)}
  </SimpleGrid>;
}
export function TablePanel({ children }: { children: ReactNode }) {
  return <Paper withBorder radius="md" className="table-panel">{children}</Paper>;
}
