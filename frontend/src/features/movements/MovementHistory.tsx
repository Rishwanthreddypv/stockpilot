import { Button, Group, Modal, Select, SimpleGrid, Stack, Table, Text } from '@mantine/core';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { useMovement, useMovements } from '../../api/queries';
import { movementStatuses, movementTypes } from '../../api/types';
import { ItemLookup } from '../../components/ItemLookup';
import { Details, EmptyState, ErrorState, LoadingState, PageControls, PageHeader, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel } from '../../utils/form';

export function MovementHistory() {
  const [params, setParams] = useSearchParams();
  const identifier = Number(params.get('id'));
  const selected = Number.isSafeInteger(identifier) && identifier > 0 ? identifier : null;
  const [page, setPage] = useState(0);
  const [itemId, setItem] = useState<string | null>(null);
  const [type, setType] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const list = useMovements({ page, size: 10, itemId, type, status });
  const detail = useMovement(selected);

  return <Stack gap="lg">
    <PageHeader title="Movement History" description="Inspect stock changes and processing outcomes." />
    <TablePanel>
      <SimpleGrid cols={{ base: 1, sm: 3 }} p="md">
        <ItemLookup value={itemId} onChange={(value) => { setItem(value); setPage(0); }} />
        <Select label="Type" placeholder="All types" clearable data={[...movementTypes]} value={type}
          onChange={(value) => { setType(value); setPage(0); }} />
        <Select label="Status" placeholder="All statuses" clearable data={[...movementStatuses]} value={status}
          onChange={(value) => { setStatus(value); setPage(0); }} />
      </SimpleGrid>
      {list.isPending ? <LoadingState /> : list.isError ? <ErrorState error={list.error} retry={() => void list.refetch()} />
        : list.data.content.length === 0 ? <EmptyState message="No matching movements." /> :
          <Table.ScrollContainer minWidth={830}><Table aria-label="Movement history">
            <Table.Thead><Table.Tr><Table.Th>Item / SKU</Table.Th><Table.Th>Type</Table.Th><Table.Th>Quantity</Table.Th><Table.Th>Status</Table.Th>
              <Table.Th>Created by</Table.Th><Table.Th>Created</Table.Th><Table.Th>Balance after</Table.Th><Table.Th>Details</Table.Th></Table.Tr></Table.Thead>
            <Table.Tbody>{list.data.content.map((movement) => <Table.Tr key={movement.id}>
              <Table.Td><Text size="sm" fw={650}>{movement.sku}</Text><Text size="xs" c="dimmed">#{movement.id}</Text></Table.Td>
              <Table.Td><StatusBadge status={movement.type} /></Table.Td><Table.Td>{movement.quantity}</Table.Td>
              <Table.Td><StatusBadge status={movement.status} /></Table.Td><Table.Td>{movement.createdBy}</Table.Td>
              <Table.Td>{dateLabel(movement.createdAt)}</Table.Td><Table.Td>{movement.balanceAfter ?? '—'}</Table.Td>
              <Table.Td><Button variant="subtle" size="compact-sm" onClick={() => setParams({ id: String(movement.id) })}>View</Button></Table.Td>
            </Table.Tr>)}</Table.Tbody>
          </Table></Table.ScrollContainer>}
      {list.data && <PageControls meta={list.data.page} page={page} onChange={setPage} />}
    </TablePanel>
    <Modal opened={selected !== null} onClose={() => setParams({})} title={'Movement #' + selected} centered>
      {selected !== null && (detail.isPending ? <LoadingState /> : detail.isError
        ? <ErrorState error={detail.error} retry={() => void detail.refetch()} /> : <Stack>
          <Group><StatusBadge status={detail.data.status} /><StatusBadge status={detail.data.type} /></Group>
          <Details fields={[
            ['SKU', detail.data.sku], ['Item ID', detail.data.itemId], ['Quantity', detail.data.quantity],
            ['Balance after', detail.data.balanceAfter], ['Created by', detail.data.createdBy], ['Direction', detail.data.direction],
            ['Reference', detail.data.reference], ['Reason', detail.data.reason], ['Created', dateLabel(detail.data.createdAt)],
            ['Processed', dateLabel(detail.data.processedAt)], ['Failure reason', detail.data.failureReason],
          ]} />
          <Group justify="flex-end"><Button variant="default" loading={detail.isFetching} onClick={() => void detail.refetch()}>Refresh details</Button></Group>
        </Stack>)}
    </Modal>
  </Stack>;
}
