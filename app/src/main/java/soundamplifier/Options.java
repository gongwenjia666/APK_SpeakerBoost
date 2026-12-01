package soundamplifier;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceActivity;

/* loaded from: classes.dex */
public class Options extends PreferenceActivity {
    public static final int NOTIFY_ALWAYS = 2;
    public static final int NOTIFY_AUTO = 1;
    public static final int NOTIFY_NEVER = 0;
    public static final String PREF_AD = "lastAd";
    public static final String PREF_BOOST = "boost2";
    public static final String PREF_BOOST_ON_BOOT = "boostOnBoot";
    public static final String PREF_DONATE_MESSAGE = "donateDidMessage";
    public static final String PREF_EQUALIZER_ACTIVE = "equalizerActive";
    public static final String PREF_FIRST_TIME = "firstTime";
    public static final String PREF_FORCE = "force";
    public static final String PREF_LAST_VERSION = "lastVersion1";
    public static final String PREF_MAXIMUM_BOOST = "maximumBoost2";
    public static final String PREF_MAXIMUM_BOOST_OLD = "maximumBoost";
    public static final String PREF_NOTIFY = "notification";
    public static final String PREF_NO_WARN = "noWarn";
    public static final String PREF_OVERRIDE = "override";
    public static final String PREF_SHAPE = "shape";
    public static final String PREF_VOLUME = "volumeControl";
    public static final String PREF_WARNED_LAST_VERSION = "warnedLastVersion";

    public static boolean defaultShowVolume() {
        return isKindle();
    }

    public static int getMaximumBoost(SharedPreferences sharedPreferences) {
        try {
            int parseInt = Integer.parseInt(sharedPreferences.getString(PREF_MAXIMUM_BOOST_OLD, "-1"));
            if (parseInt < 0) {
                parseInt = Integer.parseInt(sharedPreferences.getString(PREF_MAXIMUM_BOOST, "30"));
            } else {
                sharedPreferences.edit().putString(PREF_MAXIMUM_BOOST_OLD, "-1").commit();
                if (parseInt >= 60) {
                    parseInt = 60;
                }
            }
            return parseInt;
        } catch (NumberFormatException e) {
            return 60;
        }
    }

    public static int getNotify(SharedPreferences sharedPreferences) {
        return Integer.parseInt(sharedPreferences.getString(PREF_NOTIFY, "0"));
    }

    public static boolean isKindle() {
        return Build.MODEL.equalsIgnoreCase("Kindle Fire");
    }

    @Override // android.preference.PreferenceActivity, android.app.Activity
    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        addPreferencesFromResource(R.xml.options);
    }

    @Override // android.app.Activity
    public void onResume() {
        super.onResume();
    }

    @Override // android.preference.PreferenceActivity, android.app.Activity
    public void onStop() {
        super.onStop();
    }
}
