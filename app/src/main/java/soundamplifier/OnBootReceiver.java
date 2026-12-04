package soundamplifier;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.preference.PreferenceManager;

/* loaded from: classes.dex */
public class OnBootReceiver extends BroadcastReceiver {
    @Override // android.content.BroadcastReceiver
    public void onReceive(Context context, Intent intent) {
        SharedPreferences defaultSharedPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        try {
            if (defaultSharedPreferences.getInt(Options.PREF_WARNED_LAST_VERSION, 0) != context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode) {
                return;
            }
            Settings settings = new Settings(context, false);
            settings.load(defaultSharedPreferences);
            // 只开了「记住音量」也要把服务拉起来，用它来监听并恢复音量
            if (settings.needService() || VolumeKeeper.isEnabled(context)) {
                context.startService(new Intent(context, (Class<?>) SpeakerBoostService.class));
            }
        } catch (PackageManager.NameNotFoundException e) {
        }
    }
}
