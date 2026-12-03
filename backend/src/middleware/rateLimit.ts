import { NextFunction, Request, Response } from "express";

export interface RateLimitOptions {
  windowMs: number;
  maxRequests: number;
  bucketName: string;
}

export function createSlidingWindowRateLimiter(options: RateLimitOptions) {
  const hits = new Map<string, number[]>();

  return (req: Request, res: Response, next: NextFunction): void => {
    const now = Date.now();
    const cutoff = now - options.windowMs;
    const clientIp =
      (req.ip || req.socket.remoteAddress || "unknown").toString();
    const key = `${options.bucketName}:${clientIp}`;

    const timestamps = (hits.get(key) || []).filter((ts) => ts > cutoff);
    if (timestamps.length >= options.maxRequests) {
      const retryAfterSec = Math.max(
        1,
        Math.ceil((timestamps[0] + options.windowMs - now) / 1000)
      );
      res.setHeader("Retry-After", String(retryAfterSec));
      res.status(429).json({
        error: "Rate limit exceeded. Please retry shortly.",
        retryAfterSeconds: retryAfterSec,
      });
      return;
    }

    timestamps.push(now);
    hits.set(key, timestamps);

    // Opportunistic map cleanup to prevent unbounded memory growth
    if (hits.size > 2000) {
      for (const [entryKey, entryTimes] of hits.entries()) {
        if (entryTimes.length === 0 || entryTimes[entryTimes.length - 1] <= cutoff) {
          hits.delete(entryKey);
        }
      }
    }

    next();
  };
}
