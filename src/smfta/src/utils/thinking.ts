import { ThinkingEffortLevel } from '../types';

export type GeminiModelThinkingStyle = 'gemini25_budget' | 'gemini3_level' | 'none';

export function detectGeminiThinkingStyle(modelId: string): GeminiModelThinkingStyle {
  const m = String(modelId || '').toLowerCase().trim();
  if (!m) return 'none';
  if (/gemini-[34]|smfta-v5|smfta-v2-pro|smfta-max/i.test(m)) {
    return 'gemini3_level';
  }
  if (/gemini-2\.5|smfta-flash|smfta-pro|smfta-ultra/i.test(m)) {
    return 'gemini25_budget';
  }
  return 'none';
}

export function isThinkingCapableModel(modelId: string): boolean {
  const m = String(modelId || '').toLowerCase().trim();
  if (!m) return false;
  if (detectGeminiThinkingStyle(m) !== 'none') return true;
  return /deepseek-r1|deepseek-reasoner|deepseek-v4|qwen3|qwq|o1|o3|o4|gpt-oss|gpt-5|claude-3-7|claude-sonnet-4|claude-opus-4|claude-sonnet-5|claude-opus-4\.8|mercury|reasoning|think/i.test(
    m
  );
}

export function supportsNativeThinking(
  providerId: string | undefined,
  modelId: string | undefined
): boolean {
  const m = String(modelId || '').toLowerCase().trim();
  const p = String(providerId || '').toLowerCase().trim();
  if (m && isThinkingCapableModel(m)) return true;
  if (
    (p === 'gemini' ||
      p === 'gemini_custom' ||
      p === 'gemini_openai' ||
      p === 'gemini_server' ||
      p === 'firebase_v2') &&
    (!m || /gemini-2\.5|gemini-[34]|smfta-/i.test(m))
  ) {
    return true;
  }
  if (p === 'smfta_cloud' || p === 'xrahat') return true;
  return false;
}

export function resolveGeminiThinkingBudget(
  effort: ThinkingEffortLevel | undefined,
  thinkingEnabled = true
): number {
  if (!thinkingEnabled || effort === 'off') return 0;
  if (effort === 'low') return 1024;
  if (effort === 'medium') return 4096;
  if (effort === 'high') return 12288;
  return -1;
}

export function resolveGemini3ThinkingLevel(
  effort: ThinkingEffortLevel | undefined,
  thinkingEnabled = true
): 'MINIMAL' | 'LOW' | 'MEDIUM' | 'HIGH' | null {
  if (!thinkingEnabled || effort === 'off') return null;
  if (effort === 'low') return 'LOW';
  if (effort === 'high') return 'HIGH';
  return 'MEDIUM';
}

export function buildGeminiThinkingConfig(
  modelOrParams:
    | string
    | {
        modelId: string;
        thinkingEnabled?: boolean;
        thinkingMode?: ThinkingEffortLevel;
      },
  effortArg?: ThinkingEffortLevel,
  thinkingEnabledArg?: boolean
): Record<string, unknown> | undefined {
  const modelId =
    typeof modelOrParams === 'string' ? modelOrParams : modelOrParams.modelId;
  const thinkingMode =
    typeof modelOrParams === 'string'
      ? effortArg ?? 'auto'
      : modelOrParams.thinkingMode ?? 'auto';
  const thinkingEnabled =
    typeof modelOrParams === 'string'
      ? thinkingEnabledArg ?? true
      : modelOrParams.thinkingEnabled ?? true;

  const style = detectGeminiThinkingStyle(modelId);
  if (style === 'none') {
    return undefined;
  }

  const enabled = thinkingEnabled !== false && thinkingMode !== 'off';
  const lowerModel = modelId.toLowerCase();
  if (!enabled) {
    if (/gemini-4/.test(lowerModel)) {
      return { thinkingLevel: 'LOW', includeThoughts: false };
    }
    if (/gemini-3\.1-flash-lite/.test(lowerModel)) {
      return { thinkingLevel: 'MINIMAL', includeThoughts: false };
    }
    return undefined;
  }

  if (style === 'gemini25_budget') {
    return {
      thinkingBudget: resolveGeminiThinkingBudget(thinkingMode, true),
      includeThoughts: true,
    };
  }

  let level = resolveGemini3ThinkingLevel(thinkingMode, true);
  const lower = modelId.toLowerCase();
  if (level === 'MINIMAL' && /gemini-3\.8|gemini-4/.test(lower)) {
    level = /gemini-4/.test(lower) ? 'MEDIUM' : 'LOW';
  }
  if (!level && /gemini-4-hydrogen/.test(lower)) {
    level = 'MEDIUM';
  }
  return {
    ...(level ? { thinkingLevel: level } : {}),
    includeThoughts: true,
  };
}

export function extractSseEventsFromLine(rawPayload: string): {
  thinking: string;
  text: string;
  finishReason?: string;
} {
  const payload = String(rawPayload || '').trim();
  if (!payload || payload === '[DONE]') {
    return { thinking: '', text: '' };
  }
  try {
    const parsed = JSON.parse(payload) as Record<string, unknown>;
    let thinking = '';
    let text = '';
    let finishReason: string | undefined;

    // 1. Gemini candidates[0].content.parts (check part.thought === true)
    const candidates = parsed.candidates as
      | Array<{
          finishReason?: string;
          content?: {
            parts?: Array<{ text?: string; thought?: boolean }>;
          };
        }>
      | undefined;
    if (Array.isArray(candidates) && candidates.length > 0) {
      if (typeof candidates[0]?.finishReason === 'string' && candidates[0].finishReason) {
        finishReason = candidates[0].finishReason;
      }
      const parts = candidates[0]?.content?.parts;
      if (Array.isArray(parts)) {
        for (const p of parts) {
          if (typeof p?.text === 'string' && p.text) {
            if (p.thought === true) {
              thinking += p.text;
            } else {
              text += p.text;
            }
          }
        }
        return { thinking, text, ...(finishReason ? { finishReason } : {}) };
      }
    }

    // 2. OpenAI / DeepSeek / OpenRouter / Lovable Gateway choices[0].delta
    const choices = parsed.choices as
      | Array<{
          finish_reason?: string | null;
          delta?: {
            content?: string;
            reasoning_content?: string;
            reasoning?: string;
            thinking?: string;
          };
          message?: {
            content?: string;
            reasoning_content?: string;
          };
        }>
      | undefined;
    if (Array.isArray(choices) && choices.length > 0) {
      if (typeof choices[0]?.finish_reason === 'string' && choices[0].finish_reason) {
        finishReason = choices[0].finish_reason;
      }
      const delta = choices[0]?.delta;
      if (delta) {
        const r =
          delta.reasoning_content || delta.reasoning || delta.thinking || '';
        if (typeof r === 'string' && r) thinking += r;
        if (typeof delta.content === 'string' && delta.content) {
          text += delta.content;
        }
        return { thinking, text, ...(finishReason ? { finishReason } : {}) };
      }
    }

    // 3. Anthropic content_block_delta (thinking_delta vs text_delta)
    if (parsed.type === 'content_block_delta' && parsed.delta) {
      const d = parsed.delta as {
        type?: string;
        thinking?: string;
        text?: string;
      };
      if (d.type === 'thinking_delta' && typeof d.thinking === 'string') {
        thinking += d.thinking;
      } else if (typeof d.text === 'string') {
        text += d.text;
      }
      return { thinking, text };
    }

    // 4. Generic top-level { thinking, text, delta }
    if (typeof parsed.thinking === 'string') thinking += parsed.thinking;
    if (typeof parsed.text === 'string') text += parsed.text;
    else if (typeof parsed.delta === 'string') text += parsed.delta;

    return { thinking, text };
  } catch {
    return { thinking: '', text: '' };
  }
}

const BN_DIGITS = ['০', '১', '২', '৩', '৪', '৫', '৬', '৭', '৮', '৯'];

export function toBengaliDigits(num: number): string {
  const safe = Math.max(0, Math.round(Number(num) || 0));
  return String(safe).replace(/\d/g, (d) => BN_DIGITS[Number(d)] || d);
}

export const formatBengaliNumber = toBengaliDigits;

export function formatThinkingTimerLabel(
  elapsedSec: number,
  isCompleted = false
): string {
  const safeSec = Math.max(0, Math.round(Number(elapsedSec) || 0));
  if (!isCompleted) {
    if (safeSec <= 0) return 'ভাবছি…';
    return `${toBengaliDigits(safeSec)} সেকেন্ড ভাবছি`;
  }
  const finalSec = Math.max(1, safeSec);
  return `${toBengaliDigits(finalSec)} সেকেন্ড ভেবেছি`;
}

export type RealToolStatusKind = 'memory' | 'web_search' | 'file_read';

export function formatRealStatusLabel(kind: RealToolStatusKind): string {
  switch (kind) {
    case 'memory':
      return 'মেমোরি দেখছি';
    case 'web_search':
      return 'ওয়েবে খুঁজছি';
    case 'file_read':
      return 'ফাইল পড়ছি';
  }
}

export function resolveActiveStatusEvents(params: {
  hasMemoryToCheck: boolean;
  webSearchActive: boolean;
  hasAttachedFiles: boolean;
}): string[] {
  const statuses: string[] = [];
  if (params.hasMemoryToCheck) {
    statuses.push(formatRealStatusLabel('memory'));
  }
  if (params.hasAttachedFiles) {
    statuses.push(formatRealStatusLabel('file_read'));
  }
  if (params.webSearchActive) {
    statuses.push(formatRealStatusLabel('web_search'));
  }
  return statuses;
}

export interface ThinkingStepBlock {
  title?: string;
  body: string;
}

/**
 * Formats raw model reasoning text into clean step sections without raw
 * `**heading**` or `###` markdown syntax cluttering the Thinking panel.
 */
export function formatThinkingParagraphs(thinkingText: string): ThinkingStepBlock[] {
  const raw = String(thinkingText || '').trim();
  if (!raw) return [];

  const blocks = raw
    .split(/\n{2,}/)
    .map((b) => b.trim())
    .filter(Boolean);

  const result: ThinkingStepBlock[] = [];

  for (const block of blocks) {
    const lines = block.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    if (lines.length === 0) continue;

    let title: string | undefined;
    let bodyLines = lines;

    const first = lines[0]!;
    const boldHeadingMatch = first.match(/^(?:[-*•]\s*)?\*\*([^*]{2,90})\*\*\s*:?$/);
    const mdHeadingMatch = first.match(/^#{1,4}\s+(.{2,90})$/);
    if (boldHeadingMatch) {
      title = boldHeadingMatch[1]!.trim();
      bodyLines = lines.slice(1);
    } else if (mdHeadingMatch) {
      title = mdHeadingMatch[1]!.replace(/\*\*/g, '').trim();
      bodyLines = lines.slice(1);
    }

    const cleanedBody = bodyLines
      .map((line) =>
        line
          .replace(/^(?:[-*•]\s+)/, '• ')
          .replace(/\*\*(.+?)\*\*/g, '$1')
          .replace(/__(.+?)__/g, '$1')
      )
      .join('\n')
      .trim();

    if (title || cleanedBody) {
      result.push({
        ...(title ? { title } : {}),
        body: cleanedBody,
      });
    }
  }

  return result;
}

/**
 * Extracts a concise, meaningful subject/topic from the user's prompt so the
 * Thinking card can show *what* the AI is thinking about right from t = 0.
 */
export function deriveInitialThinkingTopic(userPrompt: string): string {
  const withoutFiles = String(userPrompt || '')
    .replace(/⟦FILE:([^\n⟦]+)⟧[\s\S]*?⟦\/FILE⟧/g, ' $1 ')
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/https?:\/\/\S+/g, ' ')
    .replace(/[*_`>#\[\]()]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();

  if (!withoutFiles) return 'আপনার প্রশ্ন';

  const strippedLead = withoutFiles
    .replace(
      /^(?:please|pls|can you|could you|help me(?: to)?|write|explain|create|make|build|tell me(?: about)?|what is|how to|দয়া করে|দয়া করে|প্লিজ|আমাকে|আমার জন্য|বলো তো|একটা|একটি)\s+/i,
      ''
    )
    .trim();

  const candidate = strippedLead.length >= 3 ? strippedLead : withoutFiles;
  const firstClause =
    candidate.split(/(?<=[.!?।])\s+|\r?\n/)[0]?.trim() || candidate;
  const clean = firstClause.replace(/[,:;.\-]+$/, '').trim();
  if (!clean) return 'আপনার প্রশ্ন';
  if (clean.length > 44) {
    return `${clean.slice(0, 41).trimEnd()}…`;
  }
  return clean;
}

/**
 * Builds a topic-first headline so the subject appears up front both while
 * thinking and after completion.
 */
export function formatThinkingTopicLead(
  subject: string,
  elapsedSec: number,
  isCompleted = false
): string {
  const cleanSubject = String(subject || '').trim() || 'আপনার প্রশ্ন';
  const safeSec = Math.max(0, Math.round(Number(elapsedSec) || 0));
  if (!isCompleted) {
    if (safeSec <= 0) return `${cleanSubject} নিয়ে ভাবছি…`;
    return `${cleanSubject} নিয়ে ভাবছি (${toBengaliDigits(safeSec)} সে.)`;
  }
  const finalSec = Math.max(1, safeSec);
  return `${cleanSubject} · ${toBengaliDigits(finalSec)} সেকেন্ড ভেবেছি`;
}

export type DynamicPromptCategory =
  | 'greeting'
  | 'coding'
  | 'bugfix'
  | 'website'
  | 'story'
  | 'question'
  | 'general';

export interface DynamicThinkingProfile {
  topic: string;
  shortSnippet: string;
  category: DynamicPromptCategory;
  isComplex: boolean;
  preferBengali: boolean;
  activeStatusText: string;
  completedStatusText: string;
  thoughtGlimpses: string[];
  contextSteps: string[];
}

function clampShortGlimpse(text: string, maxLen = 36): string {
  const cleaned = String(text || '')
    .replace(/["'“”‘’`*_#>]/g, '')
    .replace(/\s+/g, ' ')
    .trim();
  if (cleaned.length <= maxLen) return cleaned;
  return `${cleaned.slice(0, maxLen - 1).trimEnd()}…`;
}

function extractPromptConceptChips(
  cleanText: string,
  fileNames: string[],
  isGreeting: boolean
): string[] {
  if (isGreeting) return [];
  const chips: string[] = [];
  for (const fn of fileNames.slice(0, 2)) {
    const shortFn = fn.length > 16 ? `${fn.slice(0, 14)}…` : fn;
    if (shortFn && !chips.includes(shortFn)) chips.push(shortFn);
  }

  const stripped = cleanText
    .replace(
      /^(?:please|pls|can you|could you|help me|write|explain|create|make|build|tell me|what is|how to|দয়া করে|দয়া করে|প্লিজ|আমাকে|আমার জন্য|বলো তো|একটা|একটি|এখানে|যখন|কিভাবে|কীভাবে|কেন)\s+/gi,
      ''
    )
    .replace(
      /\s+(?:দিয়ে|দিয়ে|করে দাও|বানিয়ে দাও|তৈরি করে দাও|লিখে দাও|বলো|করো|দাও)$/i,
      ''
    )
    .trim();

  const stopWords = new Set([
    'একটা',
    'একটি',
    'দিয়ে',
    'দিয়ে',
    'করে',
    'দাও',
    'করো',
    'জন্য',
    'থেকে',
    'সাথে',
    'কিভাবে',
    'কীভাবে',
    'এখানে',
    'যখন',
    'তখন',
    'কেন',
    'এবং',
    'অথবা',
    'বা',
    'যাতে',
    'হবে',
    'হয়',
    'হয়',
    'the',
    'and',
    'for',
    'with',
    'that',
    'this',
    'from',
    'into',
    'please',
    'make',
    'build',
    'create',
  ]);

  const rawWords = (stripped || cleanText)
    .replace(/[,:;!?।()[\]{}"'“”‘’]/g, ' ')
    .split(/\s+/)
    .filter((w) => w.length >= 2);

  // First chip: preserve initial 2-3 words (including connectors like 'React এবং Tailwind')
  if (rawWords.length > 0) {
    const firstChip = rawWords.slice(0, 3).join(' ');
    const clampedFirst =
      firstChip.length > 20 ? `${firstChip.slice(0, 18).trimEnd()}…` : firstChip;
    if (clampedFirst && !chips.includes(clampedFirst)) {
      chips.push(clampedFirst);
    }
  }

  // Subsequent chips: group remaining meaningful words into 2-word concept facets
  const remainingWords = rawWords
    .slice(3)
    .filter((w) => !stopWords.has(w.toLowerCase()));
  for (let i = 0; i < remainingWords.length && chips.length < 4; i += 2) {
    const pair = remainingWords.slice(i, i + 2).join(' ');
    if (!pair) continue;
    const clamped = pair.length > 18 ? `${pair.slice(0, 16).trimEnd()}…` : pair;
    if (clamped && !chips.includes(clamped)) {
      chips.push(clamped);
    }
  }

  return chips;
}

/**
 * Extracts a rolling short glimpse (newest 4-5 words, max 36 chars) from live
 * streaming `<think>` text so the horizontal thinking indicator continuously
 * advances as new tokens arrive instead of freezing on the start of a long line.
 */
export function extractLiveRollingThinkingGlimpse(thinkingText: string): string {
  const raw = String(thinkingText || '').trim();
  if (!raw) return '';

  const clauses = raw
    .split(/[.!?।,;—–:\r\n]+/)
    .map((c) =>
      c
        .replace(/^(?:[-*•#>]+|[১-৯\d]+[.)।:-]?|step\s*[১-৯\d]+[:.-]?|ধাপ\s*[১-৯\d]+[:.-]?)\s*/i, '')
        .replace(/["'“”‘’`*_#>]/g, '')
        .replace(/\s+/g, ' ')
        .trim()
    )
    .filter(
      (c) =>
        c.length >= 4 &&
        !/^(?:initiating|starting|beginning|formulating|structuring|evaluating|reviewing|assessing|interpreting|analyzing|understanding|thinking\s+process|thought\s+process|let'?s\s+analyze)/i.test(
          c
        )
    );

  if (clauses.length === 0) return '';
  const latestClause = clauses[clauses.length - 1]!;
  if (latestClause.length <= 36) {
    return latestClause;
  }

  // Split long streaming clause into 4-word rolling windows and show the latest window
  const words = latestClause.split(/\s+/).filter(Boolean);
  if (words.length <= 4) {
    return clampShortGlimpse(latestClause, 36);
  }
  const windowSize = 4;
  const windowStart = Math.floor((words.length - 1) / windowSize) * windowSize;
  const currentWindow = words.slice(windowStart, windowStart + windowSize).join(' ');
  const fallbackWindow = words.slice(-windowSize).join(' ');
  const chosen = currentWindow.length >= 6 ? currentWindow : fallbackWindow;
  return clampShortGlimpse(chosen, 36);
}

/**
 * Dynamically analyzes the user's message content and context to derive concise,
 * short glimpses of how the AI is generating the answer—never parroting
 * "হাই নিয়ে ভাবছি", never freezing on one phrase, and never rendering a long line.
 */
export function analyzeDynamicPromptThinking(
  userPrompt: string,
  thinkingText = '',
  statusSteps: string[] = []
): DynamicThinkingProfile {
  const rawPrompt = String(userPrompt || '').trim();
  const hasFileBlocks = /⟦FILE:([^\n⟦]+)⟧/.test(rawPrompt);
  const fileNames: string[] = [];
  rawPrompt.replace(/⟦FILE:([^\n⟦]+)⟧/g, (_m, name: string) => {
    const cleanName = String(name || '').trim();
    if (cleanName && !fileNames.includes(cleanName)) {
      fileNames.push(cleanName);
    }
    return '';
  });

  const topic = deriveInitialThinkingTopic(rawPrompt);
  const preferBengali = /[\u0980-\u09FF]/.test(`${rawPrompt} ${thinkingText}`);
  const cleanText = rawPrompt
    .replace(/⟦FILE:([^\n⟦]+)⟧[\s\S]*?⟦\/FILE⟧/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  const wordCount = cleanText.split(/\s+/).filter(Boolean).length;

  const isGreeting =
    !hasFileBlocks &&
    wordCount <= 6 &&
    /^(?:hi|hello|hey|yo|sup|thanks|thank you|ok|okay|হ্যালো|হাই|সালাম|আসসালামু আলাইকুম|নমস্কার|ধন্যবাদ|কেমন আছো|কেমন আছেন|কি খবর|কী খবর|শুভ সকাল|শুভ রাত্রি)[?!.\s]*$/i.test(
      cleanText
    );

  const isBugFix =
    /\b(?:bug|fix|error|issue|crash|broken|exception|fail|failing|debug|solve)\b|বাগ|ফিক্স|ত্রুটি|সমস্যা|এরর|সমাধান|কাজ করছে না|কাজ করতেছে না|ভেঙে/i.test(
      cleanText
    );
  const isWebsiteOrUi =
    /\b(?:website|webpage|landing\s*page|dashboard|ui|ux|design|layout|html|css|tailwind|component|theme|card|modal)\b|ওয়েবসাইট|ওয়েবসাইট|ডিজাইন|ইউআই|লেআউট|ড্যাশবোর্ড|পেজ|থিম|কার্ড/i.test(
      cleanText
    );
  const isCoding =
    /\b(?:code|function|api|script|typescript|javascript|react|python|node|database|sql|json|algorithm|class|hook|apk|android|kotlin)\b|কোড|ফাংশন|এপিআই|স্ক্রিপ্ট|ডাটাবেস|অ্যাপ|প্রোগ্রাম|অ্যালগরিদম/i.test(
      cleanText
    );
  const isStoryOrWriting =
    /\b(?:story|poem|essay|article|blog|write|letter|script|novel|paragraph|content)\b|গল্প|কবিতা|রচনা|প্রবন্ধ|নিবন্ধ|লেখো|লিখে|চিঠি|কনটেন্ট|অনুচ্ছেদ/i.test(
      cleanText
    );

  let category: DynamicPromptCategory = 'general';
  if (isGreeting) category = 'greeting';
  else if (isBugFix) category = 'bugfix';
  else if (isWebsiteOrUi) category = 'website';
  else if (isCoding) category = 'coding';
  else if (isStoryOrWriting) category = 'story';
  else if (/[?？]|কেন|কীভাবে|কিভাবে|কী|কি|কোথায়|কখন|how|what|why|when|where|explain/i.test(cleanText)) {
    category = 'question';
  }

  const isComplex =
    !isGreeting &&
    (hasFileBlocks ||
      wordCount > 14 ||
      cleanText.length > 75 ||
      category === 'bugfix' ||
      category === 'website' ||
      category === 'coding' ||
      thinkingText.trim().length > 0 ||
      statusSteps.length > 0);

  const conceptChips = extractPromptConceptChips(cleanText, fileNames, isGreeting);
  const shortSnippet = conceptChips[0] || '';
  const chip1 = conceptChips[0] ? `${conceptChips[0]} · ` : '';
  const chip2 = conceptChips[1] ? `${conceptChips[1]} · ` : chip1;
  const chip3 = conceptChips[2] ? `${conceptChips[2]} · ` : chip2;

  let activeStatusText = '';
  let completedStatusText = '';
  let thoughtGlimpses: string[] = [];

  if (preferBengali) {
    switch (category) {
      case 'greeting':
        activeStatusText = 'প্রসঙ্গ বুঝে উত্তর প্রস্তুত করছি…';
        completedStatusText = 'সংক্ষিপ্ত উত্তর তৈরি সম্পন্ন';
        thoughtGlimpses = [
          'আলাপের প্রসঙ্গ বুঝছি…',
          'প্রাসঙ্গিক সম্ভাষণ বাছাই…',
          'সহজ উত্তর প্রস্তুত করছি…',
        ];
        break;
      case 'bugfix':
        activeStatusText = clampShortGlimpse(`${chip1}ত্রুটির কারণ ও ফিক্স যাচাই…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}সমস্যা নির্ণয় ও সমাধান তৈরি`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}মূল কারণ খুঁজছি…`, 34),
          clampShortGlimpse(`${chip2}কোড ও স্টেট ফ্লো পরীক্ষা…`, 34),
          clampShortGlimpse(`${chip3}সংশোধিত লজিক যাচাই…`, 34),
          'নির্ভুল সমাধান সাজাচ্ছি…',
        ];
        break;
      case 'website':
        activeStatusText = clampShortGlimpse(`${chip1}ইউআই ও লেআউট সাজাচ্ছি…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}ইউআই ও কোড গঠন সম্পন্ন`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}লেআউট ও থিম বিন্যাস…`, 34),
          clampShortGlimpse(`${chip2}কম্পোনেন্ট স্টাইল তৈরি…`, 34),
          clampShortGlimpse(`${chip3}রেসপনসিভ ভিউ যাচাই…`, 34),
          'সম্পূর্ণ ইউআই কোড গোছাচ্ছি…',
        ];
        break;
      case 'coding':
        activeStatusText = clampShortGlimpse(`${chip1}কোড লজিক ও গঠন সাজাচ্ছি…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}কোড ও লজিক তৈরি সম্পন্ন`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}রিকোয়ারমেন্ট ও ফ্লো যাচাই…`, 34),
          clampShortGlimpse(`${chip2}ফাংশন ও লজিক সাজাচ্ছি…`, 34),
          clampShortGlimpse(`${chip3}এজ-কেস ও পারফরম্যান্স যাচাই…`, 34),
          'কার্যকর কোড প্রস্তুত করছি…',
        ];
        break;
      case 'story':
        activeStatusText = clampShortGlimpse(`${chip1}ভাবনা ও লেখার ধারা সাজাচ্ছি…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}লেখার কাঠামো ও ভাষা প্রস্তুত`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}মূল ভাবনা গোছাচ্ছি…`, 34),
          clampShortGlimpse(`${chip2}ঘটনাপ্রবাহ ও ছন্দ বিন্যাস…`, 34),
          'সাবলীল উপস্থাপনা তৈরি করছি…',
        ];
        break;
      case 'question':
        activeStatusText = clampShortGlimpse(`${chip1}তথ্য যাচাই ও উত্তর গোছাচ্ছি…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}মূল তথ্য যাচাই ও উত্তর তৈরি`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}মূল পয়েন্ট যাচাই করছি…`, 34),
          clampShortGlimpse(`${chip2}প্রাসঙ্গিক তথ্য মেলাচ্ছি…`, 34),
          'সহজ ভাষায় উত্তর সাজাচ্ছি…',
        ];
        break;
      default:
        activeStatusText = clampShortGlimpse(`${chip1}প্রসঙ্গ ও উত্তর গোছাচ্ছি…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}বিশ্লেষণ ও উত্তর তৈরি সম্পন্ন`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}মূল বিষয় যাচাই করছি…`, 34),
          clampShortGlimpse(`${chip2}উত্তরের মূল পয়েন্ট সাজাচ্ছি…`, 34),
          'সুস্পষ্ট উত্তর প্রস্তুত করছি…',
        ];
        break;
    }
  } else {
    switch (category) {
      case 'greeting':
        activeStatusText = 'Understanding context & crafting reply…';
        completedStatusText = 'Quick response crafted';
        thoughtGlimpses = ['Reading context…', 'Selecting tone…', 'Crafting concise reply…'];
        break;
      case 'bugfix':
        activeStatusText = clampShortGlimpse(`${chip1}Tracing cause & fix…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}Root cause & fix ready`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}Tracing issue flow…`, 34),
          clampShortGlimpse(`${chip2}Checking state & logic…`, 34),
          'Verifying clean fix…',
        ];
        break;
      case 'website':
        activeStatusText = clampShortGlimpse(`${chip1}Structuring UI & layout…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}UI layout & code ready`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}Planning UI layout…`, 34),
          clampShortGlimpse(`${chip2}Styling components…`, 34),
          'Building clean markup…',
        ];
        break;
      case 'coding':
        activeStatusText = clampShortGlimpse(`${chip1}Designing code & logic…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}Code & logic structured`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}Checking data flow…`, 34),
          clampShortGlimpse(`${chip2}Structuring functions…`, 34),
          'Writing clean implementation…',
        ];
        break;
      case 'story':
        activeStatusText = clampShortGlimpse(`${chip1}Shaping narrative flow…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}Narrative & tone crafted`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}Outlining key theme…`, 34),
          'Polishing expression…',
        ];
        break;
      default:
        activeStatusText = clampShortGlimpse(`${chip1}Evaluating & structuring reply…`, 38);
        completedStatusText = clampShortGlimpse(`${chip1}Key points & reply ready`, 38);
        thoughtGlimpses = [
          clampShortGlimpse(`${chip1}Checking key facts…`, 34),
          clampShortGlimpse(`${chip2}Organizing main points…`, 34),
          'Structuring clear answer…',
        ];
        break;
    }
  }

  // Build concise, short steps (max 2 items, each capped to ~36 chars) for complex tasks
  const extractedFromStream = extractDynamicThinkingSteps(thinkingText, statusSteps);
  const contextSteps: string[] = [...extractedFromStream];

  if (isComplex && contextSteps.length === 0) {
    if (hasFileBlocks && fileNames.length > 0) {
      contextSteps.push(
        clampShortGlimpse(
          preferBengali
            ? `ফাইল (${fileNames[0]}) কনটেক্সট যাচাই`
            : `Inspecting ${fileNames[0]}`,
          36
        )
      );
    }
    if (category === 'bugfix') {
      contextSteps.push(
        clampShortGlimpse(
          preferBengali ? `${chip1}মূল কারণ ও ফ্লো পরীক্ষা` : `${chip1}Tracing root cause`,
          36
        ),
        clampShortGlimpse(
          preferBengali ? `${chip2}সংশোধিত লজিক ও সমাধান তৈরি` : `${chip2}Verifying corrected fix`,
          36
        )
      );
    } else if (category === 'website') {
      contextSteps.push(
        clampShortGlimpse(
          preferBengali ? `${chip1}লেআউট ও কম্পোনেন্ট বিন্যাস` : `${chip1}Layout & components`,
          36
        ),
        clampShortGlimpse(
          preferBengali ? `${chip2}রেসপনসিভ স্টাইল ও কোড তৈরি` : `${chip2}Responsive styles & markup`,
          36
        )
      );
    } else if (category === 'coding') {
      contextSteps.push(
        clampShortGlimpse(
          preferBengali ? `${chip1}লজিক ও ডাটা স্ট্রাকচার যাচাই` : `${chip1}Logic & data flow`,
          36
        ),
        clampShortGlimpse(
          preferBengali ? `${chip2}কার্যকর কোড ও এজ-কেস সমাধান` : `${chip2}Clean code & edge cases`,
          36
        )
      );
    } else {
      contextSteps.push(
        clampShortGlimpse(
          preferBengali ? `${chip1}মূল প্রসঙ্গ ও তথ্য বিশ্লেষণ` : `${chip1}Context & key points`,
          36
        ),
        clampShortGlimpse(
          preferBengali ? `${chip2}সুস্পষ্ট ও সংক্ষিপ্ত উত্তর বিন্যাস` : `${chip2}Structuring clear response`,
          36
        )
      );
    }
  }

  // Deduplicate thoughtGlimpses so consecutive items are never identical
  const uniqueGlimpses: string[] = [];
  for (const g of [...extractedFromStream, ...thoughtGlimpses]) {
    if (g && !uniqueGlimpses.includes(g)) {
      uniqueGlimpses.push(g);
    }
  }

  return {
    topic: shortSnippet || topic,
    shortSnippet,
    category,
    isComplex,
    preferBengali,
    activeStatusText,
    completedStatusText,
    thoughtGlimpses: uniqueGlimpses.slice(0, 6),
    contextSteps: contextSteps.slice(0, 2),
  };
}

/**
 * Extracts short, compact glimpses (max ~36 chars each) from real streamed
 * thinking text and server status events so lines never become overly long.
 */
export function extractDynamicThinkingSteps(
  thinkingText: string,
  statusSteps: string[] = []
): string[] {
  const steps: string[] = [];
  const seen = new Set<string>();

  const pushUnique = (rawLine: string) => {
    const cleaned = String(rawLine || '')
      .replace(/^(?:[-*•#>]+|[১-৯\d]+[.)।:-]?|step\s*[১-৯\d]+[:.-]?|ধাপ\s*[১-৯\d]+[:.-]?)\s*/i, '')
      .replace(/\*\*(.+?)\*\*/g, '$1')
      .replace(/__(.+?)__/g, '$1')
      .replace(/`([^`]+)`/g, '$1')
      .replace(/\s+/g, ' ')
      .trim();
    if (cleaned.length < 4) return;
    const shortLine = clampShortGlimpse(cleaned, 36);
    const key = shortLine.toLowerCase();
    if (seen.has(key)) return;
    seen.add(key);
    steps.push(shortLine);
  };

  const raw = String(thinkingText || '').trim();
  if (raw) {
    const clauses = raw
      .split(/[.!?।,;—–:\r\n]+/)
      .map((c) => c.trim())
      .filter((c) => c.length >= 5);
    for (const c of clauses.slice(-3)) {
      pushUnique(c);
    }
  }

  if (steps.length === 0 && Array.isArray(statusSteps)) {
    for (const st of statusSteps) {
      pushUnique(st);
    }
  }

  return steps.slice(0, 3);
}

/**
 * Formats a compact tabular timer badge (e.g. "0.8s" or "2.4s") for the
 * horizontal thinking header without layout jitter.
 */
export function formatCompactThinkingTimer(
  elapsedMs: number,
  finalDurationSec?: number
): string {
  if (
    typeof finalDurationSec === 'number' &&
    Number.isFinite(finalDurationSec) &&
    finalDurationSec > 0
  ) {
    return finalDurationSec >= 10
      ? `${Math.round(finalDurationSec)}s`
      : `${finalDurationSec.toFixed(1)}s`;
  }
  const sec = Math.max(0.1, elapsedMs / 1000);
  return sec >= 10 ? `${Math.round(sec)}s` : `${sec.toFixed(1)}s`;
}

/**
 * Generates 2-3 concise, context-aware 1-click follow-up prompt suggestions
 * based on the user's message and AI's response.
 */
export function generateContextualFollowUpChips(
  userPrompt: string,
  aiResponseText: string
): string[] {
  const prompt = String(userPrompt || '').trim();
  const reply = String(aiResponseText || '').trim();
  if (!reply || reply.length < 18) return [];

  const profile = analyzeDynamicPromptThinking(prompt);
  if (profile.category === 'greeting' && reply.length < 120) {
    return [];
  }

  const hasCodeBlock = /```[\s\S]+?```/.test(reply);
  const preferBn = /[\u0980-\u09FF]/.test(`${prompt} ${reply}`);
  const topicTag = profile.shortSnippet ? ` (${profile.shortSnippet})` : '';

  if (preferBn) {
    if (hasCodeBlock || profile.category === 'coding') {
      return [
        `কোডটি আরও অপ্টিমাইজ ও সংক্ষিপ্ত করো${topicTag}`,
        `এই কোডের প্রতিটি অংশ সহজভাবে বুঝিয়ে দাও`,
        `এতে এরর হ্যান্ডলিং ও টেস্ট কেস যোগ করো`,
      ];
    }
    if (profile.category === 'bugfix') {
      return [
        `এই সমস্যার স্থায়ী সমাধান ও এজ-কেস দেখাও${topicTag}`,
        `ফিক্স করা সম্পূর্ণ কোড ব্লকটি দাও`,
        `কেন এই বাগটি হয়েছিল তা সংক্ষেপে বুঝিয়ে দাও`,
      ];
    }
    if (profile.category === 'website') {
      return [
        `মোবাইল রেসপনসিভ ও ডার্ক থিম আরও উন্নত করো${topicTag}`,
        `এতে স্মুথ অ্যানিমেশন ও ইন্টারঅ্যাক্টিভ ফিচার যোগ করো`,
        `সম্পূর্ণ কোডটি ডাউনলোডযোগ্য ফাইলে সাজিয়ে দাও`,
      ];
    }
    if (profile.category === 'story') {
      return [
        `এর পরবর্তী অংশ আরও আকর্ষণীয়ভাবে লেখো${topicTag}`,
        `ভাষা আরও সাবলীল ও সংক্ষিপ্ত করো`,
        `এতে আরও বাস্তবধর্মী সংলাপ যোগ করো`,
      ];
    }
    return [
      `বাস্তব উদাহরণসহ আরও সহজভাবে বলো${topicTag}`,
      `এর মূল পয়েন্টগুলো বুলেট আকারে সংক্ষেপে দাও`,
      `এ বিষয়ে পরবর্তী ধাপ বা করণীয় কী?`,
    ];
  }

  if (hasCodeBlock || profile.category === 'coding') {
    return [
      `Optimize and simplify this code${topicTag}`,
      'Explain how each part of this code works',
      'Add error handling and unit tests',
    ];
  }
  if (profile.category === 'bugfix') {
    return [
      `Show edge cases and root-cause prevention${topicTag}`,
      'Provide the complete fixed code block',
      'Explain why this bug occurred',
    ];
  }
  if (profile.category === 'website') {
    return [
      `Enhance mobile responsiveness and dark mode${topicTag}`,
      'Add smooth micro-interactions and polish',
      'Organize into clean modular components',
    ];
  }
  return [
    `Explain with a practical example${topicTag}`,
    'Summarize the key takeaways in bullet points',
    'What are the best next steps or edge cases?',
  ];
}




