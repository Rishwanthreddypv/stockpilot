import { Button, Group, Modal, Select, SimpleGrid, Stack, Table, Text } from '@mantine/core';
import { useState } from 'react';
import { notifications } from '@mantine/notifications';
import { useAlerts, useItem, useRetryAlert } from '../../api/queries';
import { alertStatuses, type StockAlert } from '../../api/types';
import { useAuth } from '../../auth/authStore';
import { canViewAlerts } from '../../auth/permissions';
import { ItemLookup } from '../../components/ItemLookup';
import { Details, EmptyState, ErrorState, LoadingState, PageControls, PageHeader, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel } from '../../utils/form';

export function Alerts() {
  const [page, setPage] = useState(0);
  const [itemId, setItem] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [channel, setChannel] = useState<string | null>(null);
  const [selected, setSelected] = useState<StockAlert | null>(null);
  const list = useAlerts({ page, size: 10, itemId, status, channel });
  const current = useItem(selected?.itemId ?? null);
  const retry = useRetryAlert();
  const canRetry = canViewAlerts(useAuth((state) => state.session?.role));

  function retryNotification(id: number) {
    retry.mutate(id, {
      onSuccess: () => notifications.show({ message: 'Notification queued for delivery.', color: 'teal' }),
      onError: (error) => notifications.show({ message: error.message, color: 'red' }),
    });
  }

  return <Stack gap="lg">
    <PageHeader
      title="Low-Stock Alerts"
      description="Review low-stock snapshots and notification delivery."
      action={<Button
        variant="default"
        loading={list.isFetching && !list.isPending}
        onClick={() => void list.refetch()}
      >Refresh</Button>}
    />
    <TablePanel>
      <SimpleGrid cols={{ base: 1, sm: 3 }} p="md">
        <ItemLookup value={itemId} onChange={(value) => { setItem(value); setPage(0); }} />
        <Select
          label="Delivery status"
          placeholder="All statuses"
          clearable
          data={[...alertStatuses]}
          value={status}
          onChange={(value) => { setStatus(value); setPage(0); }}
        />
        <Select
          label="Channel"
          placeholder="All channels"
          clearable
          data={['EMAIL', 'SLACK']}
          value={channel}
          onChange={(value) => { setChannel(value); setPage(0); }}
        />
      </SimpleGrid>
      {
        list.isPending
          ? <LoadingState />
          : list.isError
            ? <ErrorState error={list.error} retry={() => void list.refetch()} />
            : list.data.content.length === 0
              ? <EmptyState message="No matching alerts." />
              : <Table.ScrollContainer minWidth={960}>
                <Table aria-label="Low-stock alerts">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th>Item</Table.Th>
                      <Table.Th>Recorded stock</Table.Th>
                      <Table.Th>Reorder level</Table.Th>
                      <Table.Th>Channel / delivery</Table.Th>
                      <Table.Th>Created</Table.Th>
                      <Table.Th>Sent</Table.Th>
                      <Table.Th>Details</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {list.data.content.map((alert) => <Table.Tr key={alert.id}>
                      <Table.Td>
                        <Text size="sm" fw={650}>{alert.itemName}</Text>
                        <Text size="xs" c="dimmed">{alert.sku}</Text>
                      </Table.Td>
                      <Table.Td>{alert.onHand}</Table.Td>
                      <Table.Td>{alert.reorderLevel}</Table.Td>
                      <Table.Td>
                        <Group gap={6} wrap="nowrap">
                          <Text size="xs">{alert.channel}</Text>
                          <StatusBadge status={alert.status} />
                        </Group>
                      </Table.Td>
                      <Table.Td>{dateLabel(alert.createdAt)}</Table.Td>
                      <Table.Td>{dateLabel(alert.sentAt)}</Table.Td>
                      <Table.Td>
                        <Group gap={4} wrap="nowrap">
                          <Button variant="subtle" size="compact-sm" onClick={() => setSelected(alert)}>View</Button>
                          {canRetry && alert.channel === 'EMAIL' && alert.status === 'FAILED' &&
                  <Button
                            size="compact-sm"
                            variant="light"
                            disabled={retry.isPending}
                            loading={retry.isPending && retry.variables === alert.id}
                            onClick={() => retryNotification(alert.id)}
                          >Retry notification</Button>}
                        </Group>
                      </Table.Td>
                    </Table.Tr>)}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>
      }
      {list.data && <PageControls meta={list.data.page} page={page} onChange={setPage} />}
    </TablePanel>
    <Modal
      opened={!!selected}
      onClose={() => setSelected(null)}
      title={selected ? 'Alert for ' + selected.itemName : 'Alert details'}
      centered
    >
      {selected && <Stack>
        <StatusBadge status={selected.status} />
        <Details
          fields={[
          ['SKU at alert', selected.sku], ['Item ID', selected.itemId], ['Recorded stock', selected.onHand],
          ['Reorder level at alert', selected.reorderLevel], ['Suggested order', selected.reorderQty],
          ['Channel', selected.channel], ['Created', dateLabel(selected.createdAt)], ['Sent', dateLabel(selected.sentAt)],
          ['Delivery error', selected.lastError],
        ]}
        />
        {
          current.isPending
            ? <LoadingState />
            : current.isError
              ? <ErrorState error={current.error} retry={() => void current.refetch()} />
              : <Text size="sm" c="dimmed" className="break-word">Current inventory: {current.data.name} · {current.data.onHand} {current.data.unit} on hand</Text>
        }
      </Stack>}
    </Modal>
  </Stack>;
}
