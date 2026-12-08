import { CommandVerb, ParsedCommand } from "../types";

const TASK_CODE_REGEX = /\b(FS-\d{4}-\d{5})\b/i;
const BUTTON_PAYLOAD_REGEX =
  /^CMD:(ACCEPT|DECLINE|START|DONE|BLOCKED|HELP):([A-Z0-9][A-Z0-9_-]{2,39})(?::(.*))?$/i;
const VALID_VERBS = new Set<CommandVerb>([
  "ACCEPT",
  "DECLINE",
  "START",
  "DONE",
  "BLOCKED",
  "HELP",
]);

/**
 * Normalizes WhatsApp sender IDs (digits or +digits) into E.164 (+<digits>).
 * Returns null if sender string does not look like a valid phone number.
 */
export function normalizePhoneToE164(raw?: string | null): string | null {
  if (!raw) return null;
  const cleaned = raw.trim().replace(/[\s\-()]/g, "");
  if (!cleaned) return null;
  const withPlus = cleaned.startsWith("+") ? cleaned : `+${cleaned}`;
  if (/^\+[1-9][0-9]{6,14}$/.test(withPlus)) {
    return withPlus;
  }
  return null;
}

/**
 * Parses either a Meta quick-reply button payload (e.g., CMD:ACCEPT:FS-2026-00001 or "YES" / "NO" / "IN PROGRESS")
 * or freeform employee WhatsApp text (e.g., "DONE FS-2026-00001 Uploaded report").
 */
export function parseWhatsAppCommand(
  input: string,
  source: "BUTTON" | "TEXT" | "AUDIO" | "AI_INTENT" = "TEXT",
  fallbackTaskCode?: string | null
): ParsedCommand {
  const rawText = input.trim();
  if (!rawText) {
    return { verb: null, taskCode: fallbackTaskCode || null, remarks: "", rawText, source };
  }

  const buttonMatch = rawText.match(BUTTON_PAYLOAD_REGEX);
  if (buttonMatch) {
    return {
      verb: buttonMatch[1].toUpperCase() as CommandVerb,
      taskCode: buttonMatch[2].toUpperCase(),
      remarks: (buttonMatch[3] || "").trim(),
      rawText,
      source: "BUTTON",
    };
  }

  // Handle plain quick-reply button labels (YES, NO, IN PROGRESS, DONE)
  if (source === "BUTTON") {
    const upperBtn = rawText.toUpperCase().replace(/[_-]+/g, " ").trim();
    const codeMatch = rawText.match(TASK_CODE_REGEX);
    const taskCode = codeMatch ? codeMatch[1].toUpperCase() : fallbackTaskCode || null;

    if (upperBtn === "YES" || upperBtn === "ACCEPT") {
      return { verb: "ACCEPT", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
    if (upperBtn === "NO" || upperBtn === "DECLINE") {
      return { verb: "DECLINE", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
    if (upperBtn === "IN PROGRESS" || upperBtn === "START" || upperBtn === "START WORK") {
      return { verb: "START", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
    if (upperBtn === "DONE" || upperBtn === "MARK DONE" || upperBtn === "COMPLETE") {
      return { verb: "DONE", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
    if (upperBtn === "BLOCKED" || upperBtn === "REPORT BLOCKED") {
      return { verb: "BLOCKED", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
    if (upperBtn === "HELP" || upperBtn === "ASK HELP") {
      return { verb: "HELP", taskCode, remarks: "", rawText, source: "BUTTON" };
    }
  }

  const tokens = rawText.split(/\s+/);
  const firstUpper = tokens[0].toUpperCase().replace(/[:.,!]+$/, "");
  const verb: CommandVerb | null = VALID_VERBS.has(firstUpper as CommandVerb)
    ? (firstUpper as CommandVerb)
    : null;

  const codeMatch = rawText.match(TASK_CODE_REGEX);
  const normalizedFallback =
    fallbackTaskCode && /^[A-Z0-9][A-Z0-9_-]{2,39}$/i.test(fallbackTaskCode.trim())
      ? fallbackTaskCode.trim().toUpperCase()
      : null;
  const taskCode = codeMatch
    ? codeMatch[1].toUpperCase()
    : verb && normalizedFallback
      ? normalizedFallback
      : null;

  let remarks = "";
  if (verb && taskCode) {
    const afterVerb = rawText.slice(tokens[0].length).trim();
    const idx = afterVerb.toUpperCase().indexOf(taskCode);
    if (idx >= 0) {
      const before = afterVerb.slice(0, idx).trim();
      const after = afterVerb.slice(idx + taskCode.length).trim();
      remarks = [before, after].filter(Boolean).join(" ").trim();
    } else {
      remarks = afterVerb;
    }
  } else if (verb) {
    remarks = rawText.slice(tokens[0].length).trim();
  } else {
    remarks = rawText;
  }

  return {
    verb,
    taskCode,
    remarks,
    rawText,
    source,
  };
}

export function isValidTaskCode(code: string): boolean {
  return /^FS-\d{4}-\d{5}$/.test(code);
}
