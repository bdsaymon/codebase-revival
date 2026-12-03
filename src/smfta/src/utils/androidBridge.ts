/**
 * Android Native WebView Bridge (window.SMFTAApkBridge)
 * Provides clipboard, TTS, SpeechRecognition polyfills, and environment helpers
 * when running inside the Android WebView container, falling back to standard
 * Web APIs in browsers.
 */
import { APP_VERSION } from '../version';

interface SMFTAApkBridgeInterface {
  copyToClipboard?: (text: string) => boolean;
  speakText?: (text: string, lang: string) => boolean;
  stopSpeech?: () => void;
  startWebSpeechRecognition?: (
    lang: string,
    continuous: boolean,
    interimResults: boolean
  ) => boolean;
  stopWebSpeechRecognition?: () => void;
  abortWebSpeechRecognition?: () => void;
  showToast?: (message: string) => void;
  vibrate?: (ms: number) => void;
  getAppInfo?: () => string;
}

declare global {
  interface Window {
    SMFTAApkBridge?: SMFTAApkBridgeInterface;
    __onSmftaNativeSpeechEvent?: (payloadJson: string) => void;
    __onSmftaNativeTtsEvent?: (payloadJson: string) => void;
  }
}

export function isAndroidNativeApp(): boolean {
  return typeof window !== 'undefined' && Boolean(window.SMFTAApkBridge);
}

let activeNativeTtsEndCallback: (() => void) | null = null;
let activeNativeTtsStartCallback: (() => void) | null = null;
let activeNativeTtsTimer: number | null = null;

// eslint-disable-next-line @typescript-eslint/no-explicit-any
let activeSpeechRecInstance: any = null;

function clearNativeTtsTimer() {
  if (activeNativeTtsTimer !== null && typeof window !== 'undefined') {
    window.clearTimeout(activeNativeTtsTimer);
    activeNativeTtsTimer = null;
  }
}

/**
 * Installs Web Speech API (`window.SpeechRecognition`, `window.webkitSpeechRecognition`)
 * and SpeechSynthesis (`window.speechSynthesis`, `window.SpeechSynthesisUtterance`)
 * polyfills backed by Android's native `SpeechRecognizer` and `TextToSpeech`
 * whenever running inside the Android APK WebView (`window.SMFTAApkBridge`).
 *
 * Also coordinates microphone ownership so tapping Voice Typing (`toggleMic`) or
 * opening Direct Live Voice (`LiveVoiceOverlay`) automatically pauses the background
 * wake-word loop and streams real-time Android speech transcripts to the Web UI.
 */
export function initAndroidNativeBridge(): void {
  if (typeof window === 'undefined' || !window.SMFTAApkBridge) return;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const win = window as any;

  // 1. Install Native TTS Event Callback from Android UtteranceProgressListener
  win.__onSmftaNativeTtsEvent = (payloadJson: string) => {
    try {
      const data =
        typeof payloadJson === 'string' ? JSON.parse(payloadJson) : payloadJson;
      const type = String(data?.type || '');
      if (type === 'start') {
        activeNativeTtsStartCallback?.();
      } else if (type === 'end' || type === 'error') {
        clearNativeTtsTimer();
        const cb = activeNativeTtsEndCallback;
        activeNativeTtsEndCallback = null;
        activeNativeTtsStartCallback = null;
        cb?.();
      }
    } catch {
      // Ignore malformed event
    }
  };

  // 2. Install Native SpeechRecognition Event Callback from Android SpeechRecognizer
  win.__onSmftaNativeSpeechEvent = (payloadJson: string) => {
    const inst = activeSpeechRecInstance;
    if (!inst) return;
    try {
      const data =
        typeof payloadJson === 'string' ? JSON.parse(payloadJson) : payloadJson;
      const type = String(data?.type || '');
      if (type === 'start') {
        inst.onstart?.(new Event('start'));
      } else if (type === 'result') {
        const transcript = String(data?.transcript || '').trim();
        const isFinal = Boolean(data?.isFinal);
        if (!transcript) return;
        const resultItem = {
          0: { transcript, confidence: 0.95 },
          isFinal,
          length: 1,
        };
        const eventObj = {
          resultIndex: 0,
          results: [resultItem],
        };
        inst.onresult?.(eventObj);
      } else if (type === 'error') {
        const errCode = String(data?.error || 'audio-capture');
        inst.onerror?.({ error: errCode, message: errCode });
      } else if (type === 'end' || type === 'abort') {
        if (activeSpeechRecInstance === inst) {
          activeSpeechRecInstance = null;
        }
        inst.onend?.(new Event('end'));
      }
    } catch {
      // Ignore malformed event
    }
  };

  // 3. Polyfill window.SpeechRecognition & window.webkitSpeechRecognition in Android WebView
  if (typeof window.SMFTAApkBridge.startWebSpeechRecognition === 'function') {
    class AndroidNativeSpeechRecognitionPolyfill {
      public continuous = false;
      public interimResults = true;
      public lang = 'bn-BD';
      public maxAlternatives = 1;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onstart: ((ev: any) => void) | null = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onresult: ((ev: any) => void) | null = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onerror: ((ev: any) => void) | null = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onend: ((ev: any) => void) | null = null;

      public start() {
        // eslint-disable-next-line @typescript-eslint/no-this-alias
        activeSpeechRecInstance = this;
        const started = window.SMFTAApkBridge?.startWebSpeechRecognition?.(
          this.lang || 'bn-BD',
          Boolean(this.continuous),
          Boolean(this.interimResults)
        );
        if (!started) {
          window.setTimeout(() => {
            this.onerror?.({ error: 'not-allowed', message: 'Microphone permission required' });
            this.onend?.(new Event('end'));
          }, 50);
        }
      }

      public stop() {
        window.SMFTAApkBridge?.stopWebSpeechRecognition?.();
      }

      public abort() {
        if (activeSpeechRecInstance === this) {
          activeSpeechRecInstance = null;
        }
        window.SMFTAApkBridge?.abortWebSpeechRecognition?.();
        window.setTimeout(() => {
          this.onend?.(new Event('end'));
        }, 20);
      }
    }

    win.SpeechRecognition = AndroidNativeSpeechRecognitionPolyfill;
    win.webkitSpeechRecognition = AndroidNativeSpeechRecognitionPolyfill;
  }

  // 4. Polyfill window.speechSynthesis & window.SpeechSynthesisUtterance in Android WebView
  if (!('speechSynthesis' in window) || !win.speechSynthesis) {
    class PolyfillSpeechSynthesisUtterance {
      public text: string;
      public lang = 'bn-BD';
      public rate = 1.0;
      public pitch = 1.0;
      public volume = 1.0;
      public voice: unknown = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onstart: ((ev?: any) => void) | null = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onend: ((ev?: any) => void) | null = null;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      public onerror: ((ev?: any) => void) | null = null;

      constructor(text = '') {
        this.text = text;
      }
    }

    if (!win.SpeechSynthesisUtterance) {
      win.SpeechSynthesisUtterance = PolyfillSpeechSynthesisUtterance;
    }

    const synthPolyfill = {
      speaking: false,
      pending: false,
      paused: false,
      onvoiceschanged: null as (() => void) | null,
      getVoices: () => [
        {
          name: 'Android Native Bangla (bn-BD)',
          lang: 'bn-BD',
          default: true,
          localService: true,
          voiceURI: 'android-native-bn-BD',
        },
        {
          name: 'Android Native English (en-US)',
          lang: 'en-US',
          default: false,
          localService: true,
          voiceURI: 'android-native-en-US',
        },
      ],
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      speak: (utterance: any) => {
        const txt = String(utterance?.text || '').trim();
        if (!txt) {
          utterance?.onend?.();
          return;
        }
        const lang = String(utterance?.lang || 'bn-BD');
        synthPolyfill.speaking = true;
        activeNativeTtsStartCallback = () => {
          utterance?.onstart?.();
        };
        speakNative(txt, lang, () => {
          synthPolyfill.speaking = false;
          utterance?.onend?.();
        });
      },
      cancel: () => {
        synthPolyfill.speaking = false;
        stopNativeSpeech();
      },
      pause: () => {},
      resume: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
    };

    try {
      Object.defineProperty(window, 'speechSynthesis', {
        value: synthPolyfill,
        configurable: true,
        writable: true,
      });
    } catch {
      win.speechSynthesis = synthPolyfill;
    }
  }
}

export async function copyToClipboard(text: string): Promise<boolean> {
  try {
    if (window.SMFTAApkBridge?.copyToClipboard) {
      return window.SMFTAApkBridge.copyToClipboard(text);
    }
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    document.body.removeChild(ta);
    return true;
  } catch {
    return false;
  }
}

export function speakNative(
  text: string,
  lang: string = 'bn-BD',
  onEnd?: () => void
): boolean {
  try {
    const clean = text
      .replace(/```[\s\S]*?```/g, ' কোড ব্লক ')
      .replace(/[*#_`~>]/g, '')
      .trim();

    if (!clean) {
      onEnd?.();
      return false;
    }

    if (window.SMFTAApkBridge?.speakText) {
      clearNativeTtsTimer();
      let finished = false;
      const finishOnce = () => {
        if (finished) return;
        finished = true;
        clearNativeTtsTimer();
        if (activeNativeTtsEndCallback === finishOnce) {
          activeNativeTtsEndCallback = null;
        }
        onEnd?.();
      };
      activeNativeTtsEndCallback = finishOnce;

      const ok = window.SMFTAApkBridge.speakText(clean, lang);
      if (ok) {
        // Safety fallback timeout in case UtteranceProgressListener does not fire on an older OEM ROM
        const fallbackMs = Math.min(35000, Math.max(2500, clean.length * 85 + 800));
        activeNativeTtsTimer = window.setTimeout(finishOnce, fallbackMs);
        return true;
      } else {
        activeNativeTtsEndCallback = null;
      }
    }

    if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
      const u = new SpeechSynthesisUtterance(clean);
      u.lang = lang;
      u.rate = 1.0;
      if (onEnd) {
        u.onend = () => onEnd();
        u.onerror = () => onEnd();
      }
      window.speechSynthesis.speak(u);
      return true;
    }
  } catch {
    onEnd?.();
  }
  return false;
}

export function stopNativeSpeech(): void {
  try {
    clearNativeTtsTimer();
    const cb = activeNativeTtsEndCallback;
    activeNativeTtsEndCallback = null;
    activeNativeTtsStartCallback = null;
    if (window.SMFTAApkBridge?.stopSpeech) {
      window.SMFTAApkBridge.stopSpeech();
    }
    cb?.();
  } catch {
    // Ignore errors
  }
}

export function triggerHaptic(ms: number = 25): void {
  try {
    if (window.SMFTAApkBridge?.vibrate) {
      window.SMFTAApkBridge.vibrate(ms);
      return;
    }
    if (navigator.vibrate) {
      navigator.vibrate(ms);
    }
  } catch {
    // Ignore
  }
}

export function getApkEnvironmentInfo(): {
  isApk: boolean;
  appName: string;
  appVersion: string;
  engine: string;
} {
  try {
    if (window.SMFTAApkBridge?.getAppInfo) {
      const info = JSON.parse(window.SMFTAApkBridge.getAppInfo());
      return {
        isApk: true,
        appName: info.appName || 'SMFTA AI Pro',
        appVersion: info.version || APP_VERSION,
        engine: info.engine || 'Android Native WebView',
      };
    }
  } catch {
    // Fallback
  }
  return {
    isApk: false,
    appName: 'SMFTA AI Pro',
    appVersion: APP_VERSION,
    engine: 'Web Browser',
  };
}

// Auto-initialize polyfills as soon as this module is loaded in the Android APK WebView
if (typeof window !== 'undefined' && window.SMFTAApkBridge) {
  initAndroidNativeBridge();
}
