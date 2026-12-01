package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

import com.akshaykadam.pixelboard.extension.R;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

public final class GboardAdvancedVoiceSettings {
    public static final String PREF_KEY_ENABLED =
            "pref_advanced_voice_typing_enabled";
    public static final String PREF_KEY_BACKEND =
            "pref_advanced_voice_backend";
    private static final String PREF_KEY_PREFER_NEMOTRON = "pref_prefer_nemotron_online";
    private static final String PREF_KEY_FORMAT_DICTATION = "pref_format_local_dictation";
    private static final String PREF_KEY_LAST_DICTATION_SOURCE = "pref_last_local_dictation_source";
    private static final String PREF_KEY_WAVE_COLOR = "pref_nemotron_wave_color";
    public static final String BACKEND_ADVANCED = "advanced";
    public static final String BACKEND_RAMBLER = "rambler";
    public static final boolean DEFAULT_ENABLED = true;
    public static final String DEFAULT_BACKEND = BACKEND_ADVANCED;

    enum WaveColor {
        PURPLE(R.string.gboard_patches_nemotron_wave_purple, 0xff8e9bff),
        BLUE(R.string.gboard_patches_nemotron_wave_blue, 0xff77c5ff),
        MINT(R.string.gboard_patches_nemotron_wave_mint, 0xff70d8ad),
        PINK(R.string.gboard_patches_nemotron_wave_pink, 0xffe99fd4),
        CORAL(R.string.gboard_patches_nemotron_wave_coral, 0xffff9f87);

        final int label;
        final int argb;

        WaveColor(int label, int argb) {
            this.label = label;
            this.argb = argb;
        }
    }

    private GboardAdvancedVoiceSettings() {
    }

    public static SharedPreferences preferences(Context context) {
        return GboardPatchesSettings.preferences(context);
    }

    public static void ensureDefaults(SharedPreferences preferences) {
        if (preferences == null) {
            return;
        }
        SharedPreferences.Editor editor = preferences.edit();
        boolean changed = false;
        if (!preferences.contains(PREF_KEY_ENABLED)
                || !preferences.getBoolean("pref_defaults_migrated_v3", false)) {
            editor.putBoolean(PREF_KEY_ENABLED, true);
            editor.putBoolean("pref_defaults_migrated_v3", true);
            changed = true;
        }
        if (!preferences.contains(PREF_KEY_BACKEND)) {
            editor.putString(PREF_KEY_BACKEND, DEFAULT_BACKEND);
            changed = true;
        }
        if (changed) {
            if (editor.commit()) {
                GboardAdvancedVoice1803RuntimeSettings.invalidateCachedSnapshot();
            }
        }
    }

    static boolean prefersNemotron(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_PREFER_NEMOTRON, true);
    }

    static void setPrefersNemotron(Context context, boolean preferred) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_PREFER_NEMOTRON, preferred).apply();
    }

    static boolean formatsLocalDictation(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_FORMAT_DICTATION, true);
    }

    static void setFormatsLocalDictation(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_FORMAT_DICTATION, enabled).apply();
    }

    static LocalDictationFormatter.Source lastDictationSource(Context context) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return null;
        Object raw = prefs.getAll().get(PREF_KEY_LAST_DICTATION_SOURCE);
        if (!(raw instanceof String stored)) return null;
        for (LocalDictationFormatter.Source source : LocalDictationFormatter.Source.values()) {
            if (source.name().equals(stored)) return source;
        }
        return null;
    }

    static void setLastDictationSource(Context context, LocalDictationFormatter.Source source) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null || source == null) return;
        prefs.edit().putString(PREF_KEY_LAST_DICTATION_SOURCE, source.name()).apply();
    }

    static WaveColor waveColor(Context context) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return WaveColor.PURPLE;
        Object stored = prefs.getAll().get(PREF_KEY_WAVE_COLOR);
        for (WaveColor color : WaveColor.values()) {
            if (color.name().equals(stored)) return color;
        }
        return WaveColor.PURPLE;
    }

    static void setWaveColor(Context context, WaveColor color) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null || color == null) return;
        prefs.edit().putString(PREF_KEY_WAVE_COLOR, color.name()).apply();
    }

    public static boolean readEnabled(SharedPreferences preferences) {
        return readBooleanStrict(preferences, PREF_KEY_ENABLED, DEFAULT_ENABLED);
    }


    public static String readBackend(SharedPreferences preferences) {
        if (preferences == null) {
            return DEFAULT_BACKEND;
        }
        Object raw = preferences.getAll().get(PREF_KEY_BACKEND);
        return BACKEND_RAMBLER.equals(raw) ? BACKEND_RAMBLER : BACKEND_ADVANCED;
    }

    public static boolean writeEnabled(Context context, boolean enabled) {
        return context != null && writeEnabled(preferences(context), enabled);
    }

    public static boolean writeEnabled(SharedPreferences preferences, boolean enabled) {
        return writeBoolean(preferences, PREF_KEY_ENABLED, enabled);
    }

    public static boolean writeBackend(Context context, String backend) {
        return context != null && writeBackend(preferences(context), backend);
    }

    public static boolean writeBackend(SharedPreferences preferences, String backend) {
        if (preferences == null) {
            return false;
        }
        String sanitized = BACKEND_RAMBLER.equals(backend)
                ? BACKEND_RAMBLER : BACKEND_ADVANCED;
        boolean committed = preferences.edit().putString(PREF_KEY_BACKEND, sanitized).commit();
        if (committed) {
            GboardAdvancedVoice1803RuntimeSettings.invalidateCachedSnapshot();
        }
        return committed;
    }


    private static boolean readBooleanStrict(
            SharedPreferences preferences,
            String key,
            boolean defaultValue) {
        if (preferences == null) {
            return defaultValue;
        }
        Map<String, ?> values = preferences.getAll();
        Object raw = values.get(key);
        if (raw instanceof Boolean) {
            return ((Boolean) raw).booleanValue();
        }
        if (raw instanceof String) {
            if ("true".equalsIgnoreCase((String) raw)) {
                return true;
            }
            if ("false".equalsIgnoreCase((String) raw)) {
                return false;
            }
        }
        return defaultValue;
    }

    private static boolean writeBoolean(
            SharedPreferences preferences,
            String key,
            boolean value) {
        if (preferences == null) {
            return false;
        }
        boolean committed = preferences.edit().putBoolean(key, value).commit();
        if (committed) {
            GboardAdvancedVoice1803RuntimeSettings.invalidateCachedSnapshot();
        }
        return committed;
    }
}
