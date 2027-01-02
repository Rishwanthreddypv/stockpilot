import { Button, Checkbox, Group, Modal, NumberInput, SimpleGrid, Stack, Table, Text, TextInput } from '@mantine/core';
import { useForm } from '@mantine/form';
import { useDebouncedValue } from '@mantine/hooks';
import { notifications } from '@mantine/notifications';
import { useState } from 'react';
import { useSearchParams } from 'react-router';
import { useDeleteItem, useItem, useItems, useSaveItem } from '../../api/queries';
import type { Item } from '../../api/types';
import { useAuth } from '../../auth/authStore';
import { canEditInventory } from '../../auth/permissions';
import { Details, EmptyState, ErrorState, LoadingState, PageControls, PageHeader, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel, showFormError, wholeNumber } from '../../utils/form';

type Dialog = { kind: 'create' } | { kind: 'view' | 'edit' | 'delete'; id: number };

export function Inventory() {
  const canEdit = canEditInventory(useAuth((state) => state.session?.role));
  const [search, setSearch] = useState('');
  const [debounced] = useDebouncedValue(search.trim(), 250);
  const [params, setParams] = useSearchParams();
  const lowOnly = params.get('low') === '1';
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const list = useItems({ search: debounced, lowOnly, page, size: 10 });
  const detail = useItem(dialog && 'id' in dialog ? dialog.id : null);
  const remove = useDeleteItem();

  function close() { setDialog(null); remove.reset(); }
  async function deleteItem(id: number) {
    try {
      await remove.mutateAsync(id);
      notifications.show({ message: 'Item deleted.', color: 'teal' });
      setPage(0);
      close();
    } catch { /* The confirmation displays the mutation error. */ }
  }

  const titles = { view: 'Item details', create: 'Add item', edit: 'Edit item', delete: 'Delete item' };
  return <Stack gap="lg">
    <PageHeader
      title="Inventory"
      description="View confirmed stock and reorder settings."
      action={canEdit && <Button onClick={() => setDialog({ kind: 'create' })}>+ Add item</Button>}
    />
    <TablePanel>
      <Group p="md" justify="space-between">
        <TextInput
          label="Search inventory"
          placeholder="Search name or SKU"
          w={{ base: '100%', sm: 320 }}
          value={search}
          onChange={(event) => { setSearch(event.currentTarget.value); setPage(0); }}
        />
        <Checkbox
          label="Low stock only"
          checked={lowOnly}
          onChange={(event) => { setParams(event.currentTarget.checked ? { low: '1' } : {}); setPage(0); }}
        />
      </Group>
      {
        list.isPending
          ? <LoadingState />
          : list.isError
            ? <ErrorState error={list.error} retry={() => void list.refetch()} />
            : list.data.content.length === 0
              ? <EmptyState message="No items match your search." />
              : <Table.ScrollContainer minWidth={canEdit ? 760 : 630}>
                <Table aria-label="Inventory items">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th>Item</Table.Th>
                      <Table.Th>On hand</Table.Th>
                      <Table.Th>Reorder level</Table.Th>
                      <Table.Th>Status</Table.Th>
                      <Table.Th>Actions</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {list.data.content.map((item) => <Table.Tr key={item.id}>
                      <Table.Td>
                        <Text fw={650} size="sm">{item.name}</Text>
                        <Text size="xs" c="dimmed">{item.sku}</Text>
                      </Table.Td>
                      <Table.Td>{item.onHand} <Text span size="xs" c="dimmed">{item.unit}</Text></Table.Td>
                      <Table.Td>{item.reorderLevel}</Table.Td>
                      <Table.Td>
                        <StatusBadge status={item.lowStock ? 'Low stock' : 'In stock'} />
                      </Table.Td>
                      <Table.Td>
                        <Group gap={4} wrap="nowrap">
                          <Button
                            variant="subtle"
                            size="compact-sm"
                            onClick={() => setDialog({ kind: 'view', id: item.id })}
                          >View</Button>
                          {canEdit && <>
                            <Button
                              variant="subtle"
                              size="compact-sm"
                              onClick={() => setDialog({ kind: 'edit', id: item.id })}
                            >Edit</Button>
                            <Button
                              color="red"
                              variant="subtle"
                              size="compact-sm"
                              onClick={() => setDialog({ kind: 'delete', id: item.id })}
                            >Delete</Button>
                          </>}
                        </Group>
                      </Table.Td>
                    </Table.Tr>)}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>
      }
      {list.data && <PageControls meta={list.data.page} page={page} onChange={setPage} />}
    </TablePanel>
    <Modal opened={dialog !== null} onClose={close} title={dialog ? titles[dialog.kind] : ''} centered>
      {dialog?.kind === 'create' && <ItemForm onDone={close} />}
      {dialog && dialog.kind !== 'create' && (detail.isPending ? <LoadingState /> : detail.isError
        ? <ErrorState error={detail.error} retry={() => void detail.refetch()} /> : <>
        {dialog.kind === 'edit' && <ItemForm key={detail.data.id} item={detail.data} onDone={close} />}
        {dialog.kind === 'view' && <Details
          fields={[
            ['Name', detail.data.name], ['SKU', detail.data.sku], ['Unit', detail.data.unit],
            ['On hand', detail.data.onHand], ['Reorder level', detail.data.reorderLevel], ['Reorder quantity', detail.data.reorderQty],
            ['Status', <StatusBadge status={detail.data.lowStock ? 'Low stock' : 'In stock'} />], ['Updated', dateLabel(detail.data.updatedAt)],
          ]}
        />}
        {dialog.kind === 'delete' && <Stack>
          <Text>Delete {detail.data.name} ({detail.data.sku})? Items with movement or alert history cannot be deleted.</Text>
          {remove.isError && <ErrorState error={remove.error} />}
          <Group justify="flex-end">
            <Button variant="default" onClick={close}>Cancel</Button>
            <Button color="red" loading={remove.isPending} onClick={() => void deleteItem(dialog.id)}>Confirm delete</Button>
          </Group>
        </Stack>}
      </>)}
    </Modal>
  </Stack>;
}

function ItemForm({ item, onDone }: { item?: Item; onDone: () => void }) {
  const save = useSaveItem(item?.id);
  const form = useForm({
    initialValues: { sku: item?.sku ?? '', name: item?.name ?? '', unit: item?.unit ?? '',
      reorderLevel: (item?.reorderLevel ?? 0) as number | string, reorderQty: (item?.reorderQty ?? 1) as number | string },
    validate: {
      sku: (value) => /^[A-Z0-9-]{1,255}$/.test(value.trim()) ? null : 'Use uppercase letters, digits, and hyphens.',
      name: (value) => value.trim() ? null : 'Enter an item name.',
      unit: (value) => value.trim() ? null : 'Enter a unit.',
      reorderLevel: (value) => wholeNumber(value, 0) ? null : 'Enter a whole number of zero or more.',
      reorderQty: (value) => wholeNumber(value) ? null : 'Enter a positive whole number.',
    },
  });
  const submit = form.onSubmit(async (values) => {
    if (save.isPending) return;
    try {
      await save.mutateAsync({ sku: values.sku.trim(), name: values.name.trim(), unit: values.unit.trim(),
        reorderLevel: Number(values.reorderLevel), reorderQty: Number(values.reorderQty) });
      notifications.show({ message: item ? 'Item updated.' : 'Item created.', color: 'teal' }); onDone();
    } catch (error) { showFormError(error, form.setErrors); }
  });
  return <form onSubmit={submit} noValidate>
    <Stack>
      {save.isError && <ErrorState error={save.error} />}
      <TextInput label="Name" required maxLength={255} {...form.getInputProps('name')} />
      <SimpleGrid cols={{ base: 1, xs: 2 }}>
        <TextInput label="SKU" required maxLength={255} {...form.getInputProps('sku')} />
        <TextInput label="Unit" required maxLength={255} {...form.getInputProps('unit')} />
        <NumberInput
          label="Reorder level"
          required
          min={0}
          allowDecimal={false}
          {...form.getInputProps('reorderLevel')}
        />
        <NumberInput
          label="Reorder quantity"
          required
          min={1}
          allowDecimal={false}
          {...form.getInputProps('reorderQty')}
        />
      </SimpleGrid>
      <Group justify="flex-end">
        <Button variant="default" onClick={onDone}>Cancel</Button>
        <Button type="submit" loading={save.isPending}>Save item</Button>
      </Group>
    </Stack>
  </form>;
}
