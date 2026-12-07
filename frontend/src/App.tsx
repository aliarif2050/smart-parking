import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Layout } from './components/Layout';
import { AppProvider } from './context/AppContext';
import { AdminAlertsPage } from './pages/AdminAlertsPage';
import { AdminDashboardPage } from './pages/AdminDashboardPage';
import { AdminReportsPage } from './pages/AdminReportsPage';
import { AdminSetupPage } from './pages/AdminSetupPage';
import { BookSlotPage } from './pages/BookSlotPage';
import { EntranceDisplayPage } from './pages/EntranceDisplayPage';
import { GuardWorkQueuePage } from './pages/GuardWorkQueuePage';
import { LiveMonitorPage } from './pages/LiveMonitorPage';
import { LoginPage } from './pages/LoginPage';
import { LotsOverviewPage } from './pages/LotsOverviewPage';
import { MyBookingsPage } from './pages/MyBookingsPage';
import { MySessionsPage } from './pages/MySessionsPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { ReceiptPage } from './pages/ReceiptPage';
import { RegisterPage } from './pages/RegisterPage';

export function AppRoutes() {
  return (
    <Routes>
      <Route path="/display/:gateId" element={<EntranceDisplayPage />} />
      <Route element={<Layout />}>
        <Route path="/" element={<LotsOverviewPage />} />
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/guard" element={<GuardWorkQueuePage />} />
        <Route path="/monitor/:lotId" element={<LiveMonitorPage />} />

        {/* M4 Driver F3 & F4 screens */}
        <Route path="/book/:lotId" element={<BookSlotPage />} />
        <Route path="/my/bookings" element={<MyBookingsPage />} />
        <Route path="/my/sessions" element={<MySessionsPage />} />
        <Route path="/receipt/:no" element={<ReceiptPage />} />

        {/* M5 / M6b Admin placeholders */}
        <Route
          path="/vision"
          element={
            <PlaceholderPage
              title="Vision Lab"
              milestone="Milestone M6b"
              description="Four-step Colab footage job preparation, slot polygon annotation, results import, and ReplayEngine playback arrive in Milestone M6b."
            />
          }
        />
        {/* M5 Admin F5 screens */}
        <Route path="/admin" element={<AdminDashboardPage />} />
        <Route path="/admin/alerts" element={<AdminAlertsPage />} />
        <Route path="/admin/reports" element={<AdminReportsPage />} />
        <Route path="/admin/setup" element={<AdminSetupPage />} />

        <Route
          path="*"
          element={
            <PlaceholderPage
              title="Page Not Found"
              milestone="Route Fallback"
              description="The requested route does not match any screen. Return to the Lots Overview or choose an option from the left navigation."
            />
          }
        />
      </Route>
    </Routes>
  );
}

export function App() {
  return (
    <BrowserRouter>
      <AppProvider>
        <AppRoutes />
      </AppProvider>
    </BrowserRouter>
  );
}

export default App;
