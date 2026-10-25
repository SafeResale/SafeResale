import { useEffect, useState } from "react";
import { Link } from "wouter";
import { motion } from "framer-motion";
import {
  Keyboard,
  MousePointer2,
  Camera,
  Mic,
  Volume2,
  Monitor,
  Battery,
  Wifi,
  Smartphone,
  Cpu,
  Laptop,
  Sparkles,
  Copy,
  ClipboardPaste,
  ShieldCheck,
  Check,
} from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Progress } from "@/components/ui/progress";
import { useTestContext, TestId, TestStatus } from "@/context/TestContext";
import { usePairing } from "@/context/PairingContext";
import { parsePastedSystemInfo } from "@/lib/deviceTelemetry";

const tests = [
  { id: 'keyboard',   num: 'T-01', label: 'KEYBOARD',  title: 'Keyboard',        description: 'Layouts, keys, modifiers',       icon: Keyboard,     path: '/test/keyboard' },
  { id: 'mouse',      num: 'T-02', label: 'MOUSE',     title: 'Mouse & Trackpad', description: 'Clicks, scroll, movement',      icon: MousePointer2, path: '/test/mouse' },
  { id: 'camera',     num: 'T-03', label: 'CAMERA',    title: 'Camera',           description: 'Video feed, resolution',        icon: Camera,       path: '/test/camera' },
  { id: 'microphone', num: 'T-04', label: 'MIC',       title: 'Microphone',       description: 'Audio input, levels',           icon: Mic,          path: '/test/microphone' },
  { id: 'speaker',    num: 'T-05', label: 'SPEAKER',   title: 'Speaker',          description: 'Stereo output, volume',         icon: Volume2,      path: '/test/speaker' },
  { id: 'display',    num: 'T-06', label: 'DISPLAY',   title: 'Display',          description: 'Colors, dead pixels, sharpness', icon: Monitor,     path: '/test/display' },
  { id: 'battery',    num: 'T-07', label: 'BATTERY',   title: 'Battery',          description: 'Health, charging status',       icon: Battery,      path: '/test/battery' },
  { id: 'network',    num: 'T-08', label: 'NETWORK',   title: 'Network',          description: 'Connection, speed',             icon: Wifi,         path: '/test/network' },
  { id: 'sensors',    num: 'T-09', label: 'SENSORS',   title: 'Sensors',          description: 'Motion, orientation, touch',    icon: Smartphone,   path: '/test/sensors' },
] as const;

/* Status LED dot */
function StatusLED({ status }: { status: TestStatus }) {
  const color = {
    working:     'var(--color-status-pass)',
    issue:       'var(--color-status-warn)',
    unsupported: 'var(--color-status-idle)',
    untested:    'var(--color-status-idle)',
  }[status];

  const pulse = status === 'working';

  return (
    <span className="relative flex h-2 w-2 flex-shrink-0" aria-hidden="true">
      {pulse && (
        <span
          className="absolute inline-flex h-full w-full rounded-full opacity-75"
          style={{ background: color, animation: 'led-pulse 2s ease-in-out infinite' }}
        />
      )}
      <span className="relative inline-flex h-2 w-2 rounded-full" style={{ background: color }} />
    </span>
  );
}

/* Status label badge */
function StatusLabel({ status }: { status: TestStatus }) {
  const map = {
    working:     { text: 'PASS',       color: 'var(--color-status-pass)' },
    issue:       { text: 'ISSUE',      color: 'var(--color-status-warn)' },
    unsupported: { text: 'N/A',        color: 'var(--color-status-idle)' },
    untested:    { text: 'UNTESTED',   color: 'var(--color-status-idle)' },
  };
  const { text, color } = map[status];
  return (
    <span
      className="font-mono text-[9px] tracking-[0.15em] font-medium select-none"
      style={{ color }}
    >
      {text}
    </span>
  );
}

const EASE = [0.22, 1, 0.36, 1] as const;

export function Dashboard() {
  const { results, resetAll } = useTestContext();
  const {
    reportProgress,
    isPaired,
    token,
    declaredBrand,
    declaredModel,
    hardwareInfo,
    setDeclaredBrand,
    setDeclaredModel,
    connectWithToken,
    detectHardwareWithPermission,
  } = usePairing();

  const [modelInput, setModelInput] = useState(declaredModel || '');
  const [tokenInput, setTokenInput] = useState(token || '');
  const [isDetecting, setIsDetecting] = useState(false);
  const [isConnectingToken, setIsConnectingToken] = useState(false);
  const [detectionMsg, setDetectionMsg] = useState<string | null>(null);
  const [copiedPs, setCopiedPs] = useState(false);

  useEffect(() => {
    if (isPaired) {
      reportProgress();
    }
  }, [isPaired, reportProgress]);

  useEffect(() => {
    if (declaredModel && !modelInput) {
      setModelInput(declaredModel);
    }
  }, [declaredModel]);

  const handleAskPermission = async () => {
    setIsDetecting(true);
    setDetectionMsg(null);
    try {
      const res = await detectHardwareWithPermission();
      if (res.brand) {
        setDeclaredBrand(res.brand);
        setDetectionMsg(`Device brand detected: ${res.brand} (from system media hardware)`);
      } else if (res.labels.length > 0) {
        setDetectionMsg(`Hardware devices probed (${res.labels.length} devices detected). You can select your model below.`);
      } else {
        setDetectionMsg("Permission granted. You can confirm your model below or paste your pairing token.");
      }
    } catch {
      setDetectionMsg("Could not probe hardware devices.");
    } finally {
      setIsDetecting(false);
    }
  };

  const handleModelInputChange = (val: string) => {
    const parsed = parsePastedSystemInfo(val);
    if (parsed.model && parsed.brand) {
      setModelInput(parsed.model);
      setDeclaredBrand(parsed.brand);
      setDeclaredModel(parsed.model);
      setDetectionMsg(`Parsed & fitted: ${parsed.model} (Brand: ${parsed.brand})`);
      return;
    }
    setModelInput(val);
  };

  const handlePasteModel = (e: React.ClipboardEvent<HTMLInputElement>) => {
    const pasted = e.clipboardData.getData('text');
    const parsed = parsePastedSystemInfo(pasted);
    if (parsed.model && parsed.brand) {
      e.preventDefault();
      setModelInput(parsed.model);
      setDeclaredBrand(parsed.brand);
      setDeclaredModel(parsed.model);
      setDetectionMsg(`Parsed & fitted: ${parsed.model} (Brand: ${parsed.brand})`);
    }
  };

  const handlePasteFromClipboardBtn = async () => {
    try {
      const text = await navigator.clipboard.readText();
      const parsed = parsePastedSystemInfo(text);
      if (parsed.model && parsed.brand) {
        setModelInput(parsed.model);
        setDeclaredBrand(parsed.brand);
        setDeclaredModel(parsed.model);
        setDetectionMsg(`Parsed & fitted: ${parsed.model} (Brand: ${parsed.brand})`);
      } else if (text.trim()) {
        handleModelInputChange(text);
      }
    } catch {
      setDetectionMsg("Clipboard permission denied. Please paste directly into the box using Ctrl+V.");
    }
  };

  const handleSaveModel = () => {
    const trimmed = modelInput.trim();
    if (!trimmed) return;
    const parsed = parsePastedSystemInfo(trimmed);
    if (parsed.model && parsed.brand) {
      setModelInput(parsed.model);
      setDeclaredBrand(parsed.brand);
      setDeclaredModel(parsed.model);
      setDetectionMsg(`Model confirmed: ${parsed.model}`);
      return;
    }
    const parts = trimmed.split(' ');
    const brand = parts[0] || 'Laptop';
    setDeclaredBrand(brand);
    setDeclaredModel(trimmed);
    setDetectionMsg(`Model confirmed: ${trimmed}`);
  };

  const handleConnectToken = async () => {
    if (!tokenInput.trim()) return;
    setIsConnectingToken(true);
    setDetectionMsg(null);
    try {
      const ok = await connectWithToken(tokenInput);
      if (ok) {
        setDetectionMsg("Successfully linked to SafeResale listing!");
      } else {
        setDetectionMsg("Invalid token. Please check the code or QR code.");
      }
    } finally {
      setIsConnectingToken(false);
    }
  };

  const handleCopyPs = () => {
    // Outputs clean "LENOVO LOQ 15IRX9" directly
    navigator.clipboard.writeText('(Get-CimInstance Win32_ComputerSystemProduct | ForEach-Object { "$($_.Vendor) $($_.Version)" })');
    setCopiedPs(true);
    setDetectionMsg('Command copied! Run in PowerShell, then paste the output in the box.');
    setTimeout(() => setCopiedPs(false), 2500);
  };

  const completedTests = Object.values(results).filter(s => s !== 'untested').length;
  const totalTests = Object.keys(results).length;
  const progressPercent = (completedTests / totalTests) * 100;

  return (
    <div className="flex flex-col gap-8">
      {/* Header */}
      <div className="flex flex-col gap-5 pb-6 border-b border-border">
        <div className="flex flex-col md:flex-row md:items-start justify-between gap-5">
          <div className="max-w-lg">
            <h1
              className="text-3xl font-bold tracking-tight mb-2 text-foreground"
              style={{ fontFamily: 'var(--font-display)' }}
            >
              Hardware Diagnostics
            </h1>
            <p className="text-muted-foreground text-[0.9rem] leading-relaxed">
              Verify every input, output, and sensor on your laptop. Fast, local, and precise.
            </p>
          </div>
          <div className="flex items-center gap-2.5 shrink-0">
            <Button
              variant="outline"
              size="sm"
              onClick={resetAll}
              className="h-8 px-3 text-xs font-medium"
            >
              Reset All
            </Button>
            <Button asChild size="sm" className="h-8 px-3 text-xs font-medium">
              <Link href="/results">View Report</Link>
            </Button>
          </div>
        </div>

        {/* Progress readout */}
        <div className="flex flex-col gap-1.5">
          <div className="flex justify-between items-center">
            <span className="font-mono text-[10px] tracking-[0.14em] text-muted-foreground uppercase">
              Progress
            </span>
            <span className="font-mono text-[10px] tracking-[0.14em] text-primary">
              {completedTests}/{totalTests} · {Math.round(progressPercent)}%
            </span>
          </div>
          <Progress value={progressPercent} className="h-[3px] bg-secondary" />
        </div>
      </div>

      {/* Laptop Model & Identification Card */}
      <div className="rounded-lg border border-primary/30 bg-card p-4 sm:p-5 flex flex-col gap-4 shadow-sm">
        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3 pb-3 border-b border-border">
          <div className="flex items-center gap-2.5">
            <div className="p-2 rounded-md bg-primary/10 text-primary">
              <Laptop className="w-5 h-5" />
            </div>
            <div>
              <div className="flex items-center gap-2 flex-wrap">
                <h2 className="text-base font-bold text-foreground">
                  {declaredModel ? `Laptop: ${declaredModel}` : 'Identify Laptop Model & Brand'}
                </h2>
                {isPaired && (
                  <span className="text-[10px] font-mono bg-emerald-500/10 text-emerald-600 border border-emerald-500/20 px-2 py-0.5 rounded-full font-medium flex items-center gap-1">
                    <ShieldCheck className="w-3 h-3" /> Linked to Listing
                  </span>
                )}
              </div>
              <p className="text-xs text-muted-foreground mt-0.5 font-mono">
                {hardwareInfo.hardware_summary}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2 shrink-0">
            <Button
              variant="outline"
              size="sm"
              onClick={handleAskPermission}
              disabled={isDetecting}
              className="h-8 text-xs gap-1.5 font-medium"
            >
              <Sparkles className="w-3.5 h-3.5 text-primary" />
              {isDetecting ? 'Probing Devices…' : 'Ask Permission to Detect'}
            </Button>
          </div>
        </div>

        {/* Quick confirmation / edit interface */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4 text-xs">
          <div className="flex flex-col gap-2">
            <div className="flex items-center justify-between">
              <label className="font-mono text-[10px] uppercase tracking-wider text-muted-foreground font-semibold">
                Laptop Model Name / Paste Command Output
              </label>
              <button
                type="button"
                onClick={handlePasteFromClipboardBtn}
                className="text-[11px] text-primary hover:underline flex items-center gap-1 font-mono"
              >
                <ClipboardPaste className="w-3 h-3" /> Paste Output
              </button>
            </div>

            <div className="flex gap-2">
              <Input
                value={modelInput}
                onChange={(e) => handleModelInputChange(e.target.value)}
                onPaste={handlePasteModel}
                placeholder="Paste command output or type e.g. Lenovo LOQ 15IRX9"
                className="h-8 text-xs font-medium"
              />
              <Button
                size="sm"
                onClick={handleSaveModel}
                className="h-8 px-3 text-xs font-medium shrink-0"
              >
                Save
              </Button>
            </div>

            {/* Quick suggestion chips matching your exact laptop and specs */}
            <div className="flex flex-wrap items-center gap-1.5 pt-1">
              <span className="text-[10px] text-muted-foreground font-mono">Quick select:</span>
              {[
                'Lenovo LOQ 15IRX9',
                'Lenovo LOQ 15',
                'Lenovo Legion 5',
                'Lenovo Yoga 9i (14)',
                'Dell XPS 15',
                'HP Spectre x360',
              ].map((s) => (
                <button
                  key={s}
                  type="button"
                  onClick={() => {
                    setModelInput(s);
                    setDeclaredBrand(s.split(' ')[0]);
                    setDeclaredModel(s);
                    setDetectionMsg(`Selected: ${s}`);
                  }}
                  className={`text-[11px] px-2 py-0.5 rounded border transition-colors font-medium ${
                    declaredModel === s
                      ? 'bg-primary text-primary-foreground border-primary'
                      : 'bg-secondary/60 text-foreground border-border hover:border-primary/50'
                  }`}
                >
                  {s}
                </button>
              ))}
            </div>
          </div>

          {/* Token connect or Windows PowerShell helper */}
          <div className="flex flex-col gap-2 bg-secondary/30 p-3 rounded-md border border-border/50">
            <div className="flex items-center justify-between">
              <span className="font-mono text-[10px] uppercase tracking-wider text-muted-foreground font-semibold">
                Query PowerShell or Link Token
              </span>
              <button
                type="button"
                onClick={handleCopyPs}
                className="text-[11px] text-primary hover:underline flex items-center gap-1 font-mono font-semibold"
                title="Copies a 1-line PowerShell command that outputs your exact model (e.g. LENOVO LOQ 15IRX9)"
              >
                <Copy className="w-3 h-3" /> {copiedPs ? 'Copied Command!' : 'Copy Clean PowerShell'}
              </button>
            </div>

            <div className="flex gap-2">
              <Input
                value={tokenInput}
                onChange={(e) => setTokenInput(e.target.value)}
                placeholder="Paste token from SafeResale app"
                className="h-8 text-xs font-mono"
              />
              <Button
                variant="secondary"
                size="sm"
                onClick={handleConnectToken}
                disabled={isConnectingToken || !tokenInput.trim()}
                className="h-8 px-3 text-xs font-medium shrink-0"
              >
                {isConnectingToken ? 'Linking…' : 'Connect'}
              </Button>
            </div>

            {detectionMsg && (
              <p className="text-[11px] text-emerald-600 dark:text-emerald-400 font-mono">
                {detectionMsg}
              </p>
            )}
          </div>
        </div>
      </div>

      {/* Test grid */}
      <motion.div
        className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-3"
        initial="hidden"
        animate="show"
        variants={{
          hidden: {},
          show: { transition: { staggerChildren: 0.05 } },
        }}
      >
        {tests.map((test) => {
          const Icon = test.icon;
          const status = results[test.id as TestId];

          return (
            <motion.div
              key={test.id}
              variants={{
                hidden: { opacity: 0, y: 12 },
                show:   { opacity: 1, y: 0, transition: { duration: 0.4, ease: EASE } },
              }}
            >
              <Link href={test.path}>
                <div
                  className="group relative p-5 rounded-lg border border-border bg-card cursor-pointer h-full flex flex-col gap-4 transition-all duration-200 hover:border-primary/50 hover:shadow-md"
                  style={{ transitionTimingFunction: 'cubic-bezier(0.22, 1, 0.36, 1)' }}
                  onMouseEnter={(e) => (e.currentTarget.style.transform = 'translateY(-2px)')}
                  onMouseLeave={(e) => (e.currentTarget.style.transform = 'translateY(0)')}
                >
                  {/* Card header */}
                  <div className="flex items-center justify-between">
                    <div className="flex items-center gap-2">
                      <StatusLED status={status} />
                      <span className="font-mono text-[9px] tracking-[0.16em] text-muted-foreground select-none">
                        {test.num} {test.label}
                      </span>
                    </div>
                    <StatusLabel status={status} />
                  </div>

                  {/* Card body */}
                  <div className="flex items-center gap-3">
                    <div
                      className="p-2.5 rounded-md bg-secondary text-muted-foreground group-hover:bg-primary group-hover:text-primary-foreground transition-all duration-200 flex-shrink-0"
                    >
                      <Icon className="w-5 h-5" strokeWidth={1.5} />
                    </div>
                    <div>
                      <h3
                        className="font-semibold text-sm text-foreground group-hover:text-primary transition-colors duration-200 leading-tight mb-0.5"
                        style={{ fontFamily: 'var(--font-display)' }}
                      >
                        {test.title}
                      </h3>
                      <p className="text-[0.75rem] text-muted-foreground leading-snug">
                        {test.description}
                      </p>
                    </div>
                  </div>
                </div>
              </Link>
            </motion.div>
          );
        })}
      </motion.div>
    </div>
  );
}
