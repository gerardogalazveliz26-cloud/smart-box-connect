package cl.smartboxconnect.antibloqueo;

import java.util.Arrays;

final class Core {
    // Keep the preference filename so existing app and duration choices survive the update.
    static final String PREFS = "sbc_wireguard";
    static final String VERSION = "0.7.0 LAB";
    // Countries offered in the selector. "Automático" is not limited to this list: it uses every
    // country in the VPN Gate catalog and picks whichever servers answer fastest from this device.
    static final String[] CODES = {"AUTO", "US", "CA", "MX", "BR", "AR", "CL", "VE", "CR",
            "JP", "KR", "TW", "SG", "TH", "VN", "ID", "IN", "RU", "GB", "DE", "FR", "ES"};
    static final String[] COUNTRIES = {"Automático", "Estados Unidos", "Canadá", "México",
            "Brasil", "Argentina", "Chile", "Venezuela", "Costa Rica", "Japón", "Corea del Sur",
            "Taiwán", "Singapur", "Tailandia", "Vietnam", "Indonesia", "India", "Rusia",
            "Reino Unido", "Alemania", "Francia", "España"};
    static final int PERMANENT = 0;
    static final int MAX_SECONDS = 60;

    static int countryIndex(String code) {
        return Math.max(0, Arrays.asList(CODES).indexOf(code));
    }

    /** A country that can be chosen in the selector. */
    static boolean isCountry(String code) {
        return countryIndex(code) > 0;
    }

    /** Any ISO country code published by VPN Gate. */
    static boolean validCode(String code) {
        return code != null && code.matches("[A-Z]{2}");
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
