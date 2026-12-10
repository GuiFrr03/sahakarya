import type { Config, Context } from "@netlify/functions";
import {
  store, adminOk, deviceKey, weakSecrets, MIN_SECRET_LENGTH, listDevices, validId, sleep, noStore,
  type Device, type LogEntry,
} from "../../lib/shared.mts";

// Dashboard API. Every call needs "Authorization: Bearer <ADMIN_TOKEN>".
//   GET    /api/admin/session        -> check password
//   GET    /api/admin/devices        -> devices with live status
//   POST   /api/admin/devices        -> {id, name} add or rename; returns the device key
//   GET    /api/admin/key/<id>       -> show a device's key again
//   DELETE /api/admin/devices/<id>   -> remove (revoke) a device
//   GET    /api/admin/log            -> recent activity
//   GET    /api/admin/shot/<id>      -> latest screenshot of a device
const json = (data: unknown, status = 200) => Response.json(data, { status, headers: noStore });

export default async (req: Request, context: Context) => {
  const weak = weakSecrets();
  if (weak.length) {
    return json({
      error: `Relay not set up: set ${weak.join(", ")} (each at least ${MIN_SECRET_LENGTH} characters) in your host's environment variables, then redeploy.`,
    }, 503);
  }
  if (!adminOk(req)) {
    await sleep(600); // slows down password guessing
    return json({ error: "Wrong password" }, 401);
  }
  const s = store();
  const { action, id } = context.params;

  if (action === "session") return json({ ok: true });

  if (action === "devices" && req.method === "GET" && !id) return json(await listDevices());

  if (action === "devices" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { id?: string; name?: string };
    const devId = (body.id ?? "").trim().toLowerCase();
    if (!validId(devId)) return json({ error: "ID must be lowercase letters, numbers or dashes (e.g. phone, tablet)" }, 400);
    const name = (body.name ?? "").trim().slice(0, 40) || devId;
    const old = (await s.get(`devices/${devId}`, { type: "json" })) as Device | null;
    const device: Device = { id: devId, name, createdAt: old?.createdAt ?? Date.now() };
    await s.setJSON(`devices/${devId}`, device);
    return json({ ...device, key: deviceKey(devId) });
  }

  if (action === "key" && validId(id)) {
    const d = await s.get(`devices/${id}`, { type: "json" });
    return d ? json({ id, key: deviceKey(id) }) : json({ error: "No such device" }, 404);
  }

  if (action === "devices" && req.method === "DELETE" && validId(id)) {
    await s.delete(`devices/${id}`);
    await s.delete(`status/${id}`);
    await s.delete(`shot/${id}`);
    const { blobs } = await s.list({ prefix: `q/${id}/` });
    for (const b of blobs) await s.delete(b.key);
    return json({ ok: true });
  }

  if (action === "log") {
    const { blobs } = await s.list({ prefix: "log/" });
    const keys = blobs.map((b) => b.key).sort();
    const weekAgo = Date.now() - 7 * 24 * 3600_000;
    const out: LogEntry[] = [];
    for (const key of keys.slice(-60).reverse()) {
      const e = (await s.get(key, { type: "json" })) as LogEntry | null;
      if (e) out.push(e);
    }
    // Housekeeping: drop entries older than a week (a few per call).
    for (const key of keys.slice(0, 20)) {
      const ts = parseInt(key.slice(4, 13), 36);
      if (ts < weekAgo) await s.delete(key);
    }
    return json(out);
  }

  if (action === "shot" && validId(id)) {
    const shot = await s.get(`shot/${id}`, { type: "json" });
    return shot ? json(shot) : json({ error: "No screenshot yet" }, 404);
  }

  return json({ error: "Not found" }, 404);
};

export const config: Config = { path: ["/api/admin/:action", "/api/admin/:action/:id"] };
