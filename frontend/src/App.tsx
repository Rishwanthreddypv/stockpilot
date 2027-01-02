import { Navigate, Route, Routes } from 'react-router';
import { LoginPage } from './auth/LoginPage';
import { RequireAuth } from './auth/RequireAuth';
import { AppLayout } from './components/AppLayout';
import { Dashboard } from './features/dashboard/Dashboard';
import { Inventory } from './features/items/Inventory';
import { MovementForm } from './features/movements/MovementForm';
import { MovementHistory } from './features/movements/MovementHistory';
import { Alerts } from './features/alerts/Alerts';
import { Employees } from './features/users/Employees';

export function App() {
  return <Routes>
    <Route path="/login" element={<LoginPage />} />
    <Route element={<RequireAuth />}>
      <Route element={<AppLayout />}>
        <Route index element={<Dashboard />} />
        <Route path="inventory" element={<Inventory />} />
        <Route path="movements/new" element={<MovementForm />} />
        <Route path="movements" element={<MovementHistory />} />
        <Route element={<RequireAuth roles={['ADMIN', 'MANAGER']} />}>
          <Route path="alerts" element={<Alerts />} />
        </Route>
        <Route element={<RequireAuth roles={['ADMIN']} />}>
          <Route path="employees" element={<Employees />} />
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Route>
  </Routes>;
}
