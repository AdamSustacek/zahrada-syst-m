package cz.zahrada.system;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Po restartu telefonu nebo aktualizaci znovu zapne hlídání. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Ulozeno.uzivatel(c) != null) HlidacService.spustit(c);
    }
}
