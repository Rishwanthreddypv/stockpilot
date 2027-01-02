import { AppShell, Avatar, Badge, Burger, Container, Group, NavLink, Stack, Text, Button, ThemeIcon, Divider } from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import { NavLink as RouterLink, Outlet } from 'react-router';
import { useAuth } from '../auth/authStore';
import { navigation } from '../auth/permissions';
import { useStockEvents } from '../events/useStockEvents';

const connectionLabels = {
  connecting: 'Connecting',
  connected: 'Live updates connected',
  reconnecting: 'Reconnecting',
  unavailable: 'Live updates unavailable',
};

export function Brand() {
  return <Group gap="sm" wrap="nowrap">
    <ThemeIcon color="teal" size={37} radius="md" aria-hidden="true" fz={22}>▥</ThemeIcon>
    <Text fw={800} size="xl" lh={1.1}>StockPilot</Text>
  </Group>;
}

export function AppLayout() {
  const [opened, { toggle, close }] = useDisclosure();
  const session = useAuth((state) => state.session);
  const signOut = useAuth((state) => state.signOut);
  const connection = useStockEvents();

  return <AppShell
    header={{ height: 64 }}
    navbar={{ width: 236, breakpoint: 'sm', collapsed: { mobile: !opened } }}
    padding={{ base: 'md', lg: 'xl' }}
    className="workspace"
  >
    <AppShell.Header px={{ base: 'md', md: 'lg' }}>
      <Group h="100%" justify="space-between" wrap="nowrap">
        <Group gap="sm" wrap="nowrap">
          <Burger
            opened={opened}
            onClick={toggle}
            hiddenFrom="sm"
            size="sm"
            aria-label="Toggle navigation"
          />
          <Brand />
        </Group>
        <Group gap="sm" wrap="nowrap">
          <Avatar color="teal" radius="xl" size="sm" aria-hidden="true">{session?.email[0]?.toUpperCase()}</Avatar>
          <Stack gap={1} visibleFrom="sm">
            <Text size="sm" fw={650} lineClamp={1}>{session?.email}</Text>
            <Text size="xs" c="dimmed">{session?.role}</Text>
          </Stack>
          <Button variant="subtle" color="gray" size="compact-sm" onClick={() => signOut()}>Sign out</Button>
        </Group>
      </Group>
    </AppShell.Header>
    <AppShell.Navbar p="md" className="sidebar">
      <Stack gap={5} component="nav" aria-label="Main navigation">
        <Text size="xs" fw={700} c="dimmed" mb={8} px="sm">Workspace</Text>
        {navigation.filter((link) => !link.roles || (session && link.roles.includes(session.role))).map((link) => (
          <NavLink
          key={link.to}
          component={RouterLink}
          end
          to={link.to}
          onClick={close}
          label={link.label}
          leftSection={<Text component="span" aria-hidden="true" size="lg" w={20} ta="center">{link.icon}</Text>}
        />
        ))}
      </Stack>
      <AppShell.Section mt="auto">
        <Divider mb="sm" />
        <Stack gap="xs" px="sm">
          <Badge variant="light" color={connection === 'connected' ? 'teal' : 'gray'} role="status">{connectionLabels[connection]}</Badge>
          <Text size="xs" c="dimmed" lineClamp={2}>{session?.email} · {session?.role}</Text>
        </Stack>
      </AppShell.Section>
    </AppShell.Navbar>
    <AppShell.Main>
      <Container size={1280} px={0}>
        <Outlet />
      </Container>
    </AppShell.Main>
  </AppShell>;
}
