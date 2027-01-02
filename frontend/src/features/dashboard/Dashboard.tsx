import { Button, Grid, Group, Paper, SimpleGrid, Stack, Table, Text, ThemeIcon, Title } from '@mantine/core';
import { useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router';
import { useAlerts, useItems, useMovements } from '../../api/queries';
import { useAuth } from '../../auth/authStore';
import { canViewAlerts } from '../../auth/permissions';
import { EmptyState, ErrorState, LoadingState, StatusBadge, TablePanel } from '../../components/shared';
import { dateLabel } from '../../utils/form';

export function Dashboard() {
  const role = useAuth((state) => state.session?.role);
  const alertsAllowed = canViewAlerts(role);
  const inventory = useItems({ page: 0, size: 1 });
  const low = useItems({ page: 0, size: 5, lowOnly: true });
  const failed = useMovements({ page: 0, size: 1, status: 'FAILED' });
  const processing = useMovements({ page: 0, size: 1, status: 'PROCESSING' });
  const recent = useMovements({ page: 0, size: 6 });
  const alerts = useAlerts({ page: 0, size: 4 }, alertsAllowed);
  const cache = useQueryClient();

  const metrics = [
    { label: 'Total items', query: inventory, icon: '▤', color: 'teal' },
    { label: 'Low-stock items', query: low, icon: '◇', color: 'orange' },
    { label: 'Processing movements', query: processing, icon: '⇄', color: 'blue' },
    { label: 'Failed movements', query: failed, icon: '!', color: 'red' },
  ];
  return <Stack gap="lg">
    <Paper radius="lg" p={{ base: 'lg', md: 28 }} className="dashboard-intro">
      <Group justify="space-between" align="center">
        <div>
          <Title order={1}>Dashboard</Title>
          <Text c="teal.1" mt={6}>Inventory overview and recent stock activity.</Text>
        </div>
        <Group gap="xs">
          <Button variant="white" component={Link} to="/movements/new">Record movement</Button>
          <Button variant="light" color="teal.1" onClick={() => void cache.invalidateQueries()}>Refresh</Button>
        </Group>
      </Group>
    </Paper>
    <SimpleGrid cols={{ base: 1, xs: 2, lg: 4 }}>
      {metrics.map(({ label, query, icon, color }) => <Paper key={label} withBorder p="md">
        <Group justify="space-between" wrap="nowrap">
          <Text fw={650} size="sm" c="dimmed">{label}</Text>
          <ThemeIcon variant="light" color={color} radius="md" aria-hidden="true">{icon}</ThemeIcon>
        </Group>
        <Text fz={30} fw={750} mt={6}>{query.data ? query.data.page.totalElements.toLocaleString() : '—'}</Text>
        {query.isError && <Text c="red" size="xs">Could not load count.</Text>}
      </Paper>)}
    </SimpleGrid>
    <Grid>
      <Grid.Col span={{ base: 12, lg: 8 }}>
        <TablePanel>
          <Group p="md" justify="space-between">
            <Title order={2} size="h4">Recent movements</Title>
            <Button component={Link} to="/movements" variant="subtle" size="compact-sm">View history</Button>
          </Group>
          {
            recent.isPending
              ? <LoadingState />
              : recent.isError
                ? <ErrorState error={recent.error} retry={() => void recent.refetch()} />
                : recent.data.content.length === 0
                  ? <EmptyState message="No movements recorded yet." />
                  : <Table.ScrollContainer minWidth={550}>
                    <Table aria-label="Recent movements">
                      <Table.Thead>
                        <Table.Tr>
                          <Table.Th>SKU</Table.Th>
                          <Table.Th>Type</Table.Th>
                          <Table.Th>Quantity</Table.Th>
                          <Table.Th>Status</Table.Th>
                          <Table.Th>Created</Table.Th>
                        </Table.Tr>
                      </Table.Thead>
                      <Table.Tbody>
                        {recent.data.content.map((movement) => <Table.Tr key={movement.id}>
                          <Table.Td>
                            <Button
                              size="compact-sm"
                              variant="subtle"
                              component={Link}
                              to={'/movements?id=' + movement.id}
                            >{movement.sku}</Button>
                          </Table.Td>
                          <Table.Td>{movement.type}</Table.Td>
                          <Table.Td>{movement.quantity}</Table.Td>
                          <Table.Td>
                            <StatusBadge status={movement.status} />
                          </Table.Td>
                          <Table.Td>{dateLabel(movement.createdAt)}</Table.Td>
                        </Table.Tr>)}
                      </Table.Tbody>
                    </Table>
                  </Table.ScrollContainer>
          }
        </TablePanel>
      </Grid.Col>
      <Grid.Col span={{ base: 12, lg: 4 }}>
        <Stack>
          <Paper withBorder p="md">
            <Stack gap="sm">
              <Group justify="space-between">
                <Title order={2} size="h4">Low inventory</Title>
                <Button size="compact-sm" variant="subtle" component={Link} to="/inventory?low=1">View inventory</Button>
              </Group>
              {
                low.isPending
                  ? <LoadingState />
                  : low.isError
                    ? <ErrorState error={low.error} retry={() => void low.refetch()} />
                    : low.data.content.length === 0
                      ? <EmptyState message="No low-stock items." />
                      : low.data.content.map((item) => <Group justify="space-between" key={item.id} wrap="nowrap">
                        <div className="break-word">
                          <Text fw={650} size="sm">{item.name}</Text>
                          <Text c="dimmed" size="xs">{item.sku}</Text>
                        </div>
                        <StatusBadge status={item.onHand + ' on hand'} />
                      </Group>)
              }
            </Stack>
          </Paper>
          {alertsAllowed && <Paper withBorder p="md">
            <Stack gap="sm">
              <Group justify="space-between">
                <Title order={2} size="h4">Recent alerts</Title>
                <Button size="compact-sm" component={Link} to="/alerts" variant="subtle">View alerts</Button>
              </Group>
              {
                alerts.isPending
                  ? <LoadingState />
                  : alerts.isError
                    ? <ErrorState error={alerts.error} retry={() => void alerts.refetch()} />
                    : alerts.data.content.length === 0
                      ? <EmptyState message="No alerts recorded yet." />
                      : alerts.data.content.map((alert) => <Group key={alert.id} justify="space-between" wrap="nowrap">
                        <div className="break-word">
                          <Text fw={650} size="sm">{alert.itemName}</Text>
                          <Text c="dimmed" size="xs">{dateLabel(alert.createdAt)}</Text>
                        </div>
                        <StatusBadge status={alert.status} />
                      </Group>)
              }
            </Stack>
          </Paper>}
        </Stack>
      </Grid.Col>
    </Grid>
  </Stack>;
}
