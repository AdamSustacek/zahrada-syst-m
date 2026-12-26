// Push oznámení přes Firebase Cloud Functions – odešlou se hned, jak v databázi
// vznikne nový úkol, oznámení, schůze nebo zpráva.
const { setGlobalOptions, logger } = require("firebase-functions/v2");
const { onDocumentCreated, onDocumentWritten } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
// Region zapisuje deploy.sh podle toho, kde leží databáze
const { region } = require("./region.json");

initializeApp();
const db = getFirestore();
setGlobalOptions({ region, maxInstances: 2 });

const first = (n) => (n || "").split(" ")[0].toLowerCase();

async function getUsers() {
  const users = {};
  (await db.collection("users").get()).forEach((d) => (users[d.id] = d.data()));
  return users;
}
const activeLogins = (users) => Object.keys(users).filter((l) => users[l].active !== false);

// Odešle oznámení na všechna zařízení vybraných uživatelů
async function send(logins, title, body, tag) {
  for (const login of logins) {
    const snap = await db.collection("fcmTokens").where("user", "==", login).get();
    const tokens = snap.docs.map((d) => d.id);
    if (!tokens.length) continue;
    const res = await getMessaging().sendEachForMulticast({
      tokens,
      data: { title, body: String(body || "").slice(0, 200), tag },
      webpush: { headers: { Urgency: "high", TTL: "86400" } },
    });
    logger.info(`${login}: odesláno ${res.successCount}, selhalo ${res.failureCount}`);
    // neplatné tokeny smažeme
    for (let i = 0; i < res.responses.length; i++) {
      const r = res.responses[i];
      if (!r.success && /not-registered|invalid-registration/.test(r.error?.code || "")) {
        await db.collection("fcmTokens").doc(tokens[i]).delete();
      }
    }
  }
}

exports.novyUkol = onDocumentCreated("tasks/{id}", async (event) => {
  const t = event.data.data();
  if (!t.createdAt) return;
  const users = await getUsers();
  const who = (t.who || "").toLowerCase();
  const to = activeLogins(users).filter(
    (l) => users[l].role !== "admin" && (who === "všichni" || who.includes(first(users[l].name)))
  );
  await send(to, "📋 Nový úkol", t.name, "task-" + event.params.id);
});

exports.noveOznameni = onDocumentCreated("announcements/{id}", async (event) => {
  const a = event.data.data();
  const users = await getUsers();
  const to = activeLogins(users).filter((l) => users[l].name !== a.author);
  await send(to, "📢 Nové oznámení", a.title, "ann-" + event.params.id);
});

exports.novaSchuze = onDocumentCreated("meetings/{id}", async (event) => {
  const m = event.data.data();
  const users = await getUsers();
  const to = activeLogins(users).filter((l) => users[l].role !== "admin");
  const when = m.date + (m.time ? " " + m.time : "");
  await send(to, "🤝 Nová schůze", `${m.title} (${when})`, "meet-" + event.params.id);
});

// Dokument konverzace "a-b" obsahuje pole msgs – posílají se jen nově přidané
exports.novaZprava = onDocumentWritten("messages/{id}", async (event) => {
  const before = event.data.before.data()?.msgs || [];
  const after = event.data.after.data()?.msgs || [];
  const known = new Set(before.map((m) => m.ts + "|" + m.from));
  const added = after.filter((m) => m.ts && !known.has(m.ts + "|" + m.from));
  if (!added.length) return;
  const users = await getUsers();
  const parts = event.params.id.split("-");
  for (const m of added) {
    const to = parts.find((p) => p !== m.from);
    if (!to || !users[to] || users[to].active === false) continue;
    const from = users[m.from] ? users[m.from].name.split(" ")[0] : "Zpráva";
    await send([to], "💬 " + from, m.text, "msg-" + event.params.id);
  }
});
