package tv.family.che;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

/** The language of the app's own texts: Russian, or German if chosen on the start screen, whatever the TV is set to. */
final class Language {
    private static final String RUSSIAN = "ru", GERMAN = "de";

    private Language() { }

    /** For attachBaseContext of every screen. */
    static Context wrap(Context base) {
        Configuration changed = new Configuration();
        changed.setLocale(new Locale(current(base)));
        return base.createConfigurationContext(changed);
    }

    static void change(Context context) {
        String other = RUSSIAN.equals(current(context)) ? GERMAN : RUSSIAN;
        settings(context).edit().putString("language", other).apply();
    }

    private static String current(Context context) { return settings(context).getString("language", RUSSIAN); }

    private static android.content.SharedPreferences settings(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
