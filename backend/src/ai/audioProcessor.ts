import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);

export const MAX_ADMIN_AUDIO_BYTES = 10 * 1024 * 1024; // 10 MB
export const MAX_WHATSAPP_AUDIO_BYTES = 16 * 1024 * 1024; // 16 MB (Meta WhatsApp audio limit)

const ALLOWED_AUDIO_MIME_PREFIXES = [
  "audio/ogg",
  "audio/opus",
  "audio/mpeg",
  "audio/mp3",
  "audio/mp4",
  "audio/m4a",
  "audio/x-m4a",
  "audio/aac",
  "audio/amr",
  "audio/wav",
  "audio/x-wav",
  "audio/wave",
  "audio/webm",
  "audio/3gpp",
  "audio/flac",
];

export interface ProcessedAudio {
  wavBuffer: Buffer;
  originalMimeType: string;
  byteSize: number;
  transcoded: boolean;
}

export function normalizeAudioMimeType(mimeType?: string): string {
  if (!mimeType) return "";
  return mimeType.split(";")[0].trim().toLowerCase();
}

export function validateAudioPayload(
  buffer: Buffer,
  mimeType: string,
  maxBytes: number = MAX_ADMIN_AUDIO_BYTES
): void {
  if (!buffer || buffer.length === 0) {
    throw new Error("Audio payload is empty.");
  }
  if (buffer.length > maxBytes) {
    throw new Error(
      `Audio file exceeds maximum allowed size (${Math.round(maxBytes / (1024 * 1024))} MB).`
    );
  }
  const normalized = normalizeAudioMimeType(mimeType);
  if (
    normalized &&
    normalized !== "application/octet-stream" &&
    !ALLOWED_AUDIO_MIME_PREFIXES.some((prefix) => normalized.startsWith(prefix))
  ) {
    throw new Error(`Unsupported audio MIME type: ${normalized}`);
  }
}

function extensionFromMime(mimeType: string): string {
  const norm = normalizeAudioMimeType(mimeType);
  if (norm.includes("ogg") || norm.includes("opus")) return ".ogg";
  if (norm.includes("mpeg") || norm.includes("mp3")) return ".mp3";
  if (norm.includes("mp4") || norm.includes("m4a")) return ".m4a";
  if (norm.includes("aac")) return ".aac";
  if (norm.includes("amr")) return ".amr";
  if (norm.includes("webm")) return ".webm";
  if (norm.includes("3gpp")) return ".3gp";
  if (norm.includes("flac")) return ".flac";
  if (norm.includes("wav")) return ".wav";
  return ".bin";
}

function isAlready16kMonoWav(buffer: Buffer): boolean {
  if (buffer.length < 44) return false;
  const riff = buffer.subarray(0, 4).toString("ascii");
  const wave = buffer.subarray(8, 12).toString("ascii");
  if (riff !== "RIFF" || wave !== "WAVE") return false;
  const audioFormat = buffer.readUInt16LE(20);
  const channels = buffer.readUInt16LE(22);
  const sampleRate = buffer.readUInt32LE(24);
  return audioFormat === 1 && channels === 1 && sampleRate === 16000;
}

export interface TranscodeRunner {
  toLinear16Wav(inputBuffer: Buffer, mimeType: string): Promise<ProcessedAudio>;
}

export class FfmpegAudioProcessor implements TranscodeRunner {
  async toLinear16Wav(
    inputBuffer: Buffer,
    mimeType: string,
    maxBytes: number = MAX_ADMIN_AUDIO_BYTES
  ): Promise<ProcessedAudio> {
    validateAudioPayload(inputBuffer, mimeType, maxBytes);
    const normalized = normalizeAudioMimeType(mimeType) || "audio/mp4";

    if (isAlready16kMonoWav(inputBuffer)) {
      return {
        wavBuffer: inputBuffer,
        originalMimeType: normalized,
        byteSize: inputBuffer.length,
        transcoded: false,
      };
    }

    const token = crypto.randomUUID().replace(/-/g, "");
    const inputPath = path.join(os.tmpdir(), `fs_in_${token}${extensionFromMime(normalized)}`);
    const outputPath = path.join(os.tmpdir(), `fs_out_${token}.wav`);

    try {
      await fs.writeFile(inputPath, inputBuffer);
      await execFileAsync(
        "ffmpeg",
        [
          "-y",
          "-i",
          inputPath,
          "-ac",
          "1",
          "-ar",
          "16000",
          "-f",
          "wav",
          "-acodec",
          "pcm_s16le",
          outputPath,
        ],
        { timeout: 25_000 }
      );
      const wavBuffer = await fs.readFile(outputPath);
      if (wavBuffer.length === 0) {
        throw new Error("ffmpeg produced an empty WAV output.");
      }
      return {
        wavBuffer,
        originalMimeType: normalized,
        byteSize: inputBuffer.length,
        transcoded: true,
      };
    } finally {
      await Promise.allSettled([
        fs.unlink(inputPath).catch(() => undefined),
        fs.unlink(outputPath).catch(() => undefined),
      ]);
    }
  }
}
