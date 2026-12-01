import React, { useEffect, useState } from 'react';
import {
  Mic,
  Volume2,
  Play,
  Square,
  Smartphone,
  ShieldCheck,
  BatteryCharging,
  Activity,
} from 'lucide-react';
import { AppSettings } from '../../types';
import {
  bilingualSpeechPlayer,
  resolveTtsVoicePersona,
} from '../../utils/voiceEngine';
import {
  androidBackgroundAgentController,
  AndroidBackgroundAgentStatus,
} from '../../utils/androidBackgroundAgent';
import {
  SettingSelect,
  SettingToggle,
  SettingsCard,
} from '../SettingsControls';

interface VoiceAudioSectionProps {
  settings: AppSettings;
  onUpdate: (partial: Partial<AppSettings>) => void;
  notify?: (msg: string) => void;
}

const SPEED_PRESETS = [0.8, 1.0, 1.2, 1.5] as const;

export const VoiceAudioSection: React.FC<VoiceAudioSectionProps> = ({
  settings,
  onUpdate,
  notify,
}) => {
  const [testingSpeech, setTestingSpeech] = useState(false);
  const [testUsingBackup, setTestUsingBackup] = useState(false);
  const [agentStatus, setAgentStatus] = useState<AndroidBackgroundAgentStatus>(
    () => androidBackgroundAgentController.getStatus()
  );

  const vlang = settings.vlang || 'bn-BD';
  const voiceSpeed =
    typeof settings.voiceSpeed === 'number' ? settings.voiceSpeed : 1.0;
  const resolvedPersona = resolveTtsVoicePersona(settings.ttsVoice);
  const ttsSelectValue =
    settings.ttsVoice &&
    ['Kore', 'Zephyr', 'Puck', 'Charon', 'Fenrir'].includes(settings.ttsVoice)
      ? settings.ttsVoice
      : resolvedPersona;

  useEffect(() => {
    const unsub = bilingualSpeechPlayer.subscribe((st) => {
      if (st.msgId === 'settings-voice-test') {
        setTestingSpeech(st.status !== 'idle');
        setTestUsingBackup(Boolean(st.isBackupVoice));
      } else if (st.status === 'idle') {
        setTestingSpeech(false);
        setTestUsingBackup(false);
      }
    });
    return unsub;
  }, []);

  useEffect(() => {
    androidBackgroundAgentController.syncSettings(settings);
    const unsub = androidBackgroundAgentController.subscribe((st) => {
      setAgentStatus(st);
    });
    return unsub;
  }, [settings]);

  const handleTestVoice = () => {
    if (testingSpeech) {
      bilingualSpeechPlayer.stop();
      setTestingSpeech(false);
      setTestUsingBackup(false);
      return;
    }
    setTestingSpeech(true);
    setTestUsingBackup(false);
    const sample =
      vlang === 'en-US'
        ? 'Hello! SMFTA voice system is active and ready to assist you.'
        : 'হ্যালো! আপনার ভয়েস এবং লাইভ ক্যাপশন সিস্টেম সঠিকভাবে কাজ করছে।';
    bilingualSpeechPlayer.speak({
      text: sample,
      msgId: 'settings-voice-test',
      preferredLang: vlang === 'en-US' ? 'en-US' : 'bn-BD',
      voiceProfile: ttsSelectValue,
      geminiVoice: resolvedPersona,
      rate: voiceSpeed,
      onDone: () => {
        setTestingSpeech(false);
        setTestUsingBackup(false);
      },
    });
    notify?.(`ভয়েস টেস্ট চালু হয়েছে (${resolvedPersona})`);
  };

  const bgAssistantOn = settings.androidBackgroundAssistant !== false;
  const wakeWordOn = settings.androidWakeWordEnabled !== false;
  const smftWakeOn = settings.androidWakeWordSmft !== false;
  const myAgentWakeOn = settings.androidWakeWordMyAgent !== false;
  const voiceResponseOn = settings.androidVoiceResponseEnabled !== false;

  const serviceStatusText = !bgAssistantOn
    ? 'Stopped (Background Assistant OFF)'
    : !wakeWordOn || (!smftWakeOn && !myAgentWakeOn)
      ? 'Standby (Wake Word OFF)'
      : agentStatus.serviceState === 'running_listening' ||
          agentStatus.serviceRunning
        ? `Active · Listening (${[
            smftWakeOn ? '"Hello SMFT"' : null,
            myAgentWakeOn ? '"Hello My Agent"' : null,
          ]
            .filter(Boolean)
            .join(', ')})`
        : 'Ready on Unlock / Standby';

  return (
    <div className="space-y-3" data-testid="settings-section-voice">
      <SettingsCard
        title="Speech Recognition & Live Input (STT)"
        rightSlot={
          <span className="inline-flex items-center gap-1 text-[11px] font-medium text-[var(--primary)]">
            <Mic className="w-3.5 h-3.5" />
            Hybrid STT + Cloud
          </span>
        }
      >
        <SettingSelect
          label="Voice Recognition Language"
          testId="voice-stt-lang-select"
          value={vlang}
          options={[
            { value: 'bn-BD', label: 'বাংলা (Bangladesh / Bilingual STT)' },
            { value: 'en-US', label: 'English (United States)' },
            { value: 'hi-IN', label: 'हिन्दी (India)' },
          ]}
          onChange={(val) =>
            onUpdate({ vlang: val as AppSettings['vlang'] })
          }
        />

        <SettingToggle
          label="Live Voice Captions Above Waveform"
          description="কথা বলার সাথে সাথে ওয়েভফর্মের উপরে রিয়েল-টাইম লেখা দেখাবে"
          checked={settings.voiceLiveCaptions !== false}
          testId="voice-live-captions-toggle"
          onChange={(v) => onUpdate({ voiceLiveCaptions: v })}
        />

        <SettingToggle
          label="Auto-Listen in Voice Mode"
          description="ভয়েস মোডে ঢোকার সাথে সাথে স্বয়ংক্রিয়ভাবে শোনা শুরু করবে"
          checked={Boolean(settings.autoVoice)}
          testId="voice-auto-listen-toggle"
          onChange={(v) => onUpdate({ autoVoice: v })}
        />
      </SettingsCard>

      <SettingsCard
        title="Text-to-Speech Playback (TTS)"
        rightSlot={
          <button
            type="button"
            data-testid="voice-test-play-btn"
            onClick={handleTestVoice}
            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-[11.5px] font-medium border border-[var(--border)] bg-[var(--surface-2)] text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
          >
            {testingSpeech ? (
              <>
                <Square className="w-3 h-3 fill-current" />
                Stop Test
              </>
            ) : (
              <>
                <Play className="w-3 h-3 fill-current" />
                Test Voice
              </>
            )}
          </button>
        }
      >
        <SettingSelect
          label="Voice Persona (Synced with Live Call & Read Aloud)"
          testId="voice-tts-profile-select"
          value={ttsSelectValue}
          options={[
            { value: 'Kore', label: 'Kore — Natural Female (Warm · বাংলা/English)' },
            { value: 'Zephyr', label: 'Zephyr — Natural Female (Bright · Clear)' },
            { value: 'Puck', label: 'Puck — Crisp Male' },
            { value: 'Charon', label: 'Charon — Deep Male' },
            { value: 'Fenrir', label: 'Fenrir — Bold Male' },
          ]}
          onChange={(val) =>
            onUpdate({ ttsVoice: val as AppSettings['ttsVoice'] })
          }
        />

        {testUsingBackup && (
          <div
            data-testid="voice-backup-notice"
            className="mt-1 px-2.5 py-1.5 rounded-lg bg-amber-500/10 border border-amber-500/30 text-[11.5px] text-amber-500 dark:text-amber-300"
          >
            ব্যাকআপ ভয়েস চলছে — প্রাইমারি Gemini ভয়েস সাময়িকভাবে পাওয়া যায়নি।
          </div>
        )}

        <div className="py-2.5 space-y-2.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Volume2 className="w-4 h-4 text-[var(--primary)] shrink-0" />
              <span className="text-[13.5px] font-medium text-[var(--ink)]">
                Playback Speed
              </span>
            </div>
            <div className="flex items-center gap-1.5">
              {SPEED_PRESETS.map((spd) => (
                <button
                  key={spd}
                  type="button"
                  data-testid={`voice-speed-${spd}`}
                  onClick={() => onUpdate({ voiceSpeed: spd })}
                  className={`px-2 py-0.5 rounded-md text-[11.5px] font-mono border transition-colors cursor-pointer ${
                    Math.abs(voiceSpeed - spd) < 0.05
                      ? 'bg-[var(--primary)] border-[var(--primary)] text-white'
                      : 'bg-[var(--surface-2)] border-[var(--border)] text-[var(--ink-dim)] hover:text-[var(--ink)]'
                  }`}
                >
                  {spd.toFixed(1)}x
                </button>
              ))}
            </div>
          </div>
          <input
            type="range"
            min="0.5"
            max="2.0"
            step="0.1"
            aria-label="Speech Playback Speed"
            data-testid="voice-speed-slider"
            value={voiceSpeed}
            onChange={(e) =>
              onUpdate({ voiceSpeed: parseFloat(e.target.value) })
            }
            className="w-full accent-[var(--primary)] cursor-pointer"
          />
        </div>
      </SettingsCard>

      {/* Native Android Integration — Background AI Agent (9 Required Controls) */}
      <SettingsCard
        title="Native Android Integration — Background AI Agent"
        testId="android-background-agent-card"
        rightSlot={
          <span className="inline-flex items-center gap-1 text-[11px] font-medium text-[var(--primary)]">
            <Smartphone className="w-3.5 h-3.5" />
            {agentStatus.isNativeAndroid ? 'Android APK Connected' : 'Hybrid Bridge'}
          </span>
        }
      >
        {/* 1. Background Assistant ON/OFF */}
        <SettingToggle
          label="Background Assistant"
          description="ফোন Unlock করার পর এবং অ্যাপের বাইরে ব্যাকগ্রাউন্ডে Assistant প্রস্তুত রাখবে"
          checked={bgAssistantOn}
          testId="android-bg-assistant-toggle"
          onChange={(v) => onUpdate({ androidBackgroundAssistant: v })}
        />

        {/* 2. Wake Word ON/OFF */}
        <SettingToggle
          label="Wake Word Detection"
          description="নির্দিষ্ট Wake Word শুনলেই Assistant সক্রিয় হয়ে সাড়া দেবে"
          checked={wakeWordOn}
          disabled={!bgAssistantOn}
          testId="android-wake-word-toggle"
          onChange={(v) => onUpdate({ androidWakeWordEnabled: v })}
        />

        {/* 3. SMFT Wake Word */}
        <SettingToggle
          label='SMFT Wake Word ("Hello SMFT")'
          description='"Hello SMFT" বললে Assistant সক্রিয় হবে'
          checked={smftWakeOn}
          disabled={!bgAssistantOn || !wakeWordOn}
          testId="android-wake-smft-toggle"
          onChange={(v) => onUpdate({ androidWakeWordSmft: v })}
        />

        {/* 4. My Agent Wake Word */}
        <SettingToggle
          label='My Agent Wake Word ("Hello My Agent")'
          description='"Hello My Agent" বললে Assistant সক্রিয় হবে'
          checked={myAgentWakeOn}
          disabled={!bgAssistantOn || !wakeWordOn}
          testId="android-wake-my-agent-toggle"
          onChange={(v) => onUpdate({ androidWakeWordMyAgent: v })}
        />

        {/* 5. Voice Response ON/OFF */}
        <SettingToggle
          label="Voice Response"
          description="ব্যাকগ্রাউন্ডে ও অ্যাপের বাইরে ভয়েসের মাধ্যমে উত্তর শোনাবে"
          checked={voiceResponseOn}
          disabled={!bgAssistantOn}
          testId="android-voice-response-toggle"
          onChange={(v) => onUpdate({ androidVoiceResponseEnabled: v })}
        />

        {/* 6. Background Microphone Permission */}
        <div
          data-testid="android-mic-permission-row"
          className="flex items-center justify-between gap-4 py-2.5 border-b border-[var(--border)]"
        >
          <div className="min-w-0">
            <div className="text-[13.5px] font-medium text-[var(--ink)]">
              Background Microphone Permission
            </div>
            <div className="text-[11.5px] text-[var(--ink-dim)]">
              {agentStatus.micPermissionGranted
                ? 'Granted — মাইক্রোফোন অনুমতি সক্রিয় আছে'
                : 'Not Granted — ব্যাকগ্রাউন্ড ভয়েসের জন্য মাইক্রোফোন অনুমতি দিন'}
            </div>
          </div>
          <button
            type="button"
            data-testid="android-mic-permission-btn"
            onClick={async () => {
              const granted =
                await androidBackgroundAgentController.requestMicrophonePermission();
              notify?.(
                granted
                  ? 'Microphone permission granted'
                  : 'Microphone permission request sent'
              );
            }}
            className="shrink-0 px-2.5 py-1 rounded-lg text-[11.5px] font-medium border border-[var(--border)] bg-[var(--surface-2)] text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
          >
            {agentStatus.micPermissionGranted ? 'Granted ✓' : 'Grant Permission'}
          </button>
        </div>

        {/* 7. Accessibility Permission */}
        <div
          data-testid="android-accessibility-permission-row"
          className="flex items-center justify-between gap-4 py-2.5 border-b border-[var(--border)]"
        >
          <div className="min-w-0">
            <div className="flex items-center gap-1.5 text-[13.5px] font-medium text-[var(--ink)]">
              <ShieldCheck className="w-3.5 h-3.5 text-[var(--primary)] shrink-0" />
              <span>Accessibility Permission</span>
            </div>
            <div className="text-[11.5px] text-[var(--ink-dim)]">
              {agentStatus.accessibilityEnabled
                ? 'Enabled — অ্যাপ খোলা, বাটন ক্লিক, স্ক্রল ও মাল্টি-স্টেপ অটোমেশন সক্রিয়'
                : 'ফোন অটোমেশন (Open App, Click, Scroll, Type, Back) চালাতে Accessibility চালু করুন'}
            </div>
          </div>
          <button
            type="button"
            data-testid="android-accessibility-permission-btn"
            onClick={() => {
              const opened =
                androidBackgroundAgentController.openAccessibilitySettings();
              notify?.(
                opened
                  ? 'Opening Android Accessibility Settings…'
                  : 'Enable SMFTA Accessibility Service in Android Settings > Accessibility'
              );
            }}
            className="shrink-0 px-2.5 py-1 rounded-lg text-[11.5px] font-medium border border-[var(--border)] bg-[var(--surface-2)] text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
          >
            {agentStatus.accessibilityEnabled ? 'Enabled ✓' : 'Open Settings'}
          </button>
        </div>

        {/* 8. Background Service Status */}
        <div
          data-testid="android-service-status-row"
          className="flex items-center justify-between gap-4 py-2.5 border-b border-[var(--border)]"
        >
          <div className="min-w-0">
            <div className="flex items-center gap-1.5 text-[13.5px] font-medium text-[var(--ink)]">
              <Activity className="w-3.5 h-3.5 text-[var(--primary)] shrink-0" />
              <span>Background Service Status</span>
            </div>
            <div
              data-testid="android-service-status-text"
              className="text-[11.5px] text-[var(--ink-dim)]"
            >
              {serviceStatusText}
              {agentStatus.lastWakeWordDetected
                ? ` · Last Wake: ${agentStatus.lastWakeWordDetected}`
                : ''}
            </div>
          </div>
          <span
            data-testid="android-service-status-badge"
            className={`shrink-0 px-2 py-0.5 rounded-md text-[11px] font-medium border ${
              bgAssistantOn && wakeWordOn && (smftWakeOn || myAgentWakeOn)
                ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-500'
                : 'bg-[var(--surface-2)] border-[var(--border)] text-[var(--ink-dim)]'
            }`}
          >
            {bgAssistantOn ? 'ON' : 'OFF'}
          </span>
        </div>

        {/* 9. Battery Optimization Guidance */}
        <div
          data-testid="android-battery-guidance-row"
          className="flex items-center justify-between gap-4 py-2.5"
        >
          <div className="min-w-0">
            <div className="flex items-center gap-1.5 text-[13.5px] font-medium text-[var(--ink)]">
              <BatteryCharging className="w-3.5 h-3.5 text-[var(--primary)] shrink-0" />
              <span>Battery Optimization Guidance</span>
            </div>
            <div className="text-[11.5px] text-[var(--ink-dim)]">
              {agentStatus.batteryOptimizationIgnored
                ? 'Unrestricted — ব্যাকগ্রাউন্ডে নিরবচ্ছিন্নভাবে চলার জন্য অপ্টিমাইজেশন মুক্ত'
                : 'ফোন লক/আনলক ও ব্যাকগ্রাউন্ডে সার্ভিস চালু রাখতে Battery setting-এ "Unrestricted" করুন'}
            </div>
          </div>
          <button
            type="button"
            data-testid="android-battery-guidance-btn"
            onClick={() => {
              const opened =
                androidBackgroundAgentController.requestIgnoreBatteryOptimizations();
              notify?.(
                opened
                  ? 'Opening Android Battery Optimization Settings…'
                  : 'Set SMFTA AI Pro Battery Usage to "Unrestricted" in Android App Info'
              );
            }}
            className="shrink-0 px-2.5 py-1 rounded-lg text-[11.5px] font-medium border border-[var(--border)] bg-[var(--surface-2)] text-[var(--ink)] hover:bg-[var(--surface-hover)] transition-colors cursor-pointer"
          >
            {agentStatus.batteryOptimizationIgnored
              ? 'Unrestricted ✓'
              : 'Configure'}
          </button>
        </div>
      </SettingsCard>
    </div>
  );
};

