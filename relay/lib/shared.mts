import { getStore } from "@netlify/blobs";
import { createHmac, timingSafeEqual } from "node:crypto";

// Blob layout (one writer per key):
//   devices/<id>             {id, name, createdAt}             admin
//   status/<id>              DeviceStatus                      that device
//   q/<id>/<ts>-<cmdId>      Command                           MCP server
//   res/<cmdId>              PhoneResult                       that device
//   shot/<id>                {image, at}                       relay (from results)
//   log/<ts>-<cmdId>         LogEntry                          MCP server
export const store = () => getStore({ name: "sahakarya", consistency: "strong" });

const env = (k: string) => Netlify.env.get(k) ?? "";

/** All three secrets must be set and long enough. Anything weaker and the relay refuses to work
 *  (fails closed), so a forgotten or short secret can never expose someone's phone. */
export const SECRET_NAMES = ["SAHAKARYA_TOKEN", "ADMIN_TOKEN", "DEVICE_SECRET"] as const;
export const MIN_SECRET_LENGTH = 16;
const secret = (k: string) => { const v = env(k); return v.length >= MIN_SECRET_LENGTH ? v : ""; };

/** Names of secrets that are missing or shorter than [MIN_SECRET_LENGTH]. Empty = all good. */
export const weakSecrets = () => SECRET_NAMES.filter((k) => !secret(k));

export function safeEqual(a: string | null | undefined, b: string): boolean {
  if (!a || !b) return false;
  const x = Buffer.from(a), y = Buffer.from(b);
  return x.length === y.length && timingSafeEqual(x, y);
}

/** Token in the AI connector URL. */
export const mcpTokenOk = (t?: string | null) => weakSecrets().length === 0 && safeEqual(t, secret("SAHAKARYA_TOKEN"));

/** Password for the dashboard (sent as "Authorization: Bearer ..."). */
export const adminOk = (req: Request) =>
  weakSecrets().length === 0 &&
  safeEqual((req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, ""), secret("ADMIN_TOKEN"));

/** Each device has its own key, derived from a server secret + the device id.
 *  Returns "" (which never matches) when DEVICE_SECRET is missing or too short. */
export const deviceKey = (id: string) => {
  const s = secret("DEVICE_SECRET");
  return s ? createHmac("sha256", s).update(id).digest("base64url").slice(0, 32) : "";
};

export const validId = (id: unknown): id is string =>
  typeof id === "string" && /^[a-z0-9][a-z0-9-]{0,23}$/.test(id);

export const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

export const noStore = { "cache-control": "no-store" };

export type Device = { id: string; name: string; createdAt: number };

export type DeviceStatus = {
  lastSeen: number;
  model?: string;
  android?: string;
  battery?: number;
  charging?: boolean;
  screenW?: number;
  screenH?: number;
  shotW?: number;
  shotH?: number;
  app?: string;
  appVersion?: string;
  /** 0 while Claude is active; otherwise how often the device checks in (armed-idle). */
  idleMs?: number;
};

export type Command = { cmdId: string; device: string; action: string; args: any; at: number; ai?: string };
export type PhoneResult = { id: string; ok: boolean; text?: string; image?: string; mime?: string };
export type LogEntry = {
  cmdId: string; device: string; action: string; args: string;
  at: number; ok?: boolean; ms?: number; note?: string; ai?: string;
};

export const ONLINE_MS = 20_000;

/** Online = checked in recently enough for its current check interval (armed-idle devices check slowly). */
export const isOnline = (st: DeviceStatus | null) =>
  !!st && Date.now() - st.lastSeen < Math.max(ONLINE_MS, (st.idleMs ?? 0) * 2 + 10_000);

export async function listDevices() {
  const s = store();
  const { blobs } = await s.list({ prefix: "devices/" });
  const out: (Device & { status: DeviceStatus | null; online: boolean })[] = [];
  for (const b of blobs) {
    const d = (await s.get(b.key, { type: "json" })) as Device | null;
    if (!d) continue;
    const st = (await s.get(`status/${d.id}`, { type: "json" })) as DeviceStatus | null;
    out.push({ ...d, status: st, online: isOnline(st) });
  }
  return out.sort((a, b) => a.createdAt - b.createdAt);
}

/** Short, safe summary of tool arguments for the activity log (typed text is masked). */
export function redact(action: string, args: any): string {
  if (!args) return "";
  const a = { ...args };
  delete a.device;
  if (action === "do_steps" && Array.isArray(a.steps)) {
    return `${a.steps.length} steps: ${a.steps.map((st: any) => st?.action ?? "?").join(" → ")}`.slice(0, 160);
  }
  if (action === "play_youtube" && Array.isArray(a.videos)) return `${a.videos.length} video(s)`;
  if (action === "type_text" && typeof a.text === "string") {
    a.text = `${a.text.slice(0, 2)}… (${a.text.length} chars)`;
  }
  const s = JSON.stringify(a);
  return s === "{}" ? "" : s.slice(0, 160);
}
