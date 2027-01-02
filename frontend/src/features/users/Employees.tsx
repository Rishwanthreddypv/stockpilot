import { Button, Group, Modal, PasswordInput, Select, Stack, Switch, Table, Text, TextInput } from '@mantine/core';
import { useForm } from '@mantine/form';
import { notifications } from '@mantine/notifications';
import { useState } from 'react';
import { useEmployee, useEmployees, useSaveEmployee } from '../../api/queries';
import type { Employee, Role } from '../../api/types';
import { roles } from '../../api/types';
import { Details, EmptyState, ErrorState, LoadingState, PageControls, PageHeader, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel, showFormError, validEmail } from '../../utils/form';

type Dialog = { kind: 'create' } | { kind: 'view' | 'edit'; id: number };

export function Employees() {
  const [page, setPage] = useState(0);
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const list = useEmployees({ page, size: 10 });
  const detail = useEmployee(dialog && 'id' in dialog ? dialog.id : null);
  const close = () => setDialog(null);

  return <Stack gap="lg">
    <PageHeader
      title="Employees"
      description="Manage employee profiles, access, and account status."
      action={<Button onClick={() => setDialog({ kind: 'create' })}>+ Add employee</Button>}
    />
    <TablePanel>
      {
        list.isPending
          ? <LoadingState />
          : list.isError
            ? <ErrorState error={list.error} retry={() => void list.refetch()} />
            : list.data.content.length === 0
              ? <EmptyState message="No employees yet." />
              : <Table.ScrollContainer minWidth={620}>
                <Table aria-label="Employees">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th>Employee</Table.Th>
                      <Table.Th>Role</Table.Th>
                      <Table.Th>Status</Table.Th>
                      <Table.Th>Actions</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {list.data.content.map((employee) => <Table.Tr key={employee.id}>
                      <Table.Td>
                        <Text size="sm" fw={650}>{employee.name}</Text>
                        <Text size="xs" c="dimmed">{employee.email}</Text>
                      </Table.Td>
                      <Table.Td>
                        <StatusBadge status={employee.role} />
                      </Table.Td>
                      <Table.Td>
                        <StatusBadge status={employee.enabled ? 'Enabled' : 'Disabled'} />
                      </Table.Td>
                      <Table.Td>
                        <Group gap={4} wrap="nowrap">
                          <Button
                            variant="subtle"
                            size="compact-sm"
                            onClick={() => setDialog({ kind: 'view', id: employee.id })}
                          >View</Button>
                          <Button
                            variant="subtle"
                            size="compact-sm"
                            onClick={() => setDialog({ kind: 'edit', id: employee.id })}
                          >Edit</Button>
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
      opened={dialog !== null}
      onClose={close}
      centered
      title={dialog?.kind === 'create' ? 'Add employee' : dialog?.kind === 'edit' ? 'Edit employee' : 'Employee details'}
    >
      {dialog?.kind === 'create' && <EmployeeForm onDone={close} />}
      {dialog && dialog.kind !== 'create' && (detail.isPending ? <LoadingState /> : detail.isError
        ? <ErrorState error={detail.error} retry={() => void detail.refetch()} /> : dialog.kind === 'edit'
          ? <EmployeeForm key={detail.data.id} employee={detail.data} onDone={close} />
          : <Details
        fields={[
            ['Name', detail.data.name], ['Email', detail.data.email], ['Role', detail.data.role],
            ['Status', detail.data.enabled ? 'Enabled' : 'Disabled'], ['Created', dateLabel(detail.data.createdAt)], ['Updated', dateLabel(detail.data.updatedAt)],
          ]}
      />)}
    </Modal>
  </Stack>;
}

function EmployeeForm({ employee, onDone }: { employee?: Employee; onDone: () => void }) {
  const save = useSaveEmployee(employee?.id);
  const form = useForm({
    initialValues: { name: employee?.name ?? '', email: employee?.email ?? '', role: employee?.role ?? 'STAFF' as Role,
      enabled: employee?.enabled ?? true, password: '' },
    validate: {
      name: (value) => value.trim() ? null : 'Enter a name.',
      email: (value) => validEmail(value) ? null : 'Enter a valid email.',
      password: (value) => (employee || (value.trim() && value.length >= 12 && new TextEncoder().encode(value).length <= 72))
        ? null : 'Use at least 12 characters and at most 72 UTF-8 bytes.',
    },
  });
  const submit = form.onSubmit(async ({ name, email, role, enabled, password }) => {
    if (save.isPending) return;
    const profile = { name: name.trim(), email: email.trim(), role };
    try {
      await save.mutateAsync(employee ? { ...profile, enabled } : { ...profile, password });
      notifications.show({ message: employee ? 'Employee updated.' : 'Employee created.', color: 'teal' }); onDone();
    } catch (error) { showFormError(error, form.setErrors); }
  });
  return <form onSubmit={submit} noValidate>
    <Stack>
      {save.isError && <ErrorState error={save.error} />}
      <TextInput label="Name" required maxLength={120} {...form.getInputProps('name')} />
      <TextInput label="Email" required type="email" maxLength={254} {...form.getInputProps('email')} />
      <Select
        label="Role"
        required
        allowDeselect={false}
        data={employee ? [...roles] : ['STAFF', 'MANAGER']}
        {...form.getInputProps('role')}
      />
      {
        employee
          ? <Switch label="Account enabled" {...form.getInputProps('enabled', { type: 'checkbox' })} />
          : <PasswordInput
            label="Initial password"
            required
            maxLength={72}
            autoComplete="new-password"
            {...form.getInputProps('password')}
          />
      }
      <Group justify="flex-end">
        <Button variant="default" onClick={onDone}>Cancel</Button>
        <Button type="submit" loading={save.isPending}>Save employee</Button>
      </Group>
    </Stack>
  </form>;
}
