package cz.zahrada.system;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Co si aplikace pamatuje mezi spuštěními. */
final class Ulozeno {
    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences("zahrada", Context.MODE_PRIVATE);
    }

    static String uzivatel(Context c) {
        return p(c).getString("login", null);
    }

    static void prihlasit(Context c, String login) {
        if (login.equals(uzivatel(c))) return;
        long ted = System.currentTimeMillis();
        p(c).edit().putString("login", login).putLong("od", ted).putLong("zije", ted).remove("poslano").apply();
    }

    /** Od kdy hledat novinky – dožene i to, co přišlo, když byla služba vypnutá. */
    static long hledatOd(Context c) {
        return Math.max(p(c).getLong("od", 0), p(c).getLong("zije", 0) - 10 * 60 * 1000);
    }

    static void zije(Context c) {
        p(c).edit().putLong("zije", System.currentTimeMillis()).apply();
    }

    /** Vrátí true jen poprvé, aby se nic neoznámilo dvakrát. */
    static synchronized boolean poprve(Context c, String id) {
        String s = p(c).getString("poslano", "");
        List<String> seznam = new ArrayList<>(Arrays.asList(s.split("\n")));
        if (seznam.contains(id)) return false;
        seznam.add(id);
        while (seznam.size() > 300) seznam.remove(0);
        p(c).edit().putString("poslano", String.join("\n", seznam)).apply();
        return true;
    }

    static boolean uzZadanoOBaterii(Context c) {
        boolean uz = p(c).getBoolean("baterie", false);
        p(c).edit().putBoolean("baterie", true).apply();
        return uz;
    }
}
