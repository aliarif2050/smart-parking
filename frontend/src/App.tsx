import { BrowserRouter, Route, Routes } from 'react-router-dom';
import { Layout } from './components/Layout';
import { AppProvider } from './context/AppContext';
import { AdminAlertsPage } from './pages/AdminAlertsPage';
import { EntranceDisplayPage } from './pages/EntranceDisplayPage';
import { GuardWorkQueuePage } from './pages/GuardWorkQueuePage';
import { LiveMonitorPage } from './pages/LiveMonitorPage';
import { LoginPage } from './pages/LoginPage';
import { LotsOverviewPage } from './pages/LotsOverviewPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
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

        {/* M4 Driver placeholders */}
        <Route
          path="/book/:lotId"
          element={
            <PlaceholderPage
              title="Advance Slot Booking"
              milestone="Milestone M4"
              description="Driver advance booking with half-open [start, end) time windows and pessimistic slot locking arrives in Milestone M4."
            />
          }
        />
        <Route
          path="/my/bookings"
          element={
            <PlaceholderPage
              title="My Bookings"
              milestone="Milestone M4"
              description="Driver booking history and cancellation controls arrive in Milestone M4."
            />
          }
        />
        <Route
          path="/my/sessions"
          element={
            <PlaceholderPage
              title="My Sessions & Payments"
              milestone="Milestone M4"
              description="Driver active stays, simulated payment checkout, and receipt links arrive in Milestone M4."
            />
          }
        />
        <Route
          path="/receipt/:no"
          element={
            <PlaceholderPage
              title="Printable Parking Receipt"
              milestone="Milestone M4"
              description="Detailed fee breakdown and printable parking receipt view arrive in Milestone M4."
            />
          }
        />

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
        <Route
          path="/admin"
          element={
            <PlaceholderPage
              title="Admin Analytics Dashboard"
              milestone="Milestone M5"
              description="Day-by-hour occupancy heatmaps, section utilisation, dwell statistics, revenue charts, and 8-week weighted forecasts arrive in Milestone M5."
            />
          }
        />
        <Route path="/admin/alerts" element={<AdminAlertsPage />} />
        <Route
          path="/admin/reports"
          element={
            <PlaceholderPage
              title="Admin Reports & CSV Export"
              milestone="Milestone M5"
              description="Formula-safe CSV session reports and period analytics arrive in Milestone M5."
            />
          }
        />
        <Route
          path="/admin/setup"
          element={
            <PlaceholderPage
              title="Admin Setup & Configuration"
              milestone="Milestone M5"
              description="CRUD management for parking lots, sections, slots, tariffs, user accounts, and flagged plates arrives in Milestone M5."
            />
          }
        />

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
