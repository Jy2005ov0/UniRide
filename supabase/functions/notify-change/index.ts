// notify-change: tells the other people on a ride, by push message, that the ride changed
// (the driver cancelled it, a passenger left or booked, or a driver accepted a request).
// The app calls it right after each of those. The code is the same for all of them, so no redeploy is needed.
// The push carries no ride details; it only makes the phone fetch the latest data and show the alert.
//
// Needs one secret (Edge Functions -> Secrets): FCM_SERVICE_ACCOUNT = the whole private key file
// from Firebase (Project settings -> Service accounts -> Generate new private key).
// SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are given to every function by Supabase.
import { createClient } from "jsr:@supabase/supabase-js@2";

const admin = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
const account = JSON.parse(Deno.env.get("FCM_SERVICE_ACCOUNT") ?? "{}");

function b64url(data: ArrayBuffer | string): string {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : new Uint8Array(data);
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

// A Google access token for sending pushes, made from the service account key (kept for about an hour).
let google: { token: string; until: number } | null = null;
async function googleToken(): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (google && google.until > now + 60) return google.token;
  const head = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = b64url(JSON.stringify({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const pem = String(account.private_key).replace(/-----[^-]+-----/g, "").replace(/\s/g, "");
  const der = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${head}.${claims}`));
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${head}.${claims}.${b64url(sig)}`,
    }),
  });
  const json = await res.json();
  if (!res.ok) throw new Error("Google login failed: " + JSON.stringify(json));
  google = { token: json.access_token, until: now + (json.expires_in ?? 3600) };
  return google.token;
}

function answer(status: number, body: unknown) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}

Deno.serve(async (req) => {
  if (req.method !== "POST") return answer(405, { error: "POST only" });
  if (!account.client_email) return answer(500, { error: "FCM_SERVICE_ACCOUNT is not set" });

  // Who is asking: must be logged in.
  const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  const { data: { user } } = await admin.auth.getUser(jwt);
  if (!user) return answer(401, { error: "Log in first" });

  const rideId = Number((await req.json().catch(() => ({}))).ride_id);
  if (!Number.isInteger(rideId) || rideId <= 0) return answer(400, { error: "ride_id is missing" });

  // Everyone on the ride: the driver and anyone who booked it (also those who left).
  const { data: ride } = await admin.from("rides").select("driver_id").eq("id", rideId).maybeSingle();
  if (!ride) return answer(404, { error: "No such ride" });
  const { data: bookings } = await admin.from("bookings").select("user_id").eq("ride_id", rideId);
  const people = new Set<string>([ride.driver_id, ...(bookings ?? []).map((b) => b.user_id)]);
  // Only someone on the ride may ask, and they do not need a push themselves.
  if (!people.has(user.id)) return answer(403, { error: "Not your ride" });
  people.delete(user.id);
  if (people.size === 0) return answer(200, { sent: 0 });

  const { data: phones } = await admin.from("push_tokens").select("token").in("user_id", [...people]);
  const token = await googleToken();
  let sent = 0;
  for (const { token: to } of phones ?? []) {
    const res = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: JSON.stringify({
        message: { token: to, data: { type: "ride_changed", ride_id: String(rideId) }, android: { priority: "high" } },
      }),
    });
    if (res.ok) sent++;
    // The app was removed or the address changed: forget it.
    else if (res.status === 404 || res.status === 400) await admin.from("push_tokens").delete().eq("token", to);
    await res.body?.cancel();
  }
  return answer(200, { sent });
});
