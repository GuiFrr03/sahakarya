import type { Config, Context } from "@netlify/functions";
import {
  store, deviceKey, safeEqual, validId, sleep, weakSecrets,
  type Command, type Device, type DeviceStatus, type PhoneResult,
} from "../../lib/shared.mts";

const MAX_WAIT_MS = 6_000; // stays well inside Netlify's 10 s function limit
const CHECK_EVERY_MS = 300;
const CMD_TTL_MS = 90_000; // a sleeping device checks every 60 s, so commands wait up to 90 s, then expire

// Endpoints used by the Sahakarya Android app. Every call sends:
//   x-device-id: <id>   x-device-key: <per-device key from the dashboard>
//   GET  /api/device/ping    -> check pairing (used by "Test connection")
//   GET  /api/device/poll    -> next command for this device (204 if none)
//   POST /api/device/result  -> result of a command
export default async (req: Request, context: Context) => {
  const id = req.headers.get("x-device-id") ?? "";
  if (weakSecrets().length || !validId(id) || !safeEqual(req.headers.get("x-device-key"), deviceKey(id))) {
    return new Response("unauthorized", { status: 401 });
  }
  const s = store();
  const device = (await s.get(`devices/${id}`, { type: "json" })) as Device | null;
  if (!device) return new Response("device removed", { status: 403 }); // revoked from dashboard

  const action = context.params.action;

  if (action === "ping") return Response.json({ ok: true, id, name: device.name, time: Date.now() });

  if (action === "poll" && req.method === "GET") {
    const q = new URL(req.url).searchParams;
    const num = (k: string) => (q.get(k) ? Number(q.get(k)) : undefined);
    const status: DeviceStatus = {
      lastSeen: Date.now(),
      model: q.get("model") ?? undefined,
      android: q.get("android") ?? undefined,
      battery: num("battery"),
      charging: q.get("charging") === "1",
      screenW: num("w"),
      screenH: num("h"),
      shotW: num("sw"),
      shotH: num("sh"),
      idleMs: num("idle"),
      app: q.get("app") ?? undefined,
      appVersion: q.get("v") ?? undefined,
    };
    await s.setJSON(`status/${id}`, status);

    // Long-poll: if the app asks (?wait=ms, while Claude is active), hold the request open and
    // answer the moment a command arrives, instead of making the app ask again and again.
    const waitMs = Math.min(Math.max(num("wait") ?? 0, 0), MAX_WAIT_MS);
    const until = Date.now() + waitMs;
    do {
      // Oldest command first; keys are time-prefixed so list order = queue order.
      const { blobs } = await s.list({ prefix: `q/${id}/` });
      const keys = blobs.map((b) => b.key).sort();
      for (const key of keys) {
        const cmd = (await s.get(key, { type: "json" })) as Command | null;
        await s.delete(key); // hand each command out only once
        if (cmd && Date.now() - cmd.at < CMD_TTL_MS) return Response.json(cmd);
      }
      if (Date.now() + CHECK_EVERY_MS >= until) break;
      await sleep(CHECK_EVERY_MS);
    } while (true);
    return new Response(null, { status: 204 });
  }

  if (action === "result" && req.method === "POST") {
    const body = (await req.json()) as PhoneResult;
    if (!body?.id || !/^[a-z0-9-]{6,40}$/.test(body.id)) return new Response("bad id", { status: 400 });
    await s.setJSON(`res/${body.id}`, body);
    if (body.image) await s.setJSON(`shot/${id}`, { image: body.image, at: Date.now() });
    return new Response("ok");
  }

  return new Response("not found", { status: 404 });
};

export const config: Config = { path: "/api/device/:action" };
