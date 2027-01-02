import { Button, Group, Modal, Select, SimpleGrid, Stack, Table, Text, TextInput } from '@mantine/core';
import { notifications } from '@mantine/notifications';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { getCsv, listPath } from '../../api/client';
import { useMovement, useMovements } from '../../api/queries';
import { movementStatuses, movementTypes } from '../../api/types';
import { ItemLookup } from '../../components/ItemLookup';
import { Details, EmptyState, ErrorState, LoadingState, PageControls, PageHeader, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel } from '../../utils/form';

const emptyFilters = {
  itemId: null as string | null, type: null as string | null, status: null as string | null,
  dateFrom: '', dateTo: '', createdBy: '',
};

export function MovementHistory() {
  const [params, setParams] = useSearchParams();
  const identifier = Number(params.get('id'));
  const selected = Number.isSafeInteger(identifier) && identifier > 0 ? identifier : null;
  const [page, setPage] = useState(0);
  const [draft, setDraft] = useState(emptyFilters);
  const [filters, setFilters] = useState(emptyFilters);
  const [downloading, setDownloading] = useState(false);
  const list = useMovements({ page, size: 10, ...filters });
  const detail = useMovement(selected);
  const invalidRange = draft.dateFrom && draft.dateTo && draft.dateFrom > draft.dateTo;

  function applyFilters(next: typeof emptyFilters) {
    setFilters(next);
    setPage(0);
  }

  async function downloadCsv() {
    setDownloading(true);
    try {
      // Use the applied filters without the table's page and size.
      const contents = await getCsv(listPath('movements/export', filters));
      const url = URL.createObjectURL(contents);
      const link = document.createElement('a');
      link.href = url;
      link.download = 'movements.csv';
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (error) {
      notifications.show({ color: 'red', message: error instanceof Error ? error.message : 'Could not export movements.' });
    } finally {
      setDownloading(false);
    }
  }

  return <Stack gap="lg">
    <PageHeader
      title="Movement History"
      description="Inspect stock changes and processing outcomes."
      action={<Button variant="default" loading={downloading} onClick={() => void downloadCsv()}>Export CSV</Button>}
    />
    <TablePanel>
      <form onSubmit={(event) => { event.preventDefault(); if (!invalidRange) applyFilters(draft); }}>
        <SimpleGrid cols={{ base: 1, sm: 3 }} p="md">
          <ItemLookup value={draft.itemId} onChange={(itemId) => setDraft({ ...draft, itemId })} />
          <Select
            label="Type"
            placeholder="All types"
            clearable
            data={[...movementTypes]}
            value={draft.type}
            onChange={(type) => setDraft({ ...draft, type })}
          />
          <Select
            label="Status"
            placeholder="All statuses"
            clearable
            data={[...movementStatuses]}
            value={draft.status}
            onChange={(status) => setDraft({ ...draft, status })}
          />
          <TextInput
            label="From date"
            type="date"
            value={draft.dateFrom}
            onChange={(event) => setDraft({ ...draft, dateFrom: event.currentTarget.value })}
          />
          <TextInput
            label="To date"
            type="date"
            value={draft.dateTo}
            error={invalidRange ? 'Use a date on or after the start date.' : undefined}
            onChange={(event) => setDraft({ ...draft, dateTo: event.currentTarget.value })}
          />
          <TextInput
            label="Employee ID"
            placeholder="All employees"
            inputMode="numeric"
            pattern="[1-9][0-9]*"
            maxLength={19}
            value={draft.createdBy}
            onChange={(event) => setDraft({ ...draft, createdBy: event.currentTarget.value })}
          />
        </SimpleGrid>
        <Group px="md" pb="md">
          <Button type="submit" disabled={!!invalidRange}>Apply filters</Button>
          <Button
            variant="default"
            onClick={() => { setDraft(emptyFilters); applyFilters(emptyFilters); }}
          >Clear filters</Button>
        </Group>
      </form>
      {
        list.isPending
          ? <LoadingState />
          : list.isError
            ? <ErrorState error={list.error} retry={() => void list.refetch()} />
            : list.data.content.length === 0
              ? <EmptyState message="No matching movements." />
              : <Table.ScrollContainer minWidth={830}>
                <Table aria-label="Movement history">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th>Item / SKU</Table.Th>
                      <Table.Th>Type</Table.Th>
                      <Table.Th>Quantity</Table.Th>
                      <Table.Th>Status</Table.Th>
                      <Table.Th>Created by</Table.Th>
                      <Table.Th>Created</Table.Th>
                      <Table.Th>Balance after</Table.Th>
                      <Table.Th>Details</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {list.data.content.map((movement) => <Table.Tr key={movement.id}>
                      <Table.Td>
                        <Text size="sm" fw={650}>{movement.sku}</Text>
                        <Text size="xs" c="dimmed">#{movement.id}</Text>
                      </Table.Td>
                      <Table.Td>
                        <StatusBadge status={movement.type} />
                      </Table.Td>
                      <Table.Td>{movement.quantity}</Table.Td>
                      <Table.Td>
                        <StatusBadge status={movement.status} />
                      </Table.Td>
                      <Table.Td>{movement.createdBy}</Table.Td>
                      <Table.Td>{dateLabel(movement.createdAt)}</Table.Td>
                      <Table.Td>{movement.balanceAfter ?? '—'}</Table.Td>
                      <Table.Td>
                        <Button
                          variant="subtle"
                          size="compact-sm"
                          onClick={() => setParams({ id: String(movement.id) })}
                        >View</Button>
                      </Table.Td>
                    </Table.Tr>)}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>
      }
      {list.data && <PageControls meta={list.data.page} page={page} onChange={setPage} />}
    </TablePanel>
    <Modal
      opened={selected !== null}
      onClose={() => setParams({})}
      title={'Movement #' + selected}
      centered
    >
      {selected !== null && (detail.isPending ? <LoadingState /> : detail.isError
        ? <ErrorState error={detail.error} retry={() => void detail.refetch()} /> : <Stack>
        <Group>
          <StatusBadge status={detail.data.status} />
          <StatusBadge status={detail.data.type} />
        </Group>
        <Details
          fields={[
            ['SKU', detail.data.sku], ['Item ID', detail.data.itemId], ['Quantity', detail.data.quantity],
            ['Balance after', detail.data.balanceAfter], ['Created by', detail.data.createdBy], ['Direction', detail.data.direction],
            ['Reference', detail.data.reference], ['Reason', detail.data.reason], ['Created', dateLabel(detail.data.createdAt)],
            ['Processed', dateLabel(detail.data.processedAt)], ['Failure reason', detail.data.failureReason],
          ]}
        />
        <Group justify="flex-end">
          <Button variant="default" loading={detail.isFetching} onClick={() => void detail.refetch()}>Refresh details</Button>
        </Group>
      </Stack>)}
    </Modal>
  </Stack>;
}
