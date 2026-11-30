package cl.smartboxconnect.antibloqueo;

import java.util.Arrays;

final class Core {
    // Keep the preference filename so existing app and duration choices survive the update.
    static final String PREFS = "sbc_wireguard";
    static final String VERSION = "0.7.1 LAB";
    // The only countries BoxiLink uses. "Automático" picks, among these, whichever servers
    // answer fastest from this device; servers from any other country are ignored.
    static final String[] CODES = {"AUTO", "CA", "SG", "AE", "JP", "ID", "IN", "TH"};
    static final String[] COUNTRIES = {"Automático", "Canadá", "Singapur",
            "Emiratos Árabes Unidos", "Japón", "Indonesia", "India", "Tailandia"};
    static final int PERMANENT = 0;
    static final int MAX_SECONDS = 60;

    static int countryIndex(String code) {
        return Math.max(0, Arrays.asList(CODES).indexOf(code));
    }

    /** One of the allowed countries. */
    static boolean isCountry(String code) {
        return countryIndex(code) > 0;
    }

    static String countryName(String code) {
        int index = Arrays.asList(CODES).indexOf(code);
        return index > 0 ? COUNTRIES[index] : code;
    }

    static boolean validDuration(long seconds) {
        return seconds >= PERMANENT && seconds <= MAX_SECONDS;
    }

    static String durationLabel(long seconds) {
        if (seconds == PERMANENT) return "Permanente";
        if (seconds == 1) return "1 segundo";
        return seconds + " segundos";
    }
}
