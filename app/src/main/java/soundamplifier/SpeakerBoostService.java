package soundamplifier;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.LoudnessEnhancer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.preference.PreferenceManager;
import android.widget.Toast;

/* loaded from: classes.dex */
public class SpeakerBoostService extends Service {
    protected boolean interruptReader;
    private final Messenger messenger = new Messenger(new IncomingHandler());
    private SharedPreferences options;
    private Settings settings;
    private long t0;

    public class IncomingHandler extends Handler {
        public static final int MSG_OFF = 0;
        public static final int MSG_ON = 1;
        public static final int MSG_RELOAD_SETTINGS = 2;

        public IncomingHandler() {
        }

        @Override // android.os.Handler
        public void handleMessage(Message message) {
            SpeakerBoost.log("Message: " + message.what);
            switch (message.what) {
                case 2:
                    SpeakerBoostService.this.settings.load(SpeakerBoostService.this.options);
                    SpeakerBoostService.this.settings.setEqualizer();
                    break;
                default:
                    super.handleMessage(message);
                    break;
            }
        }
    }

    @Override // android.app.Service
    public IBinder onBind(Intent intent) {
        return this.messenger.getBinder();
    }

    @Override // android.app.Service
    @SuppressLint({"NewApi"})
    public void onCreate() {
        this.t0 = System.currentTimeMillis();
        SpeakerBoost.log("Creating service at " + this.t0);
        this.options = PreferenceManager.getDefaultSharedPreferences(this);
        if (Build.VERSION.SDK_INT >= 26 && VolumeKeeper.isEnabled(this)) {
            // 开机时这个服务是用 startForegroundService 拉起来的，系统要求 5 秒内
            // 必须 startForeground，否则直接异常退出。先用一条通知顶上再立刻撤掉，
            // 这样既不会被系统拦，也不会在通知栏留东西。
            try {
                Notification bootNotification = SpeakerBoost.buildNotification(
                        this, R.drawable.equalizeroff, "SpeakerBoost", "正在恢复音量", null);
                startForeground(2, bootNotification);
                stopForeground(true);
            } catch (Exception e) {
                SpeakerBoost.log("boot foreground trick failed: " + e);
            }
        }
        this.settings = new Settings(this, true);
        this.settings.load(this.options);
        if (this.settings.haveEqualizer()) {
            SpeakerBoost.log("Success setting up equalizer");
        } else {
            this.settings.boostValue = 0;
            this.settings.save(this.options);
            if (19 <= Build.VERSION.SDK_INT) {
                Boolean bool = false;
                AudioEffect.Descriptor[] queryEffects = AudioEffect.queryEffects();
                int length = queryEffects.length;
                int i = 0;
                while (true) {
                    if (i >= length) {
                        break;
                    }
                    if (queryEffects[i].uuid.equals(LoudnessEnhancer.EFFECT_TYPE_LOUDNESS_ENHANCER)) {
                        bool = true;
                        break;
                    }
                    i++;
                }
                if (bool.booleanValue()) {
                    Toast.makeText(this, "Error: Try later or reboot", 1).show();
                } else {
                    Toast.makeText(this, "Your device doesn't support the LoudnessEnhancer effect that SpeakerBoost needs.", 1).show();
                }
            } else {
                Toast.makeText(this, "Error: Try later or reboot", 1).show();
            }
            SpeakerBoost.log("Error setting up equalizer");
        }
        if (Options.getNotify(this.options) != 0) {
            Intent intent = new Intent(this, (Class<?>) SpeakerBoost.class);
            intent.addFlags(268435456);
            Notification notification = SpeakerBoost.buildNotification(this, R.drawable.equalizeron,
                    "SpeakerBoost", this.settings.describe(),
                    PendingIntent.getActivity(this, 0, intent, SpeakerBoost.pendingFlags()));
            notification.flags = 34;
            SpeakerBoost.log("notify from service " + notification.toString());
            startForeground(1, notification);
        }
        if (this.settings.isEqualizerActive()) {
            this.settings.setEqualizer();
        } else {
            this.settings.disableEqualizer();
        }
        // 记住音量：服务在跑就一直盯着媒体音量，开机和蓝牙重连后恢复
        if (VolumeKeeper.isEnabled(this)) {
            VolumeKeeper.start(this);
        }
    }

    @Override // android.app.Service
    public void onDestroy() {
        super.onDestroy();
        VolumeKeeper.stop();
        this.settings.load(this.options);
        SpeakerBoost.log("disabling equalizer");
        this.settings.destroyEqualizer();
        SpeakerBoost.log("Destroying service");
        if (Options.getNotify(this.options) != 0) {
            stopForeground(true);
        }
    }

    @Override // android.app.Service
    public void onStart(Intent intent, int i) {
    }

    @Override // android.app.Service
    public int onStartCommand(Intent intent, int i, int i2) {
        onStart(intent, i);
        return 1;
    }
}
