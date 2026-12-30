package tv.family.che;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;
import java.util.regex.Pattern;

/** The language of the app's own texts: Russian, or German if chosen on the start screen, whatever the TV is set to. */
final class Language {
    private static final String RUSSIAN = "ru", GERMAN = "de";

    /** How the site names episodes: "64 выпуск ∙ 4 сезон", "3 серия", sometimes "Выпуск 12". */
    private static final Pattern EPISODE = words("(\\d+)\\s*(?:выпуск|серия|эпизод)(?!\\p{L})"),
            SEASON = words("(\\d+)\\s*сезон(?!\\p{L})"), TURNED = words("^(?:выпуск|серия|эпизод)\\s+(\\d+)$");

    private Language() { }

    private static Pattern words(String text) {
        return Pattern.compile(text, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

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

    static String current(Context context) { return settings(context).getString("language", RUSSIAN); }

    /** The site's name of an episode in the chosen language. A title of its own stays as it is. */
    static String episode(Context context, String name) {
        if (!GERMAN.equals(current(context))) return name;
        String german = TURNED.matcher(name).replaceAll("Folge $1");
        german = EPISODE.matcher(german).replaceAll("Folge $1");
        return SEASON.matcher(german).replaceAll("Staffel $1");
    }

    /** What is new in a version. Lines with "DE: " say it in German; without one it is left out there. */
    static String notes(Context context, String all) {
        boolean german = GERMAN.equals(current(context));
        StringBuilder notes = new StringBuilder();
        for (String line : all.split("\\r?\\n")) {
            if (line.startsWith("DE: ") == german) notes.append(german ? line.substring(4) : line).append('\n');
        }
        return notes.toString().trim();
    }

    private static android.content.SharedPreferences settings(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
