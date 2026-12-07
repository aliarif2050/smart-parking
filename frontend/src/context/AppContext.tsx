import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { ApiError, authApi, ensureCsrfToken, lotsApi } from '../api/client';
import { wsClient, type WsStatus } from '../api/ws';
import type { HealthResponse, LotSummary, UserResponse } from '../types/api';

interface AppContextValue {
  user: UserResponse | null;
  authLoading: boolean;
  health: HealthResponse | null;
  lots: LotSummary[];
  lotsLoading: boolean;
  lotsError: string | null;
  selectedLotId: number;
  setSelectedLotId: (lotId: number) => void;
  wsStatus: WsStatus;
  connectionLost: boolean;
  scenarioTime: string | null;
  isReplayMode: boolean;
  updateScenarioTime: (iso: string, fromReplay?: boolean) => void;
  login: (email: string, password: string) => Promise<UserResponse>;
  register: (fullName: string, email: string, password: string) => Promise<UserResponse>;
  logout: () => Promise<void>;
  refreshAuth: () => Promise<void>;
  refreshLots: () => Promise<void>;
}

const AppContext = createContext<AppContextValue | undefined>(undefined);

export function AppProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [lots, setLots] = useState<LotSummary[]>([]);
  const [lotsLoading, setLotsLoading] = useState(true);
  const [lotsError, setLotsError] = useState<string | null>(null);
  const [selectedLotId, setSelectedLotId] = useState<number>(1);
  const [wsStatus, setWsStatus] = useState<WsStatus>(wsClient.getStatus());
  const [scenarioTime, setScenarioTime] = useState<string | null>(null);
  const [isReplayActive, setIsReplayActive] = useState(false);

  const refreshLots = useCallback(async () => {
    setLotsLoading(true);
    setLotsError(null);
    try {
      const data = await lotsApi.list();
      setLots(data);
      if (data.length > 0) {
        setSelectedLotId((prev) =>
          data.some((l) => l.id === prev) ? prev : data[0].id
        );
      }
    } catch (err) {
      const msg = err instanceof ApiError ? err.detail : 'Unable to load parking lots';
      setLotsError(msg);
    } finally {
      setLotsLoading(false);
    }
  }, []);

  const refreshAuth = useCallback(async () => {
    setAuthLoading(true);
    try {
      await ensureCsrfToken();
      const [me, healthData] = await Promise.allSettled([
        authApi.me(),
        authApi.health(),
      ]);
      if (me.status === 'fulfilled') {
        setUser(me.value);
      } else {
        setUser(null);
      }
      if (healthData.status === 'fulfilled') {
        setHealth(healthData.value);
      }
    } finally {
      setAuthLoading(false);
    }
  }, []);

  useEffect(() => {
    const unsub = wsClient.onStatusChange(setWsStatus);
    void refreshAuth();
    void refreshLots();
    return () => {
      unsub();
      wsClient.disconnect();
    };
  }, [refreshAuth, refreshLots]);

  useEffect(() => {
    if (user) {
      wsClient.connect();
    } else {
      wsClient.disconnect();
    }
  }, [user]);

  const login = useCallback(async (email: string, password: string) => {
    const loggedIn = await authApi.login(email, password);
    setUser(loggedIn);
    await ensureCsrfToken(true);
    return loggedIn;
  }, []);

  const register = useCallback(
    async (fullName: string, email: string, password: string) => {
      return authApi.register(fullName, email, password);
    },
    []
  );

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } finally {
      wsClient.disconnect();
      setUser(null);
      setIsReplayActive(false);
      setScenarioTime(null);
    }
  }, []);

  const updateScenarioTime = useCallback((iso: string, fromReplay = false) => {
    setScenarioTime(iso);
    if (fromReplay) {
      setIsReplayActive(true);
    }
  }, []);

  const isReplayMode =
    isReplayActive || health?.visionMode?.toLowerCase() === 'replay';
  const connectionLost = Boolean(user) && wsStatus === 'Reconnecting';

  return (
    <AppContext.Provider
      value={{
        user,
        authLoading,
        health,
        lots,
        lotsLoading,
        lotsError,
        selectedLotId,
        setSelectedLotId,
        wsStatus,
        connectionLost,
        scenarioTime,
        isReplayMode,
        updateScenarioTime,
        login,
        register,
        logout,
        refreshAuth,
        refreshLots,
      }}
    >
      {children}
    </AppContext.Provider>
  );
}

export function useApp(): AppContextValue {
  const ctx = useContext(AppContext);
  if (!ctx) {
    throw new Error('useApp must be used inside AppProvider');
  }
  return ctx;
}
