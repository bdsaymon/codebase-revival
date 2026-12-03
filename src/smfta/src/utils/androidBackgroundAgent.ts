import { AppSettings } from '../types';

export type WakeWordName = 'SMFT' | 'My Agent';

export interface WakeWordConfig {
  wakeWordEnabled: boolean;
  smftWakeWordEnabled: boolean;
  myAgentWakeWordEnabled: boolean;
}

export interface WakeWordMatchResult {
  matched: boolean;
  wakeWord: WakeWordName | null;
  commandAfterWakeWord: string;
  normalizedTranscript: string;
}

export type AndroidAutomationActionType =
  | 'open_app'
  | 'click'
  | 'navigate'
  | 'scroll'
  | 'enter_text'
  | 'back'
  | 'read_ui'
  | 'multi_step';

export interface AndroidAutomationStep {
  type: Exclude<AndroidAutomationActionType, 'multi_step'>;
  target?: string;
  text?: string;
  direction?: 'up' | 'down' | 'left' | 'right';
  delayMs?: number;
}

export interface AndroidAutomationCommand {
  type: AndroidAutomationActionType;
  target?: string;
  text?: string;
  direction?: 'up' | 'down' | 'left' | 'right';
  steps?: AndroidAutomationStep[];
}

export interface AndroidAutomationResult {
  ok: boolean;
  actionType: AndroidAutomationActionType;
  target?: string;
  message: string;
  uiSnapshot?: {
    activePackage?: string;
    screenTitle?: string;
    visibleTexts?: string[];
    clickableButtons?: string[];
    editableFields?: string[];
  };
  stepResults?: Array<{
    stepIndex: number;
    actionType: string;
    target?: string;
    ok: boolean;
    message: string;
  }>;
  timestamp: number;
}

export interface AndroidBackgroundAgentStatus {
  isNativeAndroid: boolean;
  backgroundAssistantEnabled: boolean;
  wakeWordEnabled: boolean;
  smftWakeWordEnabled: boolean;
  myAgentWakeWordEnabled: boolean;
  voiceResponseEnabled: boolean;
  serviceRunning: boolean;
  serviceState: 'running_listening' | 'running_standby' | 'responding' | 'stopped';
  micPermissionGranted: boolean;
  accessibilityEnabled: boolean;
  batteryOptimizationIgnored: boolean;
  activeWakeWords: WakeWordName[];
  lastWakeWordDetected: WakeWordName | null;
  lastWakeTimestamp: number | null;
  lastActionSummary: string | null;
}

interface SmftaNativeApkBridge {
  getAppInfo?: () => string;
  speakText?: (text: string, lang: string) => boolean;
  stopSpeech?: () => void;
  showToast?: (message: string) => void;
  getBackgroundAgentStatus?: () => string;
  configureBackgroundAgent?: (configJson: string) => string;
  syncAiEngineConfig?: (configJson: string) => boolean;
  executeAutomationCommand?: (commandJson: string) => string;
  readCurrentScreenUi?: () => string;
  requestMicrophonePermission?: () => boolean;
  openAccessibilitySettings?: () => boolean;
  requestIgnoreBatteryOptimizations?: () => boolean;
}

function getNativeBridge(): SmftaNativeApkBridge | null {
  if (typeof window === 'undefined') return null;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const b = (window as any).SMFTAApkBridge;
  return b ? (b as SmftaNativeApkBridge) : null;
}

/**
 * Pure wake-word matcher for the two required wake words:
 * 1. "SMFT" (e.g. "Hello SMFT", "Hey SMFT", "হ্যালো SMFT", "SMFT")
 * 2. "My Agent" (e.g. "Hello My Agent", "Hey My Agent", "হ্যালো মাই এজেন্ট", "My Agent")
 */
export function matchWakeWordTranscript(
  rawTranscript: string,
  config: WakeWordConfig
): WakeWordMatchResult {
  const cleaned = (rawTranscript || '').trim().replace(/\s+/g, ' ');
  if (!cleaned || !config.wakeWordEnabled) {
    return {
      matched: false,
      wakeWord: null,
      commandAfterWakeWord: '',
      normalizedTranscript: cleaned,
    };
  }

  // Regex patterns for optional greeting + wake word + optional trailing command
  // Greeting prefix: Hello, Hey, Hi, Okay, Ok, হ্যালো, হেলো, এই, হাই, শোনো, শুনুন, ওকে
  const greetingPrefix =
    '(?:(?:hello|hey|hi|okay|ok|হ্যালো|হেলো|হাই|এই|শোনো|শুনুন|ওকে)[,\\s]+)?';

  if (config.smftWakeWordEnabled) {
    const smftRegex = new RegExp(
      `^(?:.*?[,\\s])?${greetingPrefix}(?:smfta|smft|s\\.m\\.f\\.t\\.?|s\\s+m\\s+f\\s+t|smf\\s*t|sm\\s*ft|s\\s+m\\s+f\\s+d|smfd|s\\s+m\\s+f|smf|s\\s+m\\s+t|s\\.m\\.t\\.?|smt|এসএমএফটিএ|এসএমএফটি|এস\\s*এম\\s*এফ\\s*টি|এস\\s*এম\\s*এফ\\s*ডি|এস\\s*এম\\s*এফ|এসএমটি|এস\\s*এম\\s*টি)(?=$|[,:.!?\\s])[,:.!?\\s]*(.*)$`,
      'i'
    );
    const m = cleaned.match(smftRegex);
    if (m) {
      return {
        matched: true,
        wakeWord: 'SMFT',
        commandAfterWakeWord: (m[1] || '').trim(),
        normalizedTranscript: cleaned,
      };
    }
  }

  if (config.myAgentWakeWordEnabled) {
    const myAgentRegex = new RegExp(
      `^(?:.*?[,\\s])?${greetingPrefix}(?:my\\s+agent|my\\s+a\\s*gent|mi\\s+agent|mai\\s+agent|agent|মাই\\s*এজেন্ট|আমার\\s*এজেন্ট|মাই\\s*এজেন|আমার\\s*এজেন|এজেন্ট)(?=$|[,:.!?\\s])[,:.!?\\s]*(.*)$`,
      'i'
    );
    const m = cleaned.match(myAgentRegex);
    if (m) {
      return {
        matched: true,
        wakeWord: 'My Agent',
        commandAfterWakeWord: (m[1] || '').trim(),
        normalizedTranscript: cleaned,
      };
    }
  }

  return {
    matched: false,
    wakeWord: null,
    commandAfterWakeWord: '',
    normalizedTranscript: cleaned,
  };
}

/**
 * Extracts structured phone automation directives emitted by the AI Engine
 * (`⟦ANDROID_ACTION:{...}⟧`) as well as direct voice automation intents.
 */
export function parseAndroidAutomationDirectives(aiOrUserText: string): {
  cleanText: string;
  commands: AndroidAutomationCommand[];
} {
  const source = aiOrUserText || '';
  const commands: AndroidAutomationCommand[] = [];

  const tagRegex = /⟦ANDROID_ACTION:\s*(\{[\s\S]*?\})\s*⟧/g;
  let match: RegExpExecArray | null;
  while ((match = tagRegex.exec(source)) !== null) {
    try {
      const parsed = JSON.parse(match[1]) as Partial<AndroidAutomationCommand>;
      if (parsed && typeof parsed.type === 'string') {
        commands.push({
          type: parsed.type as AndroidAutomationActionType,
          target: parsed.target,
          text: parsed.text,
          direction: parsed.direction,
          steps: Array.isArray(parsed.steps) ? parsed.steps : undefined,
        });
      }
    } catch {
      // Ignore malformed JSON directive
    }
  }

  const cleanText = source.replace(tagRegex, '').trim();
  return { cleanText, commands };
}

/**
 * Parses natural user voice/text commands into phone automation actions when
 * the user asks the assistant to directly control the phone (Open app, click,
 * scroll, type text, go back, read screen, or multi-step chain).
 */
export function inferAutomationCommandFromUserQuery(
  rawQuery: string
): AndroidAutomationCommand | null {
  const q = (rawQuery || '').trim();
  if (!q) return null;

  // Multi-step command separated by " and then " / " then " / " তারপর "
  const multiParts = q
    .split(/\s+(?:and\s+then|then|তারপর|এরপর)\s+/i)
    .map((p) => p.trim())
    .filter(Boolean);
  if (multiParts.length > 1) {
    const steps: AndroidAutomationStep[] = [];
    for (const part of multiParts) {
      const single = inferSingleAutomationAction(part);
      if (single && single.type !== 'multi_step') {
        steps.push({
          type: single.type,
          target: single.target,
          text: single.text,
          direction: single.direction,
          delayMs: 700,
        });
      }
    }
    if (steps.length > 1) {
      return { type: 'multi_step', steps };
    }
  }

  return inferSingleAutomationAction(q);
}

function inferSingleAutomationAction(q: string): AndroidAutomationCommand | null {
  // 1. Back navigation
  if (
    /^(?:go\s+back|navigate\s+back|back|পেছনে\s+যাও|ব্যাকে\s+যাও|ব্যাক\s+করো)$/i.test(
      q
    )
  ) {
    return { type: 'back' };
  }

  // 2. Read screen UI
  if (
    /^(?:read\s+(?:the\s+)?screen|read\s+ui|what(?:'s|\s+is)\s+on\s+(?:my\s+|the\s+)?screen|স্ক্রিনে\s+কী\s+আছে|স্ক্রিন\s+পড়ো)$/i.test(
      q
    )
  ) {
    return { type: 'read_ui' };
  }

  // 3. Scroll screen
  const scrollMatch = q.match(
    /^(?:scroll|swipe|স্ক্রল\s+করো|স্ক্রল)\s+(up|down|left|right|উপরে|নিচে|বামে|ডানে)$/i
  );
  if (scrollMatch) {
    const rawDir = scrollMatch[1].toLowerCase();
    const direction: 'up' | 'down' | 'left' | 'right' =
      rawDir === 'up' || rawDir === 'উপরে'
        ? 'up'
        : rawDir === 'left' || rawDir === 'বামে'
          ? 'left'
          : rawDir === 'right' || rawDir === 'ডানে'
            ? 'right'
            : 'down';
    return { type: 'scroll', direction };
  }

  // 4. Open application
  const openAppMatch =
    q.match(/^(?:open|launch|start)\s+(?:app\s+)?([a-zA-Z0-9_. +&-]{2,40})$/i) ||
    q.match(/^([a-zA-Z0-9_. +&-]{2,40})\s+(?:অ্যাপ\s+)?(?:ওপেন\s+করো|খোলো|চালু\s+করো)$/i);
  if (openAppMatch) {
    const target = openAppMatch[1].trim();
    if (target && !/^(?:http|www\.)/i.test(target)) {
      return { type: 'open_app', target };
    }
  }

  // 5. Click button / element
  const clickMatch =
    q.match(/^(?:click|tap|press)\s+(?:on\s+)?(?:button\s+)?["']?([^"']+?)["']?$/i) ||
    q.match(/^["']?([^"']+?)["']?\s+(?:বাটনে\s+)?(?:ক্লিক\s+করো|ট্যাপ\s+করো)$/i);
  if (clickMatch) {
    return { type: 'click', target: clickMatch[1].trim() };
  }

  // 6. Enter text
  const typeMatch =
    q.match(/^(?:type|enter|write|input)\s+["']?(.+?)["']?(?:\s+in\s+(.+))?$/i) ||
    q.match(/^["']?(.+?)["']?\s+(?:টাইপ\s+করো|লেখো)$/i);
  if (typeMatch) {
    return {
      type: 'enter_text',
      text: typeMatch[1].trim(),
      target: typeMatch[2]?.trim(),
    };
  }

  // 7. Navigate page (home, notifications, recents, or URL)
  const navMatch = q.match(
    /^(?:navigate\s+to|go\s+to)\s+(home|recents|notifications|settings|https?:\/\/\S+)$/i
  );
  if (navMatch) {
    return { type: 'navigate', target: navMatch[1].trim() };
  }

  return null;
}

/**
 * Formats an array of Android automation execution results into a concise
 * feedback block returned to the AI Engine.
 */
export function formatAutomationResultsForAi(
  results: AndroidAutomationResult[]
): string {
  if (!results.length) return '';
  const lines = results.map((r, idx) => {
    const status = r.ok ? 'SUCCESS' : 'FAILED';
    const targetPart = r.target ? ` (${r.target})` : '';
    const uiPart =
      r.uiSnapshot &&
      (r.uiSnapshot.visibleTexts?.length || r.uiSnapshot.clickableButtons?.length)
        ? ` | Screen: pkg=${r.uiSnapshot.activePackage || 'unknown'}, buttons=[${(
            r.uiSnapshot.clickableButtons || []
          )
            .slice(0, 8)
            .join(', ')}], text=[${(r.uiSnapshot.visibleTexts || [])
            .slice(0, 10)
            .join(' · ')}]`
        : '';
    const stepsPart =
      r.stepResults && r.stepResults.length > 0
        ? ` | Steps: ${r.stepResults
            .map(
              (s) =>
                `#${s.stepIndex + 1} ${s.actionType}${s.target ? `(${s.target})` : ''}: ${
                  s.ok ? 'OK' : 'FAIL'
                } (${s.message})`
            )
            .join('; ')}`
        : '';
    return `[ANDROID_ACTION_RESULT #${idx + 1}] ${r.actionType}${targetPart} -> ${status}: ${r.message}${uiPart}${stepsPart}`;
  });
  return lines.join('\n');
}

/**
 * System prompt addendum instructing the existing AI Engine how to emit
 * `⟦ANDROID_ACTION:{...}⟧` commands when the user requests phone automation.
 */
export const ANDROID_AUTOMATION_SYSTEM_DIRECTIVE = `
[NATIVE ANDROID BACKGROUND AGENT & PHONE AUTOMATION LAYER]
When the user asks you to perform an action on their Android phone (such as opening an app, clicking a button, navigating pages, scrolling, typing text, going back, reading the screen, or executing multi-step phone commands), emit a structured directive tag in your response:
- Open app: ⟦ANDROID_ACTION:{"type":"open_app","target":"WhatsApp"}⟧
- Click button/element: ⟦ANDROID_ACTION:{"type":"click","target":"Send"}⟧
- Navigate page: ⟦ANDROID_ACTION:{"type":"navigate","target":"home"}⟧
- Scroll screen: ⟦ANDROID_ACTION:{"type":"scroll","direction":"down"}⟧
- Enter text: ⟦ANDROID_ACTION:{"type":"enter_text","target":"Search","text":"Hello"}⟧
- Back navigation: ⟦ANDROID_ACTION:{"type":"back"}⟧
- Read active UI info: ⟦ANDROID_ACTION:{"type":"read_ui"}⟧
- Multi-step sequence: ⟦ANDROID_ACTION:{"type":"multi_step","steps":[{"type":"open_app","target":"YouTube"},{"type":"click","target":"Search"},{"type":"enter_text","text":"SMFTA AI Pro"}]}⟧
Each action's real execution result is returned to you so you can report accurately to the user.
`.trim();

/**
 * Executes an AndroidAutomationCommand through the Native Android Bridge
 * (`window.SMFTAApkBridge.executeAutomationCommand`) or returns a real status
 * report when running in a standard web browser outside the APK.
 */
export function executeAndroidAutomationCommand(
  command: AndroidAutomationCommand
): AndroidAutomationResult {
  const bridge = getNativeBridge();
  const now = Date.now();

  if (bridge && typeof bridge.executeAutomationCommand === 'function') {
    try {
      const raw = bridge.executeAutomationCommand(JSON.stringify(command));
      const parsed = JSON.parse(raw) as Partial<AndroidAutomationResult>;
      return {
        ok: Boolean(parsed.ok),
        actionType: (parsed.actionType as AndroidAutomationActionType) || command.type,
        target: parsed.target ?? command.target,
        message:
          parsed.message ||
          (parsed.ok
            ? `Executed ${command.type} on Android device`
            : `Failed to execute ${command.type}`),
        uiSnapshot: parsed.uiSnapshot,
        stepResults: parsed.stepResults,
        timestamp: parsed.timestamp || now,
      };
    } catch (err) {
      return {
        ok: false,
        actionType: command.type,
        target: command.target,
        message:
          err instanceof Error
            ? `Native bridge error: ${err.message}`
            : 'Native bridge execution failed',
        timestamp: now,
      };
    }
  }

  // When running in browser preview (outside Android APK AccessibilityService):
  if (command.type === 'multi_step' && Array.isArray(command.steps)) {
    const stepResults = command.steps.map((step, idx) => ({
      stepIndex: idx,
      actionType: step.type,
      target: step.target || step.text || step.direction,
      ok: false,
      message:
        'Requires Android APK with Accessibility Service enabled on device',
    }));
    return {
      ok: false,
      actionType: 'multi_step',
      message: `Prepared ${command.steps.length}-step automation chain (requires Android APK Accessibility Service on device).`,
      stepResults,
      timestamp: now,
    };
  }

  return {
    ok: false,
    actionType: command.type,
    target: command.target || command.text || command.direction,
    message:
      'Android Accessibility Service is not connected in browser mode (install & enable SMFTA Accessibility Service in Android APK).',
    timestamp: now,
  };
}

export function extractWakeConfigFromSettings(
  settings: AppSettings
): WakeWordConfig {
  return {
    wakeWordEnabled: settings.androidWakeWordEnabled !== false,
    smftWakeWordEnabled: settings.androidWakeWordSmft !== false,
    myAgentWakeWordEnabled: settings.androidWakeWordMyAgent !== false,
  };
}

export function getActiveWakeWordsList(config: WakeWordConfig): WakeWordName[] {
  if (!config.wakeWordEnabled) return [];
  const list: WakeWordName[] = [];
  if (config.smftWakeWordEnabled) list.push('SMFT');
  if (config.myAgentWakeWordEnabled) list.push('My Agent');
  return list;
}

/**
 * Controller managing Background AI Agent state, permission checks, native APK
 * synchronization, unlock/visibility readiness, and continuous wake-word detection.
 */
class AndroidBackgroundAgentController {
  private listeners = new Set<(status: AndroidBackgroundAgentStatus) => void>();
  private wakeCommandHandler:
    | ((payload: {
        wakeWord: WakeWordName;
        command: string;
        fullTranscript: string;
        spokenByNativeService?: boolean;
      }) => void)
    | null = null;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  private recognition: any = null;
  private isListeningForWakeWord = false;
  private awaitingFollowUpCommandFor: WakeWordName | null = null;
  private followUpTimeoutId: number | null = null;
  private restartTimerId: number | null = null;
  private currentSettings: AppSettings | null = null;

  private status: AndroidBackgroundAgentStatus = {
    isNativeAndroid: false,
    backgroundAssistantEnabled: true,
    wakeWordEnabled: true,
    smftWakeWordEnabled: true,
    myAgentWakeWordEnabled: true,
    voiceResponseEnabled: true,
    serviceRunning: false,
    serviceState: 'stopped',
    micPermissionGranted: false,
    accessibilityEnabled: false,
    batteryOptimizationIgnored: false,
    activeWakeWords: ['SMFT', 'My Agent'],
    lastWakeWordDetected: null,
    lastWakeTimestamp: null,
    lastActionSummary: null,
  };

  constructor() {
    if (typeof window !== 'undefined') {
      this.installGlobalNativeCallbacks();
      this.refreshPermissionsAndNativeStatus();
    }
  }

  private installGlobalNativeCallbacks() {
    if (typeof window === 'undefined') return;
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const win = window as any;

    // Called by Android Native Foreground Service when a wake word + command is captured in background
    win.__onSmftaNativeWakeCommand = (payloadJson: string) => {
      try {
        const data =
          typeof payloadJson === 'string' ? JSON.parse(payloadJson) : payloadJson;
        const wakeWord: WakeWordName =
          data?.wakeWord === 'My Agent' ? 'My Agent' : 'SMFT';
        const command = String(data?.command || '').trim();
        const fullTranscript = String(data?.fullTranscript || command).trim();
        const spokenByNativeService = Boolean(data?.spokenByNativeService);
        this.status = {
          ...this.status,
          lastWakeWordDetected: wakeWord,
          lastWakeTimestamp: Date.now(),
          serviceState: 'responding',
        };
        this.emit();
        if (this.wakeCommandHandler) {
          this.wakeCommandHandler({
            wakeWord,
            command,
            fullTranscript,
            spokenByNativeService,
          });
        }
      } catch {
        // Ignore malformed callback
      }
    };

    // Called by Android Native layer when service/permission status changes or phone unlocks
    win.__onSmftaNativeAgentStatusUpdate = () => {
      this.refreshPermissionsAndNativeStatus();
    };

    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') {
        this.refreshPermissionsAndNativeStatus();
        this.ensureWakeWordLoopIfNeeded();
      }
    });
  }

  public subscribe(
    listener: (status: AndroidBackgroundAgentStatus) => void
  ): () => void {
    this.listeners.add(listener);
    listener(this.status);
    return () => {
      this.listeners.delete(listener);
    };
  }

  private emit() {
    for (const l of this.listeners) {
      l(this.status);
    }
  }

  public getStatus(): AndroidBackgroundAgentStatus {
    return this.status;
  }

  public setWakeCommandHandler(
    handler:
      | ((payload: {
          wakeWord: WakeWordName;
          command: string;
          fullTranscript: string;
          spokenByNativeService?: boolean;
        }) => void)
      | null
  ) {
    this.wakeCommandHandler = handler;
  }

  public recordActionResult(result: AndroidAutomationResult) {
    this.status = {
      ...this.status,
      lastActionSummary: `${result.actionType}${
        result.target ? ` (${result.target})` : ''
      }: ${result.ok ? 'OK' : 'Failed'} — ${result.message}`,
    };
    this.emit();
  }

  public syncSettings(settings: AppSettings) {
    this.currentSettings = settings;
    const backgroundAssistantEnabled =
      settings.androidBackgroundAssistant !== false;
    const wakeConfig = extractWakeConfigFromSettings(settings);
    const voiceResponseEnabled =
      settings.androidVoiceResponseEnabled !== false;
    const activeWakeWords = getActiveWakeWordsList(wakeConfig);

    const bridge = getNativeBridge();
    if (bridge) {
      try {
        if (typeof bridge.configureBackgroundAgent === 'function') {
          bridge.configureBackgroundAgent(
            JSON.stringify({
              backgroundAssistantEnabled,
              wakeWordEnabled: wakeConfig.wakeWordEnabled,
              smftWakeWordEnabled: wakeConfig.smftWakeWordEnabled,
              myAgentWakeWordEnabled: wakeConfig.myAgentWakeWordEnabled,
              voiceResponseEnabled,
              vlang: settings.vlang || 'bn-BD',
              replyLang: settings.replyLang || 'auto',
            })
          );
        }
        if (typeof bridge.syncAiEngineConfig === 'function') {
          bridge.syncAiEngineConfig(
            JSON.stringify({
              provider: settings.provider || 'gemini_custom',
              activeProfileId: settings.activeProfileId || '',
              externalKeys: settings.externalKeys || '',
              externalModel: settings.externalModel || '',
              externalBaseUrl: settings.externalBaseUrl || '',
              customHeaders: settings.customHeaders || '',
              customInst: settings.customInst || '',
              globalInstructions: settings.globalInstructions || '',
              mode: settings.mode || 'balanced',
              replyLang: settings.replyLang || 'auto',
              vlang: settings.vlang || 'bn-BD',
              thinkingEnabled: settings.thinkingEnabled !== false,
              autoMemory:
                settings.autoMemory !== false && !settings.memoryPaused,
              voiceResponseEnabled,
            })
          );
        }
      } catch {
        // Ignore bridge sync error
      }
    }

    this.status = {
      ...this.status,
      isNativeAndroid: Boolean(bridge),
      backgroundAssistantEnabled,
      wakeWordEnabled: wakeConfig.wakeWordEnabled,
      smftWakeWordEnabled: wakeConfig.smftWakeWordEnabled,
      myAgentWakeWordEnabled: wakeConfig.myAgentWakeWordEnabled,
      voiceResponseEnabled,
      activeWakeWords,
    };

    this.refreshPermissionsAndNativeStatus();
    this.ensureWakeWordLoopIfNeeded();
  }

  public refreshPermissionsAndNativeStatus() {
    const bridge = getNativeBridge();
    if (bridge && typeof bridge.getBackgroundAgentStatus === 'function') {
      try {
        const raw = bridge.getBackgroundAgentStatus();
        const parsed = JSON.parse(raw);
        this.status = {
          ...this.status,
          isNativeAndroid: true,
          serviceRunning: Boolean(parsed.serviceRunning),
          serviceState:
            parsed.serviceState ||
            (parsed.serviceRunning ? 'running_listening' : 'stopped'),
          micPermissionGranted: Boolean(parsed.micPermissionGranted),
          accessibilityEnabled: Boolean(parsed.accessibilityEnabled),
          batteryOptimizationIgnored: Boolean(parsed.batteryOptimizationIgnored),
          lastWakeWordDetected:
            parsed.lastWakeWordDetected || this.status.lastWakeWordDetected,
          lastActionSummary:
            parsed.lastActionSummary || this.status.lastActionSummary,
        };
        this.emit();
        return;
      } catch {
        // Fall through to browser permission query
      }
    }

    // Browser environment permission check
    if (
      typeof navigator !== 'undefined' &&
      navigator.permissions &&
      typeof navigator.permissions.query === 'function'
    ) {
      navigator.permissions
        // eslint-disable-next-line @typescript-eslint/no-explicit-any
        .query({ name: 'microphone' as any })
        .then((perm) => {
          const granted = perm.state === 'granted';
          const shouldRun =
            this.status.backgroundAssistantEnabled &&
            this.status.wakeWordEnabled &&
            this.status.activeWakeWords.length > 0;
          this.status = {
            ...this.status,
            isNativeAndroid: Boolean(bridge),
            micPermissionGranted: granted,
            serviceRunning: shouldRun && (granted || this.isListeningForWakeWord),
            serviceState: !this.status.backgroundAssistantEnabled
              ? 'stopped'
              : this.isListeningForWakeWord
                ? 'running_listening'
                : 'running_standby',
          };
          this.emit();
        })
        .catch(() => {
          this.emit();
        });
    } else {
      this.emit();
    }
  }

  public async requestMicrophonePermission(): Promise<boolean> {
    const bridge = getNativeBridge();
    if (bridge && typeof bridge.requestMicrophonePermission === 'function') {
      const ok = bridge.requestMicrophonePermission();
      setTimeout(() => this.refreshPermissionsAndNativeStatus(), 600);
      return ok;
    }

    if (
      typeof navigator !== 'undefined' &&
      navigator.mediaDevices &&
      typeof navigator.mediaDevices.getUserMedia === 'function'
    ) {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
        stream.getTracks().forEach((t) => t.stop());
        this.status = {
          ...this.status,
          micPermissionGranted: true,
        };
        this.ensureWakeWordLoopIfNeeded();
        this.refreshPermissionsAndNativeStatus();
        return true;
      } catch {
        this.status = {
          ...this.status,
          micPermissionGranted: false,
        };
        this.emit();
        return false;
      }
    }
    return false;
  }

  public openAccessibilitySettings(): boolean {
    const bridge = getNativeBridge();
    if (bridge && typeof bridge.openAccessibilitySettings === 'function') {
      const opened = bridge.openAccessibilitySettings();
      setTimeout(() => this.refreshPermissionsAndNativeStatus(), 1000);
      return opened;
    }
    return false;
  }

  public requestIgnoreBatteryOptimizations(): boolean {
    const bridge = getNativeBridge();
    if (
      bridge &&
      typeof bridge.requestIgnoreBatteryOptimizations === 'function'
    ) {
      const opened = bridge.requestIgnoreBatteryOptimizations();
      setTimeout(() => this.refreshPermissionsAndNativeStatus(), 1000);
      return opened;
    }
    return false;
  }

  /**
   * Processes any incoming transcript (from continuous SpeechRecognition or test trigger)
   * against the configured wake words ("SMFT" and "My Agent").
   */
  public processTranscriptForWakeWord(transcript: string): WakeWordMatchResult {
    const settings = this.currentSettings;
    const wakeConfig: WakeWordConfig = settings
      ? extractWakeConfigFromSettings(settings)
      : {
          wakeWordEnabled: this.status.wakeWordEnabled,
          smftWakeWordEnabled: this.status.smftWakeWordEnabled,
          myAgentWakeWordEnabled: this.status.myAgentWakeWordEnabled,
        };

    // If we already heard "Hello SMFT" or "Hello My Agent" alone and are waiting for the user's question:
    if (this.awaitingFollowUpCommandFor && transcript.trim()) {
      const activeWake = this.awaitingFollowUpCommandFor;
      this.clearFollowUpWindow();
      const checkNested = matchWakeWordTranscript(transcript, wakeConfig);
      const finalCmd = checkNested.matched
        ? checkNested.commandAfterWakeWord || transcript.trim()
        : transcript.trim();
      this.status = {
        ...this.status,
        lastWakeWordDetected: activeWake,
        lastWakeTimestamp: Date.now(),
        serviceState: 'responding',
      };
      this.emit();
      if (this.wakeCommandHandler) {
        this.wakeCommandHandler({
          wakeWord: activeWake,
          command: finalCmd,
          fullTranscript: transcript.trim(),
        });
      }
      return {
        matched: true,
        wakeWord: activeWake,
        commandAfterWakeWord: finalCmd,
        normalizedTranscript: transcript.trim(),
      };
    }

    const result = matchWakeWordTranscript(transcript, wakeConfig);
    if (!result.matched || !result.wakeWord) {
      return result;
    }

    this.status = {
      ...this.status,
      lastWakeWordDetected: result.wakeWord,
      lastWakeTimestamp: Date.now(),
      serviceState: 'responding',
    };
    this.emit();

    if (result.commandAfterWakeWord) {
      this.clearFollowUpWindow();
      if (this.wakeCommandHandler) {
        this.wakeCommandHandler({
          wakeWord: result.wakeWord,
          command: result.commandAfterWakeWord,
          fullTranscript: result.normalizedTranscript,
        });
      }
    } else {
      // User said only "Hello SMFT" or "Hello My Agent": open a 10s follow-up command window
      // and notify the handler so it can greet/acknowledge the wake word immediately.
      this.awaitingFollowUpCommandFor = result.wakeWord;
      if (this.followUpTimeoutId !== null && typeof window !== 'undefined') {
        window.clearTimeout(this.followUpTimeoutId);
      }
      if (typeof window !== 'undefined') {
        this.followUpTimeoutId = window.setTimeout(() => {
          this.awaitingFollowUpCommandFor = null;
        }, 10000);
      }
      if (this.wakeCommandHandler) {
        this.wakeCommandHandler({
          wakeWord: result.wakeWord,
          command: '',
          fullTranscript: result.normalizedTranscript,
        });
      }
    }

    return result;
  }

  private clearFollowUpWindow() {
    this.awaitingFollowUpCommandFor = null;
    if (this.followUpTimeoutId !== null && typeof window !== 'undefined') {
      window.clearTimeout(this.followUpTimeoutId);
      this.followUpTimeoutId = null;
    }
  }

  private ensureWakeWordLoopIfNeeded() {
    if (typeof window === 'undefined') return;
    // When running inside the Native Android APK, the Native Foreground Service owns the microphone loop
    if (getNativeBridge()) return;

    const shouldListen =
      this.status.backgroundAssistantEnabled &&
      this.status.wakeWordEnabled &&
      this.status.activeWakeWords.length > 0 &&
      this.status.micPermissionGranted;

    if (!shouldListen) {
      this.stopBrowserWakeWordLoop();
      return;
    }

    if (this.isListeningForWakeWord) return;

    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const SR = (window as any).SpeechRecognition || (window as any).webkitSpeechRecognition;
    if (!SR) return;

    try {
      const rec = new SR();
      rec.continuous = true;
      rec.interimResults = false;
      rec.lang = this.currentSettings?.vlang || 'bn-BD';

      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      rec.onresult = (event: any) => {
        const results = event?.results;
        if (!results || !results.length) return;
        const lastResult = results[results.length - 1];
        if (!lastResult || !lastResult.isFinal) return;
        const transcript = String(lastResult[0]?.transcript || '').trim();
        if (transcript) {
          this.processTranscriptForWakeWord(transcript);
        }
      };

      rec.onend = () => {
        this.isListeningForWakeWord = false;
        if (
          this.status.backgroundAssistantEnabled &&
          this.status.wakeWordEnabled &&
          this.status.activeWakeWords.length > 0 &&
          this.status.micPermissionGranted
        ) {
          this.restartTimerId = window.setTimeout(() => {
            this.ensureWakeWordLoopIfNeeded();
          }, 800);
        } else {
          this.status = {
            ...this.status,
            serviceRunning: false,
            serviceState: this.status.backgroundAssistantEnabled
              ? 'running_standby'
              : 'stopped',
          };
          this.emit();
        }
      };

      rec.onerror = () => {
        this.isListeningForWakeWord = false;
      };

      rec.start();
      this.recognition = rec;
      this.isListeningForWakeWord = true;
      this.status = {
        ...this.status,
        serviceRunning: true,
        serviceState: 'running_listening',
      };
      this.emit();
    } catch {
      this.isListeningForWakeWord = false;
    }
  }

  private stopBrowserWakeWordLoop() {
    if (this.restartTimerId !== null && typeof window !== 'undefined') {
      window.clearTimeout(this.restartTimerId);
      this.restartTimerId = null;
    }
    if (this.recognition) {
      try {
        this.recognition.onend = null;
        this.recognition.stop();
      } catch {
        // Ignore
      }
      this.recognition = null;
    }
    this.isListeningForWakeWord = false;
    this.status = {
      ...this.status,
      serviceRunning: false,
      serviceState: this.status.backgroundAssistantEnabled
        ? 'running_standby'
        : 'stopped',
    };
    this.emit();
  }
}

export const androidBackgroundAgentController =
  new AndroidBackgroundAgentController();
