package cz.zahrada.system;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.core.app.NotificationCompat;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Běží na pozadí, sleduje databázi a ukazuje oznámení. */
public class HlidacService extends Service {
    private static final String KANAL_SLUZBA = "sluzba";
    private static final String KANAL_NOVINKY = "novinky";
    private static final String STAZENI = "https://github.com/AdamSustacek/zahrada-syst-m/releases/download/apk/";

    private final List<ListenerRegistration> poslouchani = new ArrayList<>();
    private final Map<String, Map<String, Object>> uzivatele = new HashMap<>();
    private final Handler casovac = new Handler(Looper.getMainLooper());
    private String ja;
    private long od;

    private final Runnable tik = new Runnable() {
        @Override
        public void run() {
            Ulozeno.zije(HlidacService.this);
            casovac.postDelayed(this, 60000);
        }
    };

    // jednou za 6 hodin zjistí, jestli nevyšla nová verze aplikace
    private final Runnable kontrolaVerze = new Runnable() {
        @Override
        public void run() {
            new Thread(HlidacService.this::zkontrolovatVerzi).start();
            casovac.postDelayed(this, 6 * 60 * 60 * 1000L);
        }
    };

    private void zkontrolovatVerzi() {
        try {
            HttpURLConnection spojeni = (HttpURLConnection) new URL(STAZENI + "verze.txt").openConnection();
            spojeni.setConnectTimeout(15000);
            spojeni.setReadTimeout(15000);
            spojeni.setUseCaches(false);
            if (spojeni.getResponseCode() != 200) return;
            long nova;
            try (BufferedReader r = new BufferedReader(new InputStreamReader(spojeni.getInputStream()))) {
                nova = Long.parseLong(r.readLine().trim());
            }
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            long moje = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            if (nova <= moje) return;
            PendingIntent stahnout = PendingIntent.getActivity(this, 1,
                    new Intent(Intent.ACTION_VIEW, Uri.parse(STAZENI + "zahrada.apk")),
                    PendingIntent.FLAG_IMMUTABLE);
            getSystemService(NotificationManager.class).notify("verze", 3,
                    new NotificationCompat.Builder(this, KANAL_NOVINKY)
                            .setSmallIcon(R.drawable.ic_oznameni)
                            .setContentTitle("Nová verze aplikace")
                            .setContentText("Klepni a aktualizuj")
                            .setContentIntent(stahnout)
                            .setOnlyAlertOnce(true)
                            .setAutoCancel(true)
                            .build());
        } catch (Exception e) {
            // bez internetu nebo bez verze – zkusí se příště
        }
    }

    static void spustit(Context c) {
        c.startForegroundService(new Intent(c, HlidacService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(KANAL_SLUZBA, "Běh na pozadí", NotificationManager.IMPORTANCE_MIN));
        nm.createNotificationChannel(new NotificationChannel(KANAL_NOVINKY, "Zprávy a úkoly", NotificationManager.IMPORTANCE_HIGH));
        if (FirebaseApp.getApps(this).isEmpty()) {
            // stejné veřejné údaje jako v index.html
            FirebaseApp.initializeApp(this, new FirebaseOptions.Builder()
                    .setApiKey("AIzaSyChLAQmzNz3tXtWWwpjwt8_P7fwdOwqvC8")
                    .setProjectId("test-stranky-94ae7")
                    .setApplicationId("1:414055116493:web:5bee467091a1680d428384")
                    .build());
        }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        Notification n = new NotificationCompat.Builder(this, KANAL_SLUZBA)
                .setSmallIcon(R.drawable.ic_oznameni)
                .setContentTitle("Zahradní systém hlídá novinky")
                .setContentIntent(otevrit())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);

        String login = Ulozeno.uzivatel(this);
        if (login == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!login.equals(ja)) {
            ja = login;
            poslouchat();
        }
        casovac.removeCallbacks(kontrolaVerze);
        casovac.post(kontrolaVerze);
        return START_STICKY;
    }

    private void poslouchat() {
        zrusit();
        od = Ulozeno.hledatOd(this);
        casovac.postDelayed(tik, 60000);
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        final boolean[] zapnuto = {false};
        // nejdřív uživatelé, podle nich se rozhoduje, komu co patří
        poslouchani.add(db.collection("users").addSnapshotListener((snap, chyba) -> {
            if (snap == null) return;
            uzivatele.clear();
            for (DocumentSnapshot d : snap.getDocuments()) uzivatele.put(d.getId(), d.getData());
            if (zapnuto[0] || uzivatele.isEmpty()) return;
            zapnuto[0] = true;

            poslouchani.add(db.collection("tasks").whereGreaterThan("createdAt", od).addSnapshotListener((s, e) -> {
                if (s == null) return;
                for (DocumentSnapshot d : s.getDocuments()) {
                    String komu = text(d.get("who")).toLowerCase();
                    String krestni = text(udaj(ja, "name")).split(" ")[0].toLowerCase();
                    if (!jsemAdmin() && (komu.equals("všichni") || komu.contains(krestni)))
                        oznamit("task-" + d.getId(), "📋 Nový úkol", text(d.get("name")));
                }
            }));
            poslouchani.add(db.collection("announcements").whereGreaterThan("createdAt", od).addSnapshotListener((s, e) -> {
                if (s == null) return;
                for (DocumentSnapshot d : s.getDocuments()) {
                    if (!text(d.get("author")).equals(text(udaj(ja, "name"))))
                        oznamit("ann-" + d.getId(), "📢 Nové oznámení", text(d.get("title")));
                }
            }));
            poslouchani.add(db.collection("meetings").whereGreaterThan("createdAt", od).addSnapshotListener((s, e) -> {
                if (s == null) return;
                for (DocumentSnapshot d : s.getDocuments()) {
                    if (!jsemAdmin())
                        oznamit("meet-" + d.getId(), "🤝 Nová schůze",
                                text(d.get("title")) + " (" + text(d.get("date")) + " " + text(d.get("time")) + ")");
                }
            }));
            poslouchani.add(db.collection("messages").addSnapshotListener((s, e) -> {
                if (s == null) return;
                for (DocumentSnapshot d : s.getDocuments()) zpravy(d);
            }));
        }));
    }

    /** Dokument "a-b" obsahuje pole msgs. */
    private void zpravy(DocumentSnapshot d) {
        String[] ucastnici = d.getId().split("-");
        if (ucastnici.length != 2 || !(ucastnici[0].equals(ja) || ucastnici[1].equals(ja))) return;
        if (!(d.get("msgs") instanceof List)) return;
        for (Object o : (List<?>) d.get("msgs")) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            Object ts = m.get("ts");
            String odKoho = text(m.get("from"));
            if (!(ts instanceof Number) || ((Number) ts).longValue() <= od || odKoho.equals(ja)) continue;
            String jmeno = text(udaj(odKoho, "name"));
            oznamit("msg-" + d.getId() + "-" + ts, "💬 " + (jmeno.isEmpty() ? "Zpráva" : jmeno), text(m.get("text")));
        }
    }

    private void oznamit(String id, String titulek, String obsah) {
        if (Boolean.FALSE.equals(udaj(ja, "active"))) return;
        if (!Ulozeno.poprve(this, id) || MainActivity.viditelna) return;
        getSystemService(NotificationManager.class).notify(id, 2, new NotificationCompat.Builder(this, KANAL_NOVINKY)
                .setSmallIcon(R.drawable.ic_oznameni)
                .setContentTitle(titulek)
                .setContentText(obsah)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(obsah))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentIntent(otevrit())
                .setAutoCancel(true)
                .build());
    }

    private PendingIntent otevrit() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
    }

    private Object udaj(String login, String pole) {
        Map<String, Object> u = uzivatele.get(login);
        return u == null ? null : u.get(pole);
    }

    private boolean jsemAdmin() {
        return "admin".equals(udaj(ja, "role"));
    }

    private static String text(Object o) {
        return o == null ? "" : o.toString();
    }

    private void zrusit() {
        for (ListenerRegistration l : poslouchani) l.remove();
        poslouchani.clear();
        casovac.removeCallbacks(tik);
        casovac.removeCallbacks(kontrolaVerze);
    }

    @Override
    public void onDestroy() {
        zrusit();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
