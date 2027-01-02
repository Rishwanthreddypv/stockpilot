import { Alert, Button, Group, NumberInput, Paper, Select, SimpleGrid, Stack, Text, Textarea, TextInput, Title } from '@mantine/core';
import { useForm } from '@mantine/form';
import { notifications } from '@mantine/notifications';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { request } from '../../api/client';
import { useCreateMovement } from '../../api/queries';
import type { Direction, Movement, MovementInput, MovementType } from '../../api/types';
import { useAuth } from '../../auth/authStore';
import { canAdjust } from '../../auth/permissions';
import { ItemLookup } from '../../components/ItemLookup';
import { ErrorState, PageHeader, StatusBadge } from '../../components/shared';
import { showFormError, wholeNumber } from '../../utils/form';
import { isUncertain, movementAttempt, movementPending, type MovementAttempt } from './submission';

export function MovementForm() {
  const adjustmentAllowed = canAdjust(useAuth((state) => state.session?.role));
  const create = useCreateMovement();
  const inFlight = useRef(false);
  const previous = useRef<MovementAttempt | null>(null);
  const [tracking, setTracking] = useState<Movement | null>(null);
  const [uncertain, setUncertain] = useState(false);
  const form = useForm({
    initialValues: { itemId: null as string | null, type: 'IN' as MovementType, quantity: '' as string | number,
      direction: null as Direction | null, reason: '', reference: '' },
    validate: {
      itemId: (value) => value ? null : 'Choose an item.',
      type: (value) => value !== 'ADJUSTMENT' || adjustmentAllowed ? null : 'Only managers can adjust stock.',
      quantity: (value) => wholeNumber(value) ? null : 'Enter a positive whole number.',
      direction: (value, values) => values.type === 'ADJUSTMENT' && !value ? 'Choose a direction.' : null,
      reason: (value, values) => values.type === 'ADJUSTMENT' && !value.trim() ? 'Explain the adjustment.' : null,
    },
  });

  const submit = form.onSubmit(async (values) => {
    if (inFlight.current) return;
    inFlight.current = true;
    const body: MovementInput = {
      itemId: Number(values.itemId), type: values.type, quantity: Number(values.quantity),
      direction: values.type === 'ADJUSTMENT' ? values.direction : null,
      reason: values.type === 'ADJUSTMENT' ? values.reason.trim() : null,
      reference: values.reference.trim() || null,
    };
    const attempt = movementAttempt(body, previous.current);
    previous.current = attempt;
    try {
      const movement = await create.mutateAsync({ body, key: attempt.key });
      previous.current = null;
      setUncertain(false);
      setTracking(movement);
      form.setFieldValue('quantity', '');
      form.setFieldValue('reference', '');
      form.setFieldValue('reason', '');
      notifications.show({ message: 'Movement accepted. Track its processing below.', color: 'teal' });
    } catch (error) {
      const retryable = isUncertain(error);
      if (!retryable) previous.current = null;
      setUncertain(retryable);
      showFormError(error, form.setErrors);
    } finally { inFlight.current = false; }
  });

  return <Stack gap="lg">
    <PageHeader
      title="Stock Movements"
      description="Record incoming or outgoing stock and track the processing result."
      action={<Button variant="default" component={Link} to="/movements">Movement history</Button>}
    />
    <SimpleGrid cols={{ base: 1, lg: 2 }}>
      <Paper withBorder p="lg">
        <Stack gap="md">
          <Title order={2} size="h4">Record a movement</Title>
          {create.isError && <ErrorState error={create.error} />}
          {uncertain && <Alert color="yellow" title="Submission outcome unknown">
          Retry with the same values to reuse the original submission key. Check history before recording a separate movement.
        </Alert>}
          <form onSubmit={submit} noValidate>
            <Stack>
              <ItemLookup
                required
                disabled={create.isPending}
                value={form.values.itemId}
                onChange={(value) => form.setFieldValue('itemId', value)}
                error={form.errors.itemId}
              />
              <SimpleGrid cols={{ base: 1, xs: 2 }}>
                <Select
                  label="Movement type"
                  required
                  allowDeselect={false}
                  data={[{ value: 'IN', label: 'IN — Receive stock' }, { value: 'OUT', label: 'OUT — Remove stock' },
                ...(adjustmentAllowed ? [{ value: 'ADJUSTMENT', label: 'ADJUSTMENT — Correct stock' }] : [])]}
                  {...form.getInputProps('type')}
                />
                <NumberInput
                  label="Quantity"
                  required
                  min={1}
                  allowDecimal={false}
                  {...form.getInputProps('quantity')}
                />
              </SimpleGrid>
              {form.values.type === 'ADJUSTMENT' && <>
                <Select
                  label="Direction"
                  required
                  data={['INCREASE', 'DECREASE']}
                  {...form.getInputProps('direction')}
                />
                <Textarea label="Reason" required maxLength={500} {...form.getInputProps('reason')} />
              </>}
              <TextInput
                label="Reference"
                description="Optional purchase order, shipment, or internal reference."
                maxLength={255}
                {...form.getInputProps('reference')}
              />
              <Group justify="flex-end">
                <Button type="submit" loading={create.isPending}>{uncertain ? 'Retry movement' : 'Submit movement'}</Button>
              </Group>
            </Stack>
          </form>
        </Stack>
      </Paper>
      {
        tracking
          ? <MovementTracker key={tracking.id} initial={tracking} />
          : <Paper withBorder p="lg">
            <Title order={2} size="h4">Processing status</Title>
            <Text c="dimmed" size="sm" mt="sm">Your submitted movement will appear here. Confirmed inventory changes after the worker completes it.</Text>
          </Paper>
      }
    </SimpleGrid>
  </Stack>;
}

export function MovementTracker({ initial, duration = 60_000, interval = 2_000 }: {
  initial: Movement; duration?: number; interval?: number;
}) {
  const cache = useQueryClient();
  const [watching, setWatching] = useState(true);
  const movement = useQuery({
    queryKey: ['movements', 'detail', initial.id],
    queryFn: ({ signal }) => request<Movement>('/api/movements/' + initial.id, { signal }),
    initialData: initial,
    refetchOnMount: false,
    refetchInterval: (query) => watching && query.state.status !== 'error' && movementPending(query.state.data?.status) ? interval : false,
  });
  const pending = movementPending(movement.data.status);

  useEffect(() => {
    if (!pending) {
      void cache.invalidateQueries({ queryKey: ['items'] });
      void cache.invalidateQueries({ queryKey: ['alerts'] });
      void cache.invalidateQueries({ queryKey: ['movements', 'list'] });
    }
  }, [pending, cache]);

  useEffect(() => {
    const timer = window.setTimeout(() => setWatching(false), duration);
    return () => window.clearTimeout(timer);
  }, [duration]);

  return <Paper withBorder p="lg">
    <Stack>
      <Group justify="space-between">
        <Title order={2} size="h4">Movement #{initial.id}</Title>
        <StatusBadge status={movement.data.status} />
      </Group>
      <Text size="sm">{movement.data.sku} · {movement.data.type} · {movement.data.quantity} units</Text>
      {movement.isError && <ErrorState error={movement.error} retry={() => void movement.refetch()} />}
      {movement.data.status === 'FAILED' && <Alert color="red" title="Movement failed">{movement.data.failureReason ?? 'The worker could not apply this movement.'}</Alert>}
      {movement.data.status === 'COMPLETED' && <Alert color="teal" title="Stock updated">Confirmed balance after this movement: {movement.data.balanceAfter ?? '—'}.</Alert>}
      {pending && !movement.isError && <Text c="dimmed" size="sm">{watching ? 'Checking processing status…' : 'Automatic checks paused. Check again or open history.'}</Text>}
      <Group>
        <Button component={Link} to={'/movements?id=' + initial.id} variant="light">View details</Button>
        {pending && <Button variant="default" loading={movement.isFetching} onClick={() => void movement.refetch()}>Check status</Button>}
      </Group>
    </Stack>
  </Paper>;
}
