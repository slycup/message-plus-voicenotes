package com.voicenote.ptt;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Ensures the accessibility service is considered after boot.
 * The service itself is started by the system if it was enabled in settings.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            Log.i("PTTVoiceNote", "Boot completed — accessibility service will be started by system if enabled");
        }
    }
}
