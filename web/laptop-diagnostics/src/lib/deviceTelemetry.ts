// Telemetry and hardware detection for browser-based laptop diagnostics
// Extracts deep hardware information (WebGL GPU unmasked renderer, OS, CPU cores, RAM, touchscreen, display resolution)

export interface LaptopHardwareInfo {
  device_type: 'laptop';
  is_browser: true;
  brand?: string;
  model?: string;
  declared_brand?: string;
  declared_model?: string;
  os: string;
  platform: string;
  gpu: string;
  gpu_vendor: string;
  cores: number;
  memory_gb?: number;
  screen: string;
  pixel_ratio: number;
  touchscreen: boolean;
  touch_points: number;
  browser: string;
  user_agent: string;
  hardware_summary: string;
}

export function detectGpu(): { renderer: string; vendor: string; cleanName: string } {
  try {
    if (typeof document === 'undefined') {
      return { renderer: 'Standard Graphics', vendor: 'Generic', cleanName: 'Integrated Graphics' };
    }
    const canvas = document.createElement('canvas');
    const gl = (canvas.getContext('webgl') || canvas.getContext('experimental-webgl')) as WebGLRenderingContext | null;
    if (!gl) {
      return { renderer: 'Standard Graphics', vendor: 'Generic', cleanName: 'Integrated Graphics' };
    }
    const debugInfo = gl.getExtension('WEBGL_debug_renderer_info');
    if (!debugInfo) {
      return { renderer: 'WebGL Supported', vendor: 'Generic', cleanName: 'Standard GPU' };
    }
    const rawRenderer = gl.getParameter(debugInfo.UNMASKED_RENDERER_WEBGL) || '';
    const rawVendor = gl.getParameter(debugInfo.UNMASKED_VENDOR_WEBGL) || '';

    // Robust extraction from ANGLE e.g.
    // "ANGLE (Intel, Intel(R) Iris(R) Xe Graphics (0x00009A49) Direct3D11 vs_5_0 ps_5_0, D3D11)"
    let clean = rawRenderer;
    if (rawRenderer.toUpperCase().startsWith('ANGLE')) {
      const inner = rawRenderer.replace(/^ANGLE\s*\((.*)\)$/i, '$1');
      if (inner.includes(',')) {
        const parts = inner.split(',');
        let rest = parts[1] || '';
        // Remove PCI ID like (0x00009A49)
        rest = rest.replace(/\(0x[0-9a-fA-F]+\)/g, '');
        // Remove Direct3D / OpenGL / Vulkan / shader artifacts
        rest = rest.replace(/\b(Direct3D\d*|D3D\d*|OpenGL|Vulkan|vs_\d+_\d+|ps_\d+_\d+)\b/gi, '');
        clean = rest.replace(/\s+/g, ' ').trim();
      }
    } else {
      clean = clean
        .replace(/\(0x[0-9a-fA-F]+\)/g, '')
        .replace(/vs_\d+_\d+\s+ps_\d+_\d+/gi, '')
        .replace(/\bDirect3D\d*\b/gi, '')
        .replace(/\bD3D\d*\b/gi, '')
        .replace(/\bOpenGL\b/gi, '')
        .replace(/\s+/g, ' ')
        .trim();
    }

    let vendor = 'Other';
    const lower = (rawRenderer + ' ' + rawVendor).toLowerCase();
    if (lower.includes('intel')) vendor = 'Intel';
    else if (lower.includes('nvidia') || lower.includes('geforce') || lower.includes('quadro') || lower.includes('rtx') || lower.includes('gtx')) vendor = 'NVIDIA';
    else if (lower.includes('amd') || lower.includes('radeon')) vendor = 'AMD';
    else if (lower.includes('apple') || lower.includes('m1') || lower.includes('m2') || lower.includes('m3') || lower.includes('m4')) vendor = 'Apple';

    return { renderer: rawRenderer, vendor, cleanName: clean || 'Standard GPU' };
  } catch {
    return { renderer: 'Standard Graphics', vendor: 'Generic', cleanName: 'Integrated Graphics' };
  }
}

export function detectOS(): { os: string; platform: string; isWindows: boolean; isMac: boolean; isLinux: boolean } {
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : '';
  const plat = typeof navigator !== 'undefined' ? (navigator.platform || '') : '';

  let os = 'Unknown OS';
  let isWindows = false;
  let isMac = false;
  let isLinux = false;

  if (/Windows NT 10.0/i.test(ua)) {
    os = 'Windows 10 / 11';
    isWindows = true;
  } else if (/Windows NT 6.3/i.test(ua)) {
    os = 'Windows 8.1';
    isWindows = true;
  } else if (/Windows NT 6.2/i.test(ua)) {
    os = 'Windows 8';
    isWindows = true;
  } else if (/Windows NT 6.1/i.test(ua)) {
    os = 'Windows 7';
    isWindows = true;
  } else if (/Windows/i.test(ua) || /Win/i.test(plat)) {
    os = 'Windows';
    isWindows = true;
  } else if (/Macintosh|Mac OS X/i.test(ua) || /Mac/i.test(plat)) {
    os = 'macOS';
    isMac = true;
  } else if (/CrOS/i.test(ua)) {
    os = 'ChromeOS';
    isLinux = true;
  } else if (/Linux/i.test(ua) || /Linux/i.test(plat)) {
    os = 'Linux';
    isLinux = true;
  }

  const bitness = /x64|x86_64|Win64|WOW64/i.test(ua) ? ' (64-bit)' : (/arm64/i.test(ua) ? ' (ARM64)' : '');
  const platform = isWindows ? 'Windows' : isMac ? 'macOS' : isLinux ? 'Linux' : plat || 'Desktop';

  return { os: `${os}${bitness}`, platform, isWindows, isMac, isLinux };
}

export function detectBrowser(): string {
  if (typeof navigator === 'undefined') return 'Browser';
  const ua = navigator.userAgent;
  const match = ua.match(/(Edg|Chrome|Firefox|Safari|Brave|OPR)\/(\d+)/i);
  if (match) {
    const name = match[1] === 'Edg' ? 'Edge' : match[1] === 'OPR' ? 'Opera' : match[1];
    return `${name} ${match[2]}`;
  }
  return 'Browser';
}

export async function detectHardwareBrandFromMedia(): Promise<string | null> {
  try {
    if (typeof navigator === 'undefined' || !navigator.mediaDevices?.enumerateDevices) {
      return null;
    }
    const devices = await navigator.mediaDevices.enumerateDevices();
    const brands = [
      { key: 'lenovo', name: 'Lenovo' },
      { key: 'thinkpad', name: 'Lenovo' },
      { key: 'dell', name: 'Dell' },
      { key: 'hp', name: 'HP' },
      { key: 'hewlett', name: 'HP' },
      { key: 'asus', name: 'Asus' },
      { key: 'acer', name: 'Acer' },
      { key: 'apple', name: 'Apple' },
      { key: 'surface', name: 'Microsoft Surface' },
      { key: 'samsung', name: 'Samsung' },
      { key: 'msi', name: 'MSI' },
    ];

    for (const d of devices) {
      const label = (d.label || '').toLowerCase();
      for (const b of brands) {
        if (label.includes(b.key)) {
          return b.name;
        }
      }
    }
  } catch (e) {
    console.debug('Media devices probe skipped:', e);
  }
  return null;
}

export async function requestDeviceHardwarePermissions(): Promise<{ brand: string | null; devicesCount: number; labels: string[] }> {
  try {
    if (typeof navigator !== 'undefined' && navigator.mediaDevices?.getUserMedia) {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: true });
      stream.getTracks().forEach((track) => track.stop());
      const brand = await detectHardwareBrandFromMedia();
      const devices = await navigator.mediaDevices.enumerateDevices();
      const labels = devices.map((d) => d.label).filter(Boolean);
      return { brand, devicesCount: devices.length, labels };
    }
  } catch (e) {
    console.warn('Device permission not granted:', e);
  }
  return { brand: null, devicesCount: 0, labels: [] };
}

export function getLaptopHardwareInfo(declaredBrand?: string | null, declaredModel?: string | null): LaptopHardwareInfo {
  const { os, platform, isMac } = detectOS();
  const gpuInfo = detectGpu();
  const cores = (typeof navigator !== 'undefined' && navigator.hardwareConcurrency) || 4;
  const memoryGb = (typeof navigator !== 'undefined' && (navigator as any).deviceMemory) || undefined;
  const touchPoints = (typeof navigator !== 'undefined' && navigator.maxTouchPoints) || 0;
  const touchscreen = touchPoints > 0;
  const screen = typeof window !== 'undefined' ? `${window.screen.width}x${window.screen.height}` : '1920x1080';
  const pixelRatio = typeof window !== 'undefined' ? (window.devicePixelRatio || 1) : 1;
  const browser = detectBrowser();
  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : '';

  // Determine brand & model
  let brand = declaredBrand || undefined;
  let model = declaredModel || undefined;

  if (!brand) {
    if (isMac) brand = 'Apple';
    else if (gpuInfo.vendor === 'Intel' || gpuInfo.vendor === 'AMD') brand = 'PC Laptop';
    else brand = 'Laptop';
  }

  if (!model) {
    if (isMac) model = `MacBook (${gpuInfo.cleanName})`;
    else model = `${os.split(' ')[0]} Laptop (${gpuInfo.cleanName})`;
  }

  const parts = [
    os,
    gpuInfo.cleanName,
    `${cores} Cores`,
    memoryGb ? `${memoryGb}GB RAM` : null,
    touchscreen ? `Touchscreen (${screen})` : `Display ${screen}`,
  ].filter(Boolean);

  const summary = parts.join(' • ');

  return {
    device_type: 'laptop',
    is_browser: true,
    brand,
    model,
    declared_brand: declaredBrand || undefined,
    declared_model: declaredModel || undefined,
    os,
    platform,
    gpu: gpuInfo.cleanName,
    gpu_vendor: gpuInfo.vendor,
    cores,
    memory_gb: memoryGb,
    screen,
    pixel_ratio: pixelRatio,
    touchscreen,
    touch_points: touchPoints,
    browser,
    user_agent: ua,
    hardware_summary: summary,
  };
}

export function parsePastedSystemInfo(rawText: string): { brand: string | null; model: string | null } {
  const text = (rawText || '').trim();
  if (!text) return { brand: null, model: null };

  const lines = text.split('\n').map((l) => l.trim()).filter(Boolean);
  let dataLine = '';

  for (const line of lines) {
    if (line.startsWith('PS ') || line.startsWith('>>') || line.includes('Get-CimInstance') || line.includes('Select-Object')) {
      continue;
    }
    if (/\b(Name|Version|Vendor|Manufacturer|Model)\b/i.test(line)) {
      continue;
    }
    if (/^[-=\s]+$/.test(line)) {
      continue;
    }
    dataLine = line;
    break;
  }

  if (!dataLine) {
    dataLine = lines[lines.length - 1] || text;
  }

  // Tokens e.g. ["83DV", "LOQ", "15IRX9", "LENOVO"]
  const tokens = dataLine.split(/\s+/);
  let brand: string | null = null;
  const modelTokens: string[] = [];

  const knownBrands = [
    { key: 'lenovo', name: 'Lenovo' },
    { key: 'dell', name: 'Dell' },
    { key: 'hp', name: 'HP' },
    { key: 'hewlett', name: 'HP' },
    { key: 'asus', name: 'Asus' },
    { key: 'acer', name: 'Acer' },
    { key: 'apple', name: 'Apple' },
    { key: 'surface', name: 'Microsoft Surface' },
    { key: 'microsoft', name: 'Microsoft' },
    { key: 'samsung', name: 'Samsung' },
    { key: 'msi', name: 'MSI' },
    { key: 'razer', name: 'Razer' },
    { key: 'alienware', name: 'Alienware' },
  ];

  for (const t of tokens) {
    const match = knownBrands.find((b) => b.key === t.toLowerCase());
    if (match) {
      brand = match.name;
    } else {
      modelTokens.push(t);
    }
  }

  // Filter out 4-character machine type codes like '83DV' if at start
  const cleanedModelTokens: string[] = [];
  for (let i = 0; i < modelTokens.length; i++) {
    const tok = modelTokens[i];
    if (i === 0 && /^[0-9A-Z]{4}$/i.test(tok) && modelTokens.length > 1) {
      continue;
    }
    cleanedModelTokens.push(tok);
  }

  const modelCore = cleanedModelTokens.join(' ').trim();
  let fullModel: string | null = null;

  if (brand && modelCore) {
    if (!modelCore.toLowerCase().startsWith(brand.toLowerCase())) {
      fullModel = `${brand} ${modelCore}`;
    } else {
      fullModel = modelCore;
    }
  } else if (modelCore) {
    fullModel = modelCore;
  } else if (brand) {
    fullModel = brand;
  }

  return { brand, model: fullModel };
}
