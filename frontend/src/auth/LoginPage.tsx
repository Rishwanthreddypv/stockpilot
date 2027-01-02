import { Box, Button, Group, Paper, PasswordInput, Stack, Text, TextInput, Title } from '@mantine/core';
import { useForm } from '@mantine/form';
import { useRef, useState } from 'react';
import { Navigate } from 'react-router';
import { request } from '../api/client';
import type { LoginResponse } from '../api/types';
import { Brand } from '../components/AppLayout';
import { ErrorState } from '../components/shared';
import { showFormError, validEmail } from '../utils/form';
import { useAuth } from './authStore';

export function LoginPage() {
  const session = useAuth((state) => state.session);
  const expired = useAuth((state) => state.expired) || !!(session && session.expiresAt <= Date.now());
  const signIn = useAuth((state) => state.signIn);
  const [loading, setLoading] = useState(false);
  const inFlight = useRef(false);
  const [error, setError] = useState<unknown>(null);
  const form = useForm({
    initialValues: { email: '', password: '' },
    validate: {
      email: (value) => validEmail(value) ? null : 'Enter a valid work email.',
      password: (value) => value.trim() ? null : 'Enter your password.',
    },
  });

  if (session && session.expiresAt > Date.now()) return <Navigate to="/" replace />;

  const submit = form.onSubmit(async (values) => {
    if (inFlight.current) return;
    inFlight.current = true;
    setLoading(true);
    setError(null);
    try {
      const response = await request<LoginResponse>('/api/auth/login', { method: 'POST', public: true, body: values });
      signIn(response, values.email);
    } catch (failure) {
      showFormError(failure, form.setErrors);
      setError(failure);
    } finally {
      inFlight.current = false;
      setLoading(false);
    }
  });

  return <Box className="login-screen" px="md" py="xl">
    <Paper withBorder radius="lg" className="login-card">
      <Group gap={0} align="stretch" wrap="nowrap">
        <Stack className="login-aside" visibleFrom="sm" justify="space-between" p={36} gap="xl">
          <Brand />
          <div>
            <Title order={2} size={32} lh={1.15}>Inventory workspace</Title>
            <Text mt="md" c="teal.1">Track stock, review movements, and act on low inventory.</Text>
          </div>
          <Text size="sm" c="teal.1">Stock management and low-stock alerts</Text>
        </Stack>
        <Stack className="login-form" p={{ base: 'lg', sm: 36 }} gap="lg">
          <Box hiddenFrom="sm">
            <Brand />
          </Box>
          <div>
            <Title order={1}>Sign in</Title>
            <Text c="dimmed" mt={5}>Use your StockPilot employee account.</Text>
          </div>
          {expired && <Text role="status" c="orange.9" size="sm">Your session ended. Sign in again to continue.</Text>}
          {error != null && <ErrorState error={error} />}
          <form onSubmit={submit} noValidate>
            <Stack>
              <TextInput
                label="Work email"
                autoComplete="username"
                type="email"
                placeholder="you@example.com"
                required
                {...form.getInputProps('email')}
              />
              <PasswordInput
                label="Password"
                placeholder="Enter your password"
                autoComplete="current-password"
                required
                {...form.getInputProps('password')}
              />
              <Button type="submit" loading={loading} fullWidth>Sign in</Button>
            </Stack>
          </form>
          <Text size="sm" c="dimmed">Need an account? Contact your StockPilot administrator.</Text>
        </Stack>
      </Group>
    </Paper>
  </Box>;
}
