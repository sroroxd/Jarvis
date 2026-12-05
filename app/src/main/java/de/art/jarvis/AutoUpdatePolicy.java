package de.art.jarvis;

/** Keine Hintergrundinstallation; nur ausdrücklich aktiviert, im WLAN und ohne aktive Sprachsitzung. */
final class AutoUpdatePolicy {
    private AutoUpdatePolicy() {}

    static boolean allowed(boolean enabled, boolean resumed, boolean busy,
                           boolean wifi, boolean canInstall) {
        return enabled && resumed && !busy && wifi && canInstall;
    }

    static boolean newAttempt(int candidate, int installed, int attempted) {
        return candidate > installed && candidate > attempted;
    }
}
