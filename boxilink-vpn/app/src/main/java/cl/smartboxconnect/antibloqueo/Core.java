package cl.smartboxconnect.antibloqueo;

import java.util.Arrays;

final class Core {
    // Keep the preference filename so existing app and duration choices survive the update.
    static final String PREFS = "sbc_wireguard";
    static final String[] CODES = {"AUTO", "JP", "CA", "VE", "CR", "SG", "IN"};
    static final String[] COUNTRIES = {"Automático", "Japón", "Canadá", "Venezuela",
            "Costa Rica", "Singapur", "India"};
    static final int PERMANENT = 0;
    static final int MAX_SECONDS = 60;

    static int countryIndex(String code) {
        return Math.max(0, Arrays.asList(CODES).indexOf(code));
    }

    static boolean isCountry(String code) {
        return countryIndex(code) > 0;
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
