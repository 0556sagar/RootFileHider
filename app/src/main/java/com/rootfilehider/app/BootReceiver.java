package com.rootfilehider.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/** SuSFS rules are lost on reboot, so re-send them once the device has booted. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        final SharedPreferences prefs = Config.open(context);
        if (!prefs.getBoolean(Config.KEY_BOOT, Config.DEF_BOOT)) return;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                SusfsApplier.apply(prefs);
            } finally {
                pending.finish();
            }
        }).start();
    }
}
