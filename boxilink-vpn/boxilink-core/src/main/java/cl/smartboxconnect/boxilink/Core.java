package cl.smartboxconnect.boxilink;

import java.util.Arrays;

/** Shared settings: countries, durations and the preferences file. */
public final class Core {
    private Core() {}

    // Keep the preference filename so existing app and duration choices survive the update.
    public static final String PREFS = "sbc_wireguard";
    public static final String VERSION = "0.8.0 LAB";
    // The only countries BoxiLink uses. "Automático" picks, among these, whichever servers
    // answer fastest from this device; servers from any other country are ignored.
    public static final String[] CODES = {"AUTO", "CA", "SG", "AE", "JP", "ID", "IN", "TH"};
    public static final String[] COUNTRIES = {"Automático", "Canadá", "Singapur",
            "Emiratos Árabes Unidos", "Japón", "Indonesia", "India", "Tailandia"};
    public static final int PERMANENT = 0;
    public static final int MAX_SECONDS = 60;

    public static int countryIndex(String code) {
        return Math.max(0, Arrays.asList(CODES).indexOf(code));
    }

    /** One of the allowed countries. */
    public static boolean isCountry(String code) {
        return countryIndex(code) > 0;
    }

    public static String countryName(String code) {
        int index = Arrays.asList(CODES).indexOf(code);
        return index > 0 ? COUNTRIES[index] : code;
    }

    public static boolean validDuration(long seconds) {
        return seconds >= PERMANENT && seconds <= MAX_SECONDS;
    }

    public static String durationLabel(long seconds) {
        if (seconds == PERMANENT) return "Permanente";
        if (seconds == 1) return "1 segundo";
        return seconds + " segundos";
    }
}
