import React, { createContext, useContext, useEffect, useState, useCallback, useMemo, ReactNode } from 'react';
import { getLaptopHardwareInfo, LaptopHardwareInfo, requestDeviceHardwarePermissions } from '@/lib/deviceTelemetry';

export function getApiBase(): string {
  if (typeof window === 'undefined') return 'http://localhost:8000';
  if ((import.meta as any).env?.VITE_API_BASE) {
    return ((import.meta as any).env.VITE_API_BASE as string).replace(/\/$/, '');
  }
  if (window.location.hostname === 'localhost' || window.location.hostname === '127.0.0.1') {
    return 'http://localhost:8000';
  }
  return `${window.location.origin}/api`;
}

interface PairingContextType {
  token: string | null;
  sessionId: string | null;
  listingId: string | null;
  declaredBrand: string | null;
  declaredModel: string | null;
  listingTitle: string | null;
  hardwareInfo: LaptopHardwareInfo;
  isPaired: boolean;
  isPairing: boolean;
  pairingError: string | null;
  setDeclaredBrand: (brand: string) => void;
  setDeclaredModel: (model: string) => void;
  connectWithToken: (token: string) => Promise<boolean>;
  detectHardwareWithPermission: () => Promise<{ brand: string | null; labels: string[] }>;
  reportProgress: () => Promise<void>;
  submitResults: (tests: any[]) => Promise<{ score: number; received: boolean }>;
}

const PairingContext = createContext<PairingContextType | undefined>(undefined);

export function PairingProvider({ children }: { children: ReactNode }) {
  const [token, setToken] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    const urlParams = new URLSearchParams(window.location.search);
    const qToken = urlParams.get('token');
    if (qToken) {
      localStorage.setItem('saferesale_pairing_token', qToken);
      return qToken;
    }
    return localStorage.getItem('saferesale_pairing_token') || null;
  });

  const [sessionId, setSessionId] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    return localStorage.getItem('saferesale_session_id') || null;
  });

  const [listingId, setListingId] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    return localStorage.getItem('saferesale_listing_id') || null;
  });

  const [declaredBrand, setDeclaredBrandState] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    return localStorage.getItem('saferesale_declared_brand') || null;
  });

  const [declaredModel, setDeclaredModelState] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    return localStorage.getItem('saferesale_declared_model') || null;
  });

  const [listingTitle, setListingTitle] = useState<string | null>(() => {
    if (typeof window === 'undefined') return null;
    return localStorage.getItem('saferesale_listing_title') || null;
  });

  const [isPaired, setIsPaired] = useState<boolean>(false);
  const [isPairing, setIsPairing] = useState<boolean>(false);
  const [pairingError, setPairingError] = useState<string | null>(null);

  const setDeclaredBrand = useCallback((brand: string) => {
    setDeclaredBrandState(brand);
    localStorage.setItem('saferesale_declared_brand', brand);
  }, []);

  const setDeclaredModel = useCallback((model: string) => {
    setDeclaredModelState(model);
    localStorage.setItem('saferesale_declared_model', model);
  }, []);

  const hardwareInfo = useMemo(() => {
    return getLaptopHardwareInfo(declaredBrand, declaredModel);
  }, [declaredBrand, declaredModel]);

  // Automatically attempt pairing whenever token is available
  useEffect(() => {
    if (!token) return;

    let isMounted = true;
    const pairDevice = async () => {
      setIsPairing(true);
      setPairingError(null);
      const apiBase = getApiBase();
      const currentHw = getLaptopHardwareInfo(declaredBrand, declaredModel);

      try {
        const pairRes = await fetch(`${apiBase}/diagnosis/pair`, {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            token,
            device: currentHw,
            device_id: 'laptop_web_' + (navigator.hardwareConcurrency || 'x') + '_' + window.screen.width,
          }),
        });

        if (pairRes.ok) {
          const data = await pairRes.json();
          if (!isMounted) return;
          const sid = data.session?._id;
          const lid = data.listing_id || data.session?.listing_id;
          if (sid) {
            setSessionId(sid);
            localStorage.setItem('saferesale_session_id', sid);
          }
          if (lid) {
            setListingId(lid);
            localStorage.setItem('saferesale_listing_id', lid);
          }
          if (data.declared_brand) {
            setDeclaredBrandState(data.declared_brand);
            localStorage.setItem('saferesale_declared_brand', data.declared_brand);
          }
          if (data.declared_model) {
            setDeclaredModelState(data.declared_model);
            localStorage.setItem('saferesale_declared_model', data.declared_model);
          }
          if (data.title) {
            setListingTitle(data.title);
            localStorage.setItem('saferesale_listing_title', data.title);
          }
          setIsPaired(true);
          return;
        }

        // If token already paired, check existing session by token
        const lookupRes = await fetch(`${apiBase}/diagnosis/session-by-token?token=${encodeURIComponent(token)}`);
        if (lookupRes.ok) {
          const data = await lookupRes.json();
          if (!isMounted) return;
          const sid = data.session?._id;
          const lid = data.listing_id || data.session?.listing_id;
          if (sid) {
            setSessionId(sid);
            localStorage.setItem('saferesale_session_id', sid);
          }
          if (lid) {
            setListingId(lid);
            localStorage.setItem('saferesale_listing_id', lid);
          }
          if (data.declared_brand) {
            setDeclaredBrandState(data.declared_brand);
            localStorage.setItem('saferesale_declared_brand', data.declared_brand);
          }
          if (data.declared_model) {
            setDeclaredModelState(data.declared_model);
            localStorage.setItem('saferesale_declared_model', data.declared_model);
          }
          if (data.title) {
            setListingTitle(data.title);
            localStorage.setItem('saferesale_listing_title', data.title);
          }
          setIsPaired(true);
        } else {
          const errData = await lookupRes.json().catch(() => null);
          if (isMounted) {
            setPairingError(errData?.detail?.message || 'Invalid or expired pairing token.');
          }
        }
      } catch (err: any) {
        if (isMounted) {
          setPairingError(err?.message || 'Could not connect to SafeResale server.');
        }
      } finally {
        if (isMounted) setIsPairing(false);
      }
    };

    pairDevice();
    return () => { isMounted = false; };
  }, [token, declaredBrand, declaredModel]);

  const connectWithToken = useCallback(async (newToken: string) => {
    const trimmed = newToken.trim();
    if (!trimmed) return false;
    setToken(trimmed);
    localStorage.setItem('saferesale_pairing_token', trimmed);
    setIsPairing(true);
    setPairingError(null);
    const apiBase = getApiBase();

    try {
      const lookupRes = await fetch(`${apiBase}/diagnosis/session-by-token?token=${encodeURIComponent(trimmed)}`);
      if (lookupRes.ok) {
        const data = await lookupRes.json();
        const sid = data.session?._id;
        const lid = data.listing_id || data.session?.listing_id;
        if (sid) {
          setSessionId(sid);
          localStorage.setItem('saferesale_session_id', sid);
        }
        if (lid) {
          setListingId(lid);
          localStorage.setItem('saferesale_listing_id', lid);
        }
        if (data.declared_brand) {
          setDeclaredBrandState(data.declared_brand);
          localStorage.setItem('saferesale_declared_brand', data.declared_brand);
        }
        if (data.declared_model) {
          setDeclaredModelState(data.declared_model);
          localStorage.setItem('saferesale_declared_model', data.declared_model);
        }
        if (data.title) {
          setListingTitle(data.title);
          localStorage.setItem('saferesale_listing_title', data.title);
        }
        setIsPaired(true);
        return true;
      } else {
        const err = await lookupRes.json().catch(() => null);
        setPairingError(err?.detail?.message || 'Invalid or expired pairing token');
        return false;
      }
    } catch (e: any) {
      setPairingError(e?.message || 'Could not connect to SafeResale server');
      return false;
    } finally {
      setIsPairing(false);
    }
  }, []);

  const detectHardwareWithPermission = useCallback(async () => {
    const res = await requestDeviceHardwarePermissions();
    if (res.brand) {
      setDeclaredBrand(res.brand);
    }
    return { brand: res.brand, labels: res.labels };
  }, [setDeclaredBrand]);

  const reportProgress = useCallback(async () => {
    if (!sessionId || !token) return;
    try {
      const apiBase = getApiBase();
      await fetch(`${apiBase}/diagnosis/sessions/${sessionId}/progress`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ token }),
      });
    } catch (e) {
      console.warn('Progress report error:', e);
    }
  }, [sessionId, token]);

  const submitResults = useCallback(async (tests: any[]) => {
    if (!sessionId || !token) {
      throw new Error('Not connected to a SafeResale session. Please ensure token is valid.');
    }
    const apiBase = getApiBase();
    const deviceInfo = getLaptopHardwareInfo(declaredBrand, declaredModel);

    const res = await fetch(`${apiBase}/diagnosis/sessions/${sessionId}/results`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        token,
        tests,
        category: 'laptop',
        device: deviceInfo,
      }),
    });

    if (!res.ok) {
      const err = await res.json().catch(() => ({}));
      throw new Error(err?.detail?.message || `Failed to submit results (${res.status})`);
    }

    const data = await res.json();
    return {
      score: Math.round(data.diagnostic_score ?? 0),
      received: !!data.received,
    };
  }, [sessionId, token, declaredBrand, declaredModel]);

  return (
    <PairingContext.Provider
      value={{
        token,
        sessionId,
        listingId,
        declaredBrand,
        declaredModel,
        listingTitle,
        hardwareInfo,
        isPaired,
        isPairing,
        pairingError,
        setDeclaredBrand,
        setDeclaredModel,
        connectWithToken,
        detectHardwareWithPermission,
        reportProgress,
        submitResults,
      }}
    >
      {children}
    </PairingContext.Provider>
  );
}

export function usePairing() {
  const ctx = useContext(PairingContext);
  if (!ctx) throw new Error('usePairing must be used within PairingProvider');
  return ctx;
}
