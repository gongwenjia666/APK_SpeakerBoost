package soundamplifier;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.preference.PreferenceManager;

/**
 * 开机接收器。
 *
 * 这里原来有一道“版本号对不上就直接 return”的判断，而那个偏好值从来没有被写过，
 * 结果开机时整个接收器直接退出，服务拉不起来、音量也就没人恢复——所以只有手动点开
 * 一次 App 才会生效。现在去掉这道判断，并且音量恢复不再依赖服务先启动成功：
 * 先用闹钟排几次恢复，服务能起来就顺便把实时监听挂上。
 */
public class OnBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences defaultSharedPreferences = PreferenceManager.getDefaultSharedPreferences(context);
        boolean remember = VolumeKeeper.isEnabled(context);

        if (remember) {
            // 立刻试一次，再用闹钟在第 10/25/45/75/120/180/300 秒各补一次
            VolumeKeeper.restoreNow(context);
            VolumeKeeper.scheduleBootRestores(context);
        }

        Settings settings = new Settings(context, false);
        settings.load(defaultSharedPreferences);
        // 只开了「记住音量」也要把服务拉起来，用它来挂实时监听
        if (settings.needService() || remember) {
            Intent serviceIntent = new Intent(context, (Class<?>) SpeakerBoostService.class);
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(serviceIntent);
                } else {
                    context.startService(serviceIntent);
                }
            } catch (Exception e) {
                SpeakerBoost.log("start service on boot failed: " + e);
                try {
                    context.startService(serviceIntent);
                } catch (Exception ignored) {
                }
            }
        }
    }
}
