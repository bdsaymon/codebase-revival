//#region node_modules/.nitro/vite/services/ssr/assets/thinking-B9cCsBae.js
function detectGeminiThinkingStyle(modelId) {
	const m = String(modelId || "").toLowerCase().trim();
	if (!m) return "none";
	if (/gemini-[34]|smfta-v5|smfta-v2-pro|smfta-max/i.test(m)) return "gemini3_level";
	if (/gemini-2\.5|smfta-flash|smfta-pro|smfta-ultra/i.test(m)) return "gemini25_budget";
	return "none";
}
function isThinkingCapableModel(modelId) {
	const m = String(modelId || "").toLowerCase().trim();
	if (!m) return false;
	if (detectGeminiThinkingStyle(m) !== "none") return true;
	return /deepseek-r1|deepseek-reasoner|deepseek-v4|qwen3|qwq|o1|o3|o4|gpt-oss|gpt-5|claude-3-7|claude-sonnet-4|claude-opus-4|claude-sonnet-5|claude-opus-4\.8|mercury|reasoning|think/i.test(m);
}
function supportsNativeThinking(providerId, modelId) {
	const m = String(modelId || "").toLowerCase().trim();
	const p = String(providerId || "").toLowerCase().trim();
	if (m && isThinkingCapableModel(m)) return true;
	if ((p === "gemini" || p === "gemini_custom" || p === "gemini_openai" || p === "gemini_server" || p === "firebase_v2") && (!m || /gemini-2\.5|gemini-[34]|smfta-/i.test(m))) return true;
	if (p === "smfta_cloud" || p === "xrahat") return true;
	return false;
}
function resolveGeminiThinkingBudget(effort, thinkingEnabled = true) {
	if (!thinkingEnabled || effort === "off") return 0;
	if (effort === "low") return 1024;
	if (effort === "medium") return 4096;
	if (effort === "high") return 12288;
	return -1;
}
function resolveGemini3ThinkingLevel(effort, thinkingEnabled = true) {
	if (!thinkingEnabled || effort === "off") return null;
	if (effort === "low") return "LOW";
	if (effort === "high") return "HIGH";
	return "MEDIUM";
}
function buildGeminiThinkingConfig(modelOrParams, effortArg, thinkingEnabledArg) {
	const modelId = typeof modelOrParams === "string" ? modelOrParams : modelOrParams.modelId;
	const thinkingMode = typeof modelOrParams === "string" ? effortArg ?? "auto" : modelOrParams.thinkingMode ?? "auto";
	const thinkingEnabled = typeof modelOrParams === "string" ? thinkingEnabledArg ?? true : modelOrParams.thinkingEnabled ?? true;
	const style = detectGeminiThinkingStyle(modelId);
	if (style === "none") return;
	const enabled = thinkingEnabled !== false && thinkingMode !== "off";
	const lowerModel = modelId.toLowerCase();
	if (!enabled) {
		if (/gemini-4/.test(lowerModel)) return {
			thinkingLevel: "LOW",
			includeThoughts: false
		};
		if (/gemini-3\.1-flash-lite/.test(lowerModel)) return {
			thinkingLevel: "MINIMAL",
			includeThoughts: false
		};
		return;
	}
	if (style === "gemini25_budget") return {
		thinkingBudget: resolveGeminiThinkingBudget(thinkingMode, true),
		includeThoughts: true
	};
	let level = resolveGemini3ThinkingLevel(thinkingMode, true);
	const lower = modelId.toLowerCase();
	if (level === "MINIMAL" && /gemini-3\.8|gemini-4/.test(lower)) level = /gemini-4/.test(lower) ? "MEDIUM" : "LOW";
	if (!level && /gemini-4-hydrogen/.test(lower)) level = "MEDIUM";
	return {
		...level ? { thinkingLevel: level } : {},
		includeThoughts: true
	};
}
function extractSseEventsFromLine(rawPayload) {
	const payload = String(rawPayload || "").trim();
	if (!payload || payload === "[DONE]") return {
		thinking: "",
		text: ""
	};
	try {
		const parsed = JSON.parse(payload);
		let thinking = "";
		let text = "";
		let finishReason;
		const candidates = parsed.candidates;
		if (Array.isArray(candidates) && candidates.length > 0) {
			if (typeof candidates[0]?.finishReason === "string" && candidates[0].finishReason) finishReason = candidates[0].finishReason;
			const parts = candidates[0]?.content?.parts;
			if (Array.isArray(parts)) {
				for (const p of parts) if (typeof p?.text === "string" && p.text) if (p.thought === true) thinking += p.text;
				else text += p.text;
				return {
					thinking,
					text,
					...finishReason ? { finishReason } : {}
				};
			}
		}
		const choices = parsed.choices;
		if (Array.isArray(choices) && choices.length > 0) {
			if (typeof choices[0]?.finish_reason === "string" && choices[0].finish_reason) finishReason = choices[0].finish_reason;
			const delta = choices[0]?.delta;
			if (delta) {
				const r = delta.reasoning_content || delta.reasoning || delta.thinking || "";
				if (typeof r === "string" && r) thinking += r;
				if (typeof delta.content === "string" && delta.content) text += delta.content;
				return {
					thinking,
					text,
					...finishReason ? { finishReason } : {}
				};
			}
		}
		if (parsed.type === "content_block_delta" && parsed.delta) {
			const d = parsed.delta;
			if (d.type === "thinking_delta" && typeof d.thinking === "string") thinking += d.thinking;
			else if (typeof d.text === "string") text += d.text;
			return {
				thinking,
				text
			};
		}
		if (typeof parsed.thinking === "string") thinking += parsed.thinking;
		if (typeof parsed.text === "string") text += parsed.text;
		else if (typeof parsed.delta === "string") text += parsed.delta;
		return {
			thinking,
			text
		};
	} catch {
		return {
			thinking: "",
			text: ""
		};
	}
}
/**
* Formats raw model reasoning text into clean step sections without raw
* `**heading**` or `###` markdown syntax cluttering the Thinking panel.
*/
function formatThinkingParagraphs(thinkingText) {
	const raw = String(thinkingText || "").trim();
	if (!raw) return [];
	const blocks = raw.split(/\n{2,}/).map((b) => b.trim()).filter(Boolean);
	const result = [];
	for (const block of blocks) {
		const lines = block.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
		if (lines.length === 0) continue;
		let title;
		let bodyLines = lines;
		const first = lines[0];
		const boldHeadingMatch = first.match(/^(?:[-*•]\s*)?\*\*([^*]{2,90})\*\*\s*:?$/);
		const mdHeadingMatch = first.match(/^#{1,4}\s+(.{2,90})$/);
		if (boldHeadingMatch) {
			title = boldHeadingMatch[1].trim();
			bodyLines = lines.slice(1);
		} else if (mdHeadingMatch) {
			title = mdHeadingMatch[1].replace(/\*\*/g, "").trim();
			bodyLines = lines.slice(1);
		}
		const cleanedBody = bodyLines.map((line) => line.replace(/^(?:[-*•]\s+)/, "• ").replace(/\*\*(.+?)\*\*/g, "$1").replace(/__(.+?)__/g, "$1")).join("\n").trim();
		if (title || cleanedBody) result.push({
			...title ? { title } : {},
			body: cleanedBody
		});
	}
	return result;
}
/**
* Extracts a concise, meaningful subject/topic from the user's prompt so the
* Thinking card can show *what* the AI is thinking about right from t = 0.
*/
function deriveInitialThinkingTopic(userPrompt) {
	const withoutFiles = String(userPrompt || "").replace(/⟦FILE:([^\n⟦]+)⟧[\s\S]*?⟦\/FILE⟧/g, " $1 ").replace(/```[\s\S]*?```/g, " ").replace(/https?:\/\/\S+/g, " ").replace(/[*_`>#\[\]()]/g, " ").replace(/\s+/g, " ").trim();
	if (!withoutFiles) return "আপনার প্রশ্ন";
	const strippedLead = withoutFiles.replace(/^(?:please|pls|can you|could you|help me(?: to)?|write|explain|create|make|build|tell me(?: about)?|what is|how to|দয়া করে|দয়া করে|প্লিজ|আমাকে|আমার জন্য|বলো তো|একটা|একটি)\s+/i, "").trim();
	const candidate = strippedLead.length >= 3 ? strippedLead : withoutFiles;
	const clean = (candidate.split(/(?<=[.!?।])\s+|\r?\n/)[0]?.trim() || candidate).replace(/[,:;.\-]+$/, "").trim();
	if (!clean) return "আপনার প্রশ্ন";
	if (clean.length > 44) return `${clean.slice(0, 41).trimEnd()}…`;
	return clean;
}
/**
* Dynamically analyzes the user's message content and context to derive a
* topic-specific horizontal thinking status and optional multi-step breakdown
* for complex requests—with zero artificial delay on the actual response.
*/
function analyzeDynamicPromptThinking(userPrompt, thinkingText = "", statusSteps = []) {
	const rawPrompt = String(userPrompt || "").trim();
	const hasFileBlocks = /⟦FILE:([^\n⟦]+)⟧/.test(rawPrompt);
	const fileNames = [];
	rawPrompt.replace(/⟦FILE:([^\n⟦]+)⟧/g, (_m, name) => {
		const cleanName = String(name || "").trim();
		if (cleanName && !fileNames.includes(cleanName)) fileNames.push(cleanName);
		return "";
	});
	const topic = deriveInitialThinkingTopic(rawPrompt);
	const preferBengali = /[\u0980-\u09FF]/.test(`${rawPrompt} ${thinkingText}`);
	const cleanText = rawPrompt.replace(/⟦FILE:([^\n⟦]+)⟧[\s\S]*?⟦\/FILE⟧/g, " ").replace(/\s+/g, " ").trim();
	const wordCount = cleanText.split(/\s+/).filter(Boolean).length;
	const isGreeting = !hasFileBlocks && wordCount <= 6 && /^(?:hi|hello|hey|yo|sup|thanks|thank you|ok|okay|হ্যালো|হাই|সালাম|আসসালামু আলাইকুম|নমস্কার|ধন্যবাদ|কেমন আছো|কেমন আছেন|কি খবর|কী খবর|শুভ সকাল|শুভ রাত্রি)[?!.\s]*$/i.test(cleanText);
	const isBugFix = /\b(?:bug|fix|error|issue|crash|broken|exception|fail|failing|debug|solve)\b|বাগ|ফিক্স|ত্রুটি|সমস্যা|এরর|সমাধান|কাজ করছে না|কাজ করতেছে না|ভেঙে/i.test(cleanText);
	const isWebsiteOrUi = /\b(?:website|webpage|landing\s*page|dashboard|ui|ux|design|layout|html|css|tailwind|component|theme|card|modal)\b|ওয়েবসাইট|ওয়েবসাইট|ডিজাইন|ইউআই|লেআউট|ড্যাশবোর্ড|পেজ|থিম|কার্ড/i.test(cleanText);
	const isCoding = /\b(?:code|function|api|script|typescript|javascript|react|python|node|database|sql|json|algorithm|class|hook|apk|android|kotlin)\b|কোড|ফাংশন|এপিআই|স্ক্রিপ্ট|ডাটাবেস|অ্যাপ|প্রোগ্রাম|অ্যালগরিদম/i.test(cleanText);
	const isStoryOrWriting = /\b(?:story|poem|essay|article|blog|write|letter|script|novel|paragraph|content)\b|গল্প|কবিতা|রচনা|প্রবন্ধ|নিবন্ধ|লেখো|লিখে|চিঠি|কনটেন্ট|অনুচ্ছেদ/i.test(cleanText);
	let category = "general";
	if (isGreeting) category = "greeting";
	else if (isBugFix) category = "bugfix";
	else if (isWebsiteOrUi) category = "website";
	else if (isCoding) category = "coding";
	else if (isStoryOrWriting) category = "story";
	else if (/[?？]|কেন|কীভাবে|কিভাবে|কী|কি|কোথায়|কখন|how|what|why|when|where|explain/i.test(cleanText)) category = "question";
	const isComplex = !isGreeting && (hasFileBlocks || wordCount > 14 || cleanText.length > 75 || category === "bugfix" || category === "website" || category === "coding" || thinkingText.trim().length > 0 || statusSteps.length > 0);
	const displayTopic = topic && topic !== "আপনার প্রশ্ন" ? topic : fileNames[0] ? fileNames[0] : cleanText.slice(0, 38) || (preferBengali ? "আপনার মেসেজ" : "your message");
	let activeStatusText = "";
	let completedStatusText = "";
	if (preferBengali) switch (category) {
		case "greeting":
			activeStatusText = `“${displayTopic}” — উত্তর প্রস্তুত করছি`;
			completedStatusText = `“${displayTopic}” — তাৎক্ষণিক উত্তর দেওয়া হয়েছে`;
			break;
		case "bugfix":
			activeStatusText = `“${displayTopic}” এর সমস্যা ও সমাধান বিশ্লেষণ করছি`;
			completedStatusText = `“${displayTopic}” এর সমস্যা বিশ্লেষণ ও সমাধান সম্পন্ন`;
			break;
		case "website":
			activeStatusText = `“${displayTopic}” এর ইউআই ও লেআউট কাঠামো সাজাচ্ছি`;
			completedStatusText = `“${displayTopic}” এর ইউআই ডিজাইন ও লেআউট বিশ্লেষণ সম্পন্ন`;
			break;
		case "coding":
			activeStatusText = `“${displayTopic}” এর কোড ও লজিক বিশ্লেষণ করছি`;
			completedStatusText = `“${displayTopic}” এর কোড আর্কিটেকচার ও লজিক সম্পন্ন`;
			break;
		case "story":
			activeStatusText = `“${displayTopic}” নিয়ে মূল ভাবনা ও লেখার কাঠামো সাজাচ্ছি`;
			completedStatusText = `“${displayTopic}” নিয়ে লেখার কাঠামো ও উপস্থাপনা সম্পন্ন`;
			break;
		case "question":
			activeStatusText = `“${displayTopic}” বিষয়ে তথ্য যাচাই ও বিশ্লেষণ করছি`;
			completedStatusText = `“${displayTopic}” বিষয়ে বিশ্লেষণ ও উত্তর প্রস্তুত সম্পন্ন`;
			break;
		default:
			activeStatusText = `“${displayTopic}” নিয়ে বিশ্লেষণ করছি`;
			completedStatusText = `“${displayTopic}” নিয়ে বিশ্লেষণ সম্পন্ন`;
	}
	else switch (category) {
		case "greeting":
			activeStatusText = `Preparing response for “${displayTopic}”`;
			completedStatusText = `Responded to “${displayTopic}”`;
			break;
		case "bugfix":
			activeStatusText = `Diagnosing root cause & fix for “${displayTopic}”`;
			completedStatusText = `Diagnosed & resolved “${displayTopic}”`;
			break;
		case "website":
			activeStatusText = `Designing UI layout & structure for “${displayTopic}”`;
			completedStatusText = `Completed UI design & layout for “${displayTopic}”`;
			break;
		case "coding":
			activeStatusText = `Analyzing code architecture & logic for “${displayTopic}”`;
			completedStatusText = `Completed code architecture & logic for “${displayTopic}”`;
			break;
		case "story":
			activeStatusText = `Structuring narrative & flow for “${displayTopic}”`;
			completedStatusText = `Completed narrative structure for “${displayTopic}”`;
			break;
		default:
			activeStatusText = `Analyzing “${displayTopic}”`;
			completedStatusText = `Analyzed “${displayTopic}”`;
	}
	const contextSteps = [...extractDynamicThinkingSteps(thinkingText, statusSteps)];
	if (isComplex && contextSteps.length === 0) {
		if (hasFileBlocks && fileNames.length > 0) contextSteps.push(preferBengali ? `সংযুক্ত ফাইল (${fileNames.slice(0, 2).join(", ")}) ও কনটেক্সট যাচাই` : `Inspecting attached files (${fileNames.slice(0, 2).join(", ")})`);
		if (category === "bugfix") contextSteps.push(preferBengali ? `“${displayTopic}” এর মূল কারণ ও কোড ফ্লো পরীক্ষা` : `Tracing root cause and flow for “${displayTopic}”`, preferBengali ? `সংশোধিত লজিক ও নির্ভুল সমাধান যাচাই` : `Verifying corrected implementation for “${displayTopic}”`);
		else if (category === "website") contextSteps.push(preferBengali ? `“${displayTopic}” এর কালার, রেসপনসিভ লেআউট ও কম্পোনেন্ট বিন্যাস` : `Structuring responsive layout & components for “${displayTopic}”`, preferBengali ? `ইন্টারঅ্যাক্টিভ স্টাইল ও প্রোডাকশন কোড প্রস্তুতকরণ` : `Building interactive styles and clean markup for “${displayTopic}”`);
		else if (category === "coding") contextSteps.push(preferBengali ? `“${displayTopic}” এর রিকোয়ারমেন্ট ও ডাটা স্ট্রাকচার বিশ্লেষণ` : `Analyzing requirements and data flow for “${displayTopic}”`, preferBengali ? `সম্পূর্ণ কার্যকর কোড ও এজ-কেস যাচাই` : `Synthesizing complete code and edge-case handling`);
		else contextSteps.push(preferBengali ? `“${displayTopic}” এর মূল প্রসঙ্গ ও প্রয়োজনীয় তথ্য বিশ্লেষণ` : `Analyzing context and key details for “${displayTopic}”`, preferBengali ? `সুস্পষ্ট ও পূর্ণাঙ্গ উত্তর বিন্যাস` : `Structuring clear and complete response`);
	}
	return {
		topic: displayTopic,
		category,
		isComplex,
		preferBengali,
		activeStatusText,
		completedStatusText,
		contextSteps: contextSteps.slice(0, 4)
	};
}
/**
* Extracts live dynamic steps from real streamed thinking text and server status events.
*/
function extractDynamicThinkingSteps(thinkingText, statusSteps = []) {
	const steps = [];
	const seen = /* @__PURE__ */ new Set();
	const pushUnique = (rawLine) => {
		const cleaned = String(rawLine || "").replace(/^(?:[-*•#>]+|[১-৯\d]+[.)।:-]?|step\s*[১-৯\d]+[:.-]?|ধাপ\s*[১-৯\d]+[:.-]?)\s*/i, "").replace(/\*\*(.+?)\*\*/g, "$1").replace(/__(.+?)__/g, "$1").replace(/`([^`]+)`/g, "$1").replace(/\s+/g, " ").trim();
		if (cleaned.length < 4) return;
		const key = cleaned.toLowerCase();
		if (seen.has(key)) return;
		seen.add(key);
		steps.push(cleaned.length > 105 ? `${cleaned.slice(0, 102).trimEnd()}…` : cleaned);
	};
	if (Array.isArray(statusSteps)) for (const st of statusSteps) pushUnique(st);
	const raw = String(thinkingText || "").trim();
	if (raw) {
		const paragraphs = formatThinkingParagraphs(raw);
		for (const p of paragraphs) {
			if (p.title) pushUnique(p.title);
			else if (p.body) pushUnique(p.body.split(/\r?\n/)[0] || "");
			if (steps.length >= 4) break;
		}
	}
	return steps.slice(0, 4);
}
//#endregion
export { formatThinkingParagraphs as a, extractSseEventsFromLine as i, buildGeminiThinkingConfig as n, supportsNativeThinking as o, deriveInitialThinkingTopic as r, analyzeDynamicPromptThinking as t };
