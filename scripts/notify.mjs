// Posílá push oznámení (Firebase Cloud Messaging) o nových zprávách, úkolech,
// oznámeních a schůzích. Spouští ho GitHub Actions každých ~5 minut.
import admin from "firebase-admin";

const sa = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT);
admin.initializeApp({ credential: admin.credential.cert(sa) });
const db = admin.firestore();
const startedAt = Date.now();

// ── stav z minulého běhu ──
const stateRef = db.doc("meta/pushState");
const state = (await stateRef.get()).data() || {};
if (!state.lastCheck) {
  // první spuštění: jen si zapamatujeme čas, aby nepřišla stará data
  await stateRef.set({ lastCheck: startedAt, sent: [] });
  console.log("První běh – nastaven základ, nic se neposílá.");
  process.exit(0);
}
const since = state.lastCheck - 120000; // 2 min překryv kvůli rozdílu hodin
const sent = new Set(state.sent || []);

// ── uživatelé a tokeny zařízení ──
const users = {};
(await db.collection("users").get()).forEach((d) => (users[d.id] = d.data()));
const tokensByUser = {};
(await db.collection("fcmTokens").get()).forEach((d) => {
  const u = d.data().user;
  if (u) (tokensByUser[u] = tokensByUser[u] || []).push(d.id);
});
const activeLogins = Object.keys(users).filter((l) => users[l].active !== false);
const first = (n) => (n || "").split(" ")[0].toLowerCase();

const out = new Map(); // klíč uživatel|tag -> oznámení (poslední vyhrává)
const newIds = [];
function add(user, title, body, tag, id) {
  newIds.push(id);
  const k = user + "|" + tag;
  const prev = out.get(k);
  out.set(k, { user, title, body: prev ? body + " (+ další nové)" : body, tag });
}

// ── úkoly ──
for (const d of (await db.collection("tasks").where("createdAt", ">", since).get()).docs) {
  const id = "task-" + d.id;
  if (sent.has(id)) continue;
  const t = d.data();
  const w = (t.who || "").toLowerCase();
  const rec = activeLogins.filter(
    (l) => users[l].role !== "admin" && (w === "všichni" || w.includes(first(users[l].name)))
  );
  if (!rec.length) newIds.push(id);
  rec.forEach((l) => add(l, "📋 Nový úkol", t.name, id, id));
}
// ── oznámení ──
for (const d of (await db.collection("announcements").where("createdAt", ">", since).get()).docs) {
  const id = "ann-" + d.id;
  if (sent.has(id)) continue;
  const a = d.data();
  activeLogins.filter((l) => users[l].name !== a.author).forEach((l) => add(l, "📢 Nové oznámení", a.title, id, id));
}
// ── schůze ──
for (const d of (await db.collection("meetings").where("createdAt", ">", since).get()).docs) {
  const id = "meet-" + d.id;
  if (sent.has(id)) continue;
  const m = d.data();
  const when = m.date + (m.time ? " " + m.time : "");
  activeLogins.filter((l) => users[l].role !== "admin").forEach((l) => add(l, "🤝 Nová schůze", `${m.title} (${when})`, id, id));
}
// ── zprávy (dokument "a-b" obsahuje pole msgs) ──
for (const d of (await db.collection("messages").get()).docs) {
  const parts = d.id.split("-");
  for (const m of d.data().msgs || []) {
    if (!m.ts || m.ts <= since) continue;
    const id = `msg-${d.id}-${m.ts}`;
    if (sent.has(id)) continue;
    const to = parts.find((p) => p !== m.from);
    if (!to || !users[to] || users[to].active === false) { newIds.push(id); continue; }
    const from = users[m.from] ? users[m.from].name.split(" ")[0] : "Zpráva";
    add(to, "💬 " + from, m.text, "msg-" + d.id, id);
  }
}

// ── odeslání ──
let ok = 0, bad = 0;
for (const n of out.values()) {
  const tokens = tokensByUser[n.user] || [];
  if (!tokens.length) continue;
  const res = await admin.messaging().sendEachForMulticast({
    tokens,
    data: { title: n.title, body: String(n.body).slice(0, 200), tag: n.tag },
    webpush: { headers: { Urgency: "high", TTL: "86400" } },
  });
  ok += res.successCount; bad += res.failureCount;
  // neplatné tokeny (odinstalovaná aplikace apod.) smažeme
  for (let i = 0; i < res.responses.length; i++) {
    const r = res.responses[i];
    if (!r.success && /not-registered|invalid-argument|invalid-registration/.test(r.error?.code || "")) {
      await db.collection("fcmTokens").doc(tokens[i]).delete();
    }
  }
}
console.log(`Odesláno: ${ok}, selhalo: ${bad}, nových položek: ${newIds.length}`);

await stateRef.set({ lastCheck: startedAt, sent: [...(state.sent || []), ...newIds].slice(-300) });
