/**
 * Optional webhook fan-out.
 *
 * Meta delivers a WhatsApp number's webhook events to exactly one callback URL per app. When another system
 * (e.g. RailTask) shares this number, every verified event is re-posted to it byte-for-byte together with Meta's
 * original X-Hub-Signature-256 header, so the receiver can verify it with the same App Secret.
 *
 * Fire-and-forget: a slow or failing receiver never delays or breaks this backend's own processing.
 */
export type FetchLike = (url: string, init: { method: string; headers: Record<string, string>; body: Buffer; signal: AbortSignal }) => Promise<{ status: number }>;

export function parseForwardUrls(raw: string | undefined): string[] {
  return (raw || "")
    .split(",")
    .map((u) => u.trim())
    .filter((u) => /^https:\/\/[^\s]+$/i.test(u));
}

export async function forwardWebhook(
  urls: string[],
  rawBody: Buffer,
  signatureHeader: string | undefined,
  fetchImpl: FetchLike = fetch as unknown as FetchLike,
  timeoutMs = 8000
): Promise<Array<{ url: string; status: number | string }>> {
  if (!urls.length || !signatureHeader) return [];
  return Promise.all(
    urls.map(async (url) => {
      const ctrl = new AbortController();
      const timer = setTimeout(() => ctrl.abort(), timeoutMs);
      try {
        const r = await fetchImpl(url, {
          method: "POST",
          headers: { "content-type": "application/json", "x-hub-signature-256": signatureHeader },
          body: rawBody,
          signal: ctrl.signal,
        });
        if (r.status >= 300) console.warn(`[webhook-forward] ${url} answered ${r.status}`);
        return { url, status: r.status };
      } catch (err) {
        console.warn(`[webhook-forward] ${url} failed:`, err instanceof Error ? err.message : err);
        return { url, status: "error" };
      } finally {
        clearTimeout(timer);
      }
    })
  );
}
