// Diagnostika push oznámení: vypíše zařízení registrovaná k účtu
// a pošle na ně zkušební oznámení. Spouští se jen ručně z Actions.
import admin from "firebase-admin";

const sa = JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT);
admin.initializeApp({ credential: admin.credential.cert(sa) });
const db = admin.firestore();

const login = (process.env.TEST_LOGIN || "").trim();
const snap = await db.collection("fcmTokens").where("user", "==", login).get();
console.log(`Účet "${login}": registrovaných zařízení ${snap.size}`);

// Log je veřejný, proto se samotné tokeny nikdy nevypisují
const tokens = [];
snap.docs.forEach((d, i) => {
  tokens.push(d.id);
  const at = new Date(d.data().updatedAt || 0).toLocaleString("cs-CZ", { timeZone: "Europe/Bratislava" });
  console.log(`  zařízení ${i + 1}: naposledy registrováno ${at}`);
});

if (tokens.length) {
  const res = await admin.messaging().sendEachForMulticast({
    tokens,
    data: { title: "🌿 Test oznámení", body: "Pokud toto vidíte, oznámení fungují.", tag: "test-" + Date.now() },
    webpush: { headers: { Urgency: "high", TTL: "600" } },
  });
  res.responses.forEach((r, i) =>
    console.log(`  zařízení ${i + 1}: ${r.success ? "přijato serverem Google" : "chyba " + r.error?.code}`)
  );
}
