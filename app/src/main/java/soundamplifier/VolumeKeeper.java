package soundamplifier;

import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.provider.Settings;

/**
 * 记住媒体音量：开机、蓝牙（A2DP）重新连上之后，把音量恢复到上次保存的档位。
 *
 * 监听方式沿用 AOSP「设置」里 SeekBarVolumizer 的做法：不去拦截按键，
 * 而是用 ContentObserver 盯 Settings.System 里的音量键值。这样遥控器、别的 App、
 * 蓝牙 AVRCP 改动音量都能被看到，也不依赖任何事件广播。
 *
 * 开机把音量顶到最大，是蓝牙“绝对音量”在作怪：耳机/音箱一连上就把自己的
 * 最大音量同步给音源，所以要在连接完成之后隔几秒再压回去。
 */
public class VolumeKeeper {

    public static final String PREF_ENABLED = "rememberVolume";
    public static final String PREF_LEVEL = "rememberedVolume";
    public static final String PREF_LEVEL_MAX = "rememberedVolumeMax";

    private static final String ACTION_A2DP_STATE =
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED";

    /** 开机后按这几档时间重试：蓝牙往往比开机晚十几秒才连上 */
    private static final long[] BOOT_DELAYS = {4000, 12000, 30000, 60000, 120000};
    /** 蓝牙连上后接收端会把绝对音量顶到最大，隔几秒压回去 */
    private static final long[] A2DP_DELAYS = {1500, 4000, 9000, 20000};
    /** 开机多久之内算“刚开机”，用 elapsedRealtime 判断，不需要权限 */
    private static final long BOOT_WINDOW = 5 * 60 * 1000L;

    private static VolumeKeeper sInstance;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioManager am;
    private final SharedPreferences prefs;

    private ContentObserver observer;
    private BroadcastReceiver a2dpReceiver;
    private boolean applying;
    private boolean bootGuard = true;

    private final Runnable saveTask = new Runnable() {
        @Override
        public void run() {
            if (applying || am == null) {
                return;
            }
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            // 关键：蓝牙一连上就把音量顶到最大，这种“变化”不是用户意愿，
            // 不能当成新的记住值，还要留着开机守护继续纠正。
            if (cur >= max && max > 0) {
                SpeakerBoost.log("volume jumped to max, keep guarding");
                return;
            }
            // 自己刚写回去的档位也别当成用户操作，否则后续几次重试就被关掉了
            if (cur == targetLevel()) {
                return;
            }
            bootGuard = false;
            save(cur, max * 1L);
            SpeakerBoost.log("volume changed by user, now " + cur + "/" + max);
        }
    };

    private VolumeKeeper(Context context) {
        this.context = context;
        this.am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        this.prefs = PreferenceManager.getDefaultSharedPreferences(context);
    }

    // ---------- 对外接口 ----------

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(PREF_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean on) {
        Context app = context.getApplicationContext();
        prefs(app).edit().putBoolean(PREF_ENABLED, on).commit();
        if (on) {
            remember(app);
            start(app);
        } else {
            stop();
        }
    }

    /** 把当前媒体音量记下来。 */
    public static void remember(Context context) {
        Context app = context.getApplicationContext();
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return;
        }
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int level = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        save(app, level, max);
        SpeakerBoost.log("remember volume " + level + "/" + max);
    }

    /** 已记住的音量百分比，没记过返回 -1。 */
    public static int rememberedPercent(Context context) {
        SharedPreferences p = prefs(context);
        int max = p.getInt(PREF_LEVEL_MAX, 0);
        int level = p.getInt(PREF_LEVEL, -1);
        if (max <= 0 || level < 0) {
            return -1;
        }
        return Math.round(level * 100f / max);
    }

    /** 开始监听（服务里调用，可重复调用）。 */
    public static void start(Context context) {
        Context app = context.getApplicationContext();
        if (sInstance == null) {
            sInstance = new VolumeKeeper(app);
        }
        sInstance.attach();
    }

    public static void stop() {
        if (sInstance != null) {
            sInstance.detach();
            sInstance = null;
        }
    }

    // ---------- 不依赖进程常驻的兜底：闹钟 ----------
    // 开机时进程往往活不长，服务在安卓 8 以上也不一定能从后台拉起来，
    // 所以再用 AlarmManager 排几次一次性恢复，进程临时起来写完音量就退，最稳。

    public static final String ACTION_RESTORE = "soundamplifier.action.RESTORE_VOLUME";

    /** 开机后第几秒各补一次：蓝牙通常要十几秒才连上，所以后面几档要留着 */
    private static final long[] BOOT_ALARM_SECONDS = {10, 25, 45, 75, 120, 180, 300};
    /** 蓝牙连上后接收端会把自己的音量同步过来，隔几秒压回去 */
    private static final long[] A2DP_ALARM_SECONDS = {2, 6, 15, 30};

    public static void scheduleBootRestores(Context context) {
        if (!isEnabled(context)) {
            return;
        }
        for (long second : BOOT_ALARM_SECONDS) {
            scheduleAlarm(context, second, 0);
        }
    }

    public static void scheduleA2dpRestores(Context context) {
        if (!isEnabled(context)) {
            return;
        }
        for (long second : A2DP_ALARM_SECONDS) {
            scheduleAlarm(context, second, 1000);
        }
    }

    private static void scheduleAlarm(Context context, long delaySeconds, int requestOffset) {
        try {
            android.app.AlarmManager alarmManager =
                    (android.app.AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (alarmManager == null) {
                return;
            }
            Intent intent = new Intent(context, (Class<?>) VolumeRestoreReceiver.class);
            intent.setAction(ACTION_RESTORE);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            }
            android.app.PendingIntent pendingIntent = android.app.PendingIntent.getBroadcast(
                    context, requestOffset + (int) delaySeconds, intent, flags);
            // 用不精确闹钟即可，不申请精确闹钟权限
            alarmManager.set(android.app.AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + delaySeconds * 1000L, pendingIntent);
        } catch (Exception e) {
            SpeakerBoost.log("schedule restore alarm failed: " + e);
        }
    }

    /** 静态版恢复：不需要监听器，闹钟响一次就干一次。 */
    public static void restoreNow(Context context) {
        Context app = context.getApplicationContext();
        if (!isEnabled(app)) {
            return;
        }
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return;
        }
        SharedPreferences p = prefs(app);
        int savedMax = p.getInt(PREF_LEVEL_MAX, 0);
        int saved = p.getInt(PREF_LEVEL, -1);
        if (savedMax <= 0 || saved < 0) {
            return;
        }
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int target = Math.round(saved * max / (float) savedMax);
        if (target < 0) {
            target = 0;
        }
        if (target > max) {
            target = max;
        }
        int current = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        if (current == target) {
            return;
        }
        // 刚开机一分半内允许往回调高也允许调低；之后只往下压，
        // 避免用户自己把音量调小又被我们顶回去
        boolean earlyBoot = SystemClock.elapsedRealtime() < 90 * 1000L;
        if (!earlyBoot && current < target) {
            return;
        }
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            SpeakerBoost.log("restoreNow " + current + " -> " + target + "/" + max);
        } catch (Exception e) {
            SpeakerBoost.log("restoreNow failed: " + e);
        }
    }

    // ---------- 内部实现 ----------

    private static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context.getApplicationContext());
    }

    private static void save(Context context, int level, long storedMax) {
        int max = (int) storedMax;
        if (max <= 0) {
            return;
        }
        int clamped = level < 0 ? 0 : (level > max ? max : level);
        prefs(context).edit()
                .putInt(PREF_LEVEL, clamped)
                .putInt(PREF_LEVEL_MAX, max)
                .commit();
    }

    private void save(int level, long max) {
        save(this.context, level, max);
    }

    private void attach() {
        if (observer != null || am == null) {
            return;
        }
        observer = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                onChange(selfChange, null);
            }

            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (applying) {
                    return;
                }
                // 音量键是连发的，等它停下来再记
                handler.removeCallbacks(saveTask);
                handler.postDelayed(saveTask, 1200);
            }
        };
        try {
            context.getContentResolver().registerContentObserver(
                    Settings.System.CONTENT_URI, true, observer);
        } catch (Exception e) {
            SpeakerBoost.log("register volume observer failed: " + e);
            observer = null;
        }

        a2dpReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                SpeakerBoost.log("a2dp state " + state);
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    // 连上之后接收端会同步自己的最大音量，稍等再压回去
                    bootGuard = true;
                    schedule(A2DP_DELAYS);
                }
            }
        };
        try {
            context.registerReceiver(a2dpReceiver, new IntentFilter(ACTION_A2DP_STATE));
        } catch (Exception e) {
            SpeakerBoost.log("register a2dp receiver failed: " + e);
            a2dpReceiver = null;
        }

        if (SystemClock.elapsedRealtime() < BOOT_WINDOW) {
            schedule(BOOT_DELAYS);
        }
    }

    private void detach() {
        handler.removeCallbacksAndMessages(null);
        if (observer != null) {
            try {
                context.getContentResolver().unregisterContentObserver(observer);
            } catch (Exception e) {
            }
            observer = null;
        }
        if (a2dpReceiver != null) {
            try {
                context.unregisterReceiver(a2dpReceiver);
            } catch (Exception e) {
            }
            a2dpReceiver = null;
        }
    }

    private void schedule(long[] delays) {
        for (final long delay : delays) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!bootGuard || !isEnabled(context)) {
                        return;
                    }
                    apply();
                }
            }, delay);
        }
    }

    /** 记住的音量换算成当前设备的档位，没记过或取不到 AudioManager 返回 -1。 */
    private int targetLevel() {
        if (am == null) {
            return -1;
        }
        int savedMax = prefs.getInt(PREF_LEVEL_MAX, 0);
        int saved = prefs.getInt(PREF_LEVEL, -1);
        if (savedMax <= 0 || saved < 0) {
            return -1;
        }
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        // 换过设备 / 系统音量档位变了就按比例换算，不照搬绝对值
        int target = Math.round(saved * max / (float) savedMax);
        if (target < 0) {
            target = 0;
        }
        if (target > max) {
            target = max;
        }
        return target;
    }

    /** 把音量写回记住的档位，写的瞬间屏蔽自己的 observer。 */
    private void apply() {
        int target = targetLevel();
        if (target < 0) {
            return;
        }
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == target) {
            return;
        }
        applying = true;
        try {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0);
            SpeakerBoost.log("restore volume " + target + "/" + max);
        } catch (Exception e) {
            SpeakerBoost.log("restore volume failed: " + e);
        }
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                applying = false;
            }
        }, 800);
    }
}
