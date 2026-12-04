package soundamplifier;

import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 闹钟到点（以及蓝牙连上）时被系统叫醒，写一次音量就走。
 * 不依赖 App 进程常驻，所以开机后不用手动点开也能把音量压回去。
 */
public class VolumeRestoreReceiver extends BroadcastReceiver {

    private static final String ACTION_A2DP_STATE =
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_A2DP_STATE.equals(action)) {
            int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
            SpeakerBoost.log("restore receiver: a2dp state " + state);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                // 连上的瞬间接收端就把最大音量同步过来了，立刻压一次，再排几次复查
                VolumeKeeper.restoreNow(context);
                VolumeKeeper.scheduleA2dpRestores(context);
            }
            return;
        }
        VolumeKeeper.restoreNow(context);
    }
}
