import assert from 'node:assert/strict';
import test from 'node:test';
import { AppSettings } from '../types';
import {
  androidBackgroundAgentController,
  formatAutomationResultsForAi,
  inferAutomationCommandFromUserQuery,
  matchWakeWordTranscript,
  parseAndroidAutomationDirectives,
  WakeWordConfig,
} from './androidBackgroundAgent';

const BOTH_ENABLED: WakeWordConfig = {
  wakeWordEnabled: true,
  smftWakeWordEnabled: true,
  myAgentWakeWordEnabled: true,
};

test('matchWakeWordTranscript detects "SMFT" and "My Agent" wake words with optional greetings and trailing commands', () => {
  const smftHello = matchWakeWordTranscript('Hello SMFT', BOTH_ENABLED);
  assert.equal(smftHello.matched, true);
  assert.equal(smftHello.wakeWord, 'SMFT');
  assert.equal(smftHello.commandAfterWakeWord, '');

  const smftWithCmd = matchWakeWordTranscript(
    'Hello SMFT, open WhatsApp and send a message',
    BOTH_ENABLED
  );
  assert.equal(smftWithCmd.matched, true);
  assert.equal(smftWithCmd.wakeWord, 'SMFT');
  assert.equal(
    smftWithCmd.commandAfterWakeWord,
    'open WhatsApp and send a message'
  );

  const myAgentHello = matchWakeWordTranscript('Hello My Agent', BOTH_ENABLED);
  assert.equal(myAgentHello.matched, true);
  assert.equal(myAgentHello.wakeWord, 'My Agent');
  assert.equal(myAgentHello.commandAfterWakeWord, '');

  const myAgentBn = matchWakeWordTranscript(
    'হ্যালো মাই এজেন্ট আজকের আবহাওয়া কেমন?',
    BOTH_ENABLED
  );
  assert.equal(myAgentBn.matched, true);
  assert.equal(myAgentBn.wakeWord, 'My Agent');
  assert.equal(myAgentBn.commandAfterWakeWord, 'আজকের আবহাওয়া কেমন?');

  // Respects individual wake-word toggles in Settings
  const onlyMyAgent = matchWakeWordTranscript('Hello SMFT', {
    wakeWordEnabled: true,
    smftWakeWordEnabled: false,
    myAgentWakeWordEnabled: true,
  });
  assert.equal(onlyMyAgent.matched, false);

  const onlySmft = matchWakeWordTranscript('Hello My Agent', {
    wakeWordEnabled: true,
    smftWakeWordEnabled: true,
    myAgentWakeWordEnabled: false,
  });
  assert.equal(onlySmft.matched, false);

  const masterOff = matchWakeWordTranscript('Hello SMFT', {
    wakeWordEnabled: false,
    smftWakeWordEnabled: true,
    myAgentWakeWordEnabled: true,
  });
  assert.equal(masterOff.matched, false);
});

test('parseAndroidAutomationDirectives and inferAutomationCommandFromUserQuery handle all 8 phone automation capabilities', () => {
  const aiResponse =
    'হোয়াটসঅ্যাপ ওপেন করছি। ⟦ANDROID_ACTION:{"type":"open_app","target":"WhatsApp"}⟧ ⟦ANDROID_ACTION:{"type":"click","target":"Search"}⟧';
  const parsed = parseAndroidAutomationDirectives(aiResponse);
  assert.equal(parsed.cleanText, 'হোয়াটসঅ্যাপ ওপেন করছি।');
  assert.equal(parsed.commands.length, 2);
  assert.equal(parsed.commands[0].type, 'open_app');
  assert.equal(parsed.commands[0].target, 'WhatsApp');
  assert.equal(parsed.commands[1].type, 'click');
  assert.equal(parsed.commands[1].target, 'Search');

  assert.deepEqual(inferAutomationCommandFromUserQuery('open YouTube'), {
    type: 'open_app',
    target: 'YouTube',
  });
  assert.deepEqual(inferAutomationCommandFromUserQuery('click Send'), {
    type: 'click',
    target: 'Send',
  });
  assert.deepEqual(inferAutomationCommandFromUserQuery('scroll down'), {
    type: 'scroll',
    direction: 'down',
  });
  assert.deepEqual(inferAutomationCommandFromUserQuery('go back'), {
    type: 'back',
  });
  assert.deepEqual(inferAutomationCommandFromUserQuery('read screen'), {
    type: 'read_ui',
  });
  assert.deepEqual(
    inferAutomationCommandFromUserQuery('type Hello World in Message'),
    {
      type: 'enter_text',
      text: 'Hello World',
      target: 'Message',
    }
  );

  const multi = inferAutomationCommandFromUserQuery(
    'open WhatsApp and then click Search and then type Hello'
  );
  assert.equal(multi?.type, 'multi_step');
  assert.equal(multi?.steps?.length, 3);
  assert.equal(multi?.steps?.[0].type, 'open_app');
  assert.equal(multi?.steps?.[1].type, 'click');
  assert.equal(multi?.steps?.[2].type, 'enter_text');

  const formatted = formatAutomationResultsForAi([
    {
      ok: true,
      actionType: 'open_app',
      target: 'WhatsApp',
      message: 'Launched com.whatsapp',
      timestamp: 1000,
    },
  ]);
  assert.equal(
    formatted.includes(
      '[ANDROID_ACTION_RESULT #1] open_app (WhatsApp) -> SUCCESS: Launched com.whatsapp'
    ),
    true
  );
});

test('syncSettings forwards active Web AI provider, API key, model, baseUrl, customHeaders, and wake-word config to SMFTAApkBridge', () => {
  const captured: {
    configuredAgentPayload: Record<string, unknown> | null;
    syncedAiConfigPayload: Record<string, unknown> | null;
  } = {
    configuredAgentPayload: null,
    syncedAiConfigPayload: null,
  };

  const g = globalThis as unknown as {
    window?: Record<string, unknown>;
    document?: {
      visibilityState?: string;
      addEventListener?: () => void;
    };
  };

  const prevWindow = g.window;
  const prevDoc = g.document;
  try {
    g.document = {
      visibilityState: 'visible',
      addEventListener: () => {},
    };
    g.window = {
      SMFTAApkBridge: {
        configureBackgroundAgent: (json: string) => {
          captured.configuredAgentPayload = JSON.parse(json) as Record<
            string,
            unknown
          >;
          return JSON.stringify({ ok: true });
        },
        syncAiEngineConfig: (json: string) => {
          captured.syncedAiConfigPayload = JSON.parse(json) as Record<
            string,
            unknown
          >;
          return true;
        },
        getBackgroundAgentStatus: () =>
          JSON.stringify({
            ok: true,
            isNativeAndroid: true,
            serviceRunning: true,
            serviceState: 'running_listening',
            micPermissionGranted: true,
            accessibilityEnabled: true,
            batteryOptimizationIgnored: true,
          }),
      },
    };

    androidBackgroundAgentController.syncSettings({
      provider: 'openrouter',
      activeProfileId: 'prof_1',
      externalKeys: 'sk-or-v1-abc123',
      externalModel: 'anthropic/claude-3.5-sonnet',
      externalBaseUrl: 'https://openrouter.ai/api/v1/chat/completions',
      customHeaders: '{"HTTP-Referer":"https://smfta.ai"}',
      customInst: 'Be concise.',
      globalInstructions: 'Use Bangla and English.',
      mode: 'power',
      replyLang: 'bn',
      vlang: 'bn-BD',
      thinkingEnabled: true,
      autoMemory: true,
      memoryPaused: false,
      androidBackgroundAssistant: true,
      androidWakeWordEnabled: true,
      androidWakeWordSmft: true,
      androidWakeWordMyAgent: true,
      androidVoiceResponseEnabled: true,
    } as unknown as AppSettings);

    assert.notEqual(captured.configuredAgentPayload, null);
    assert.equal(
      captured.configuredAgentPayload?.backgroundAssistantEnabled,
      true
    );
    assert.equal(captured.configuredAgentPayload?.smftWakeWordEnabled, true);
    assert.equal(captured.configuredAgentPayload?.myAgentWakeWordEnabled, true);

    assert.notEqual(captured.syncedAiConfigPayload, null);
    assert.equal(captured.syncedAiConfigPayload?.provider, 'openrouter');
    assert.equal(
      captured.syncedAiConfigPayload?.externalKeys,
      'sk-or-v1-abc123'
    );
    assert.equal(
      captured.syncedAiConfigPayload?.externalModel,
      'anthropic/claude-3.5-sonnet'
    );
    assert.equal(
      captured.syncedAiConfigPayload?.externalBaseUrl,
      'https://openrouter.ai/api/v1/chat/completions'
    );
    assert.equal(
      captured.syncedAiConfigPayload?.customHeaders,
      '{"HTTP-Referer":"https://smfta.ai"}'
    );
    assert.equal(captured.syncedAiConfigPayload?.mode, 'power');
    assert.equal(captured.syncedAiConfigPayload?.replyLang, 'bn');
    assert.equal(captured.syncedAiConfigPayload?.thinkingEnabled, true);
    assert.equal(captured.syncedAiConfigPayload?.autoMemory, true);
    assert.equal(
      captured.syncedAiConfigPayload?.voiceResponseEnabled,
      true
    );
  } finally {
    g.window = prevWindow;
    g.document = prevDoc;
  }
});

