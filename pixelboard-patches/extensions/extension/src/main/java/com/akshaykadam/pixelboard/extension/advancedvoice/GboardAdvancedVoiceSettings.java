package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.akshaykadam.pixelboard.extension.R;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;

public final class GboardAdvancedVoiceSettings {
    public static final String PREF_KEY_ENABLED =
            "pref_advanced_voice_typing_enabled";
    public static final String PREF_KEY_BACKEND =
            "pref_advanced_voice_backend";
    private static final String PREF_KEY_PREFER_NEMOTRON = "pref_prefer_nemotron_online";
    private static final String PREF_KEY_HOLD_MIC_LOCAL_DICTATION = "pref_local_dictation_hold_mic";
    private static final String PREF_KEY_PRELOAD_ON_KEYBOARD_OPEN =
            "pref_local_dictation_preload_on_keyboard_open";
    private static final String PREF_KEY_LOCAL_DICTATION_ENABLED = "pref_local_dictation_enabled";
    private static final String PREF_KEY_FORMAT_DICTATION = "pref_format_local_dictation";
    private static final String PREF_KEY_FORMATTER_MODEL = "pref_local_formatter_model";
    private static final String PREF_KEY_LAST_DICTATION_SOURCE = "pref_last_local_dictation_source";
    private static final String PREF_KEY_WAVE_COLOR = "pref_nemotron_wave_color";
    private static final String PREF_KEY_CUSTOM_DICTIONARY = "pref_local_dictation_dictionary";
    private static final String PREF_KEY_USE_SYSTEM_USER_DICTIONARY = "pref_local_use_system_user_dictionary";
    public static final String BACKEND_ADVANCED = "advanced";
    public static final String BACKEND_RAMBLER = "rambler";
    public static final boolean DEFAULT_ENABLED = true;
    public static final String DEFAULT_BACKEND = BACKEND_ADVANCED;

    enum WaveColor {
        THEME(R.string.gboard_patches_nemotron_wave_theme, 0),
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

        boolean usesThemeColor() {
            return argb == 0;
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

    static boolean localDictationEnabled(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_LOCAL_DICTATION_ENABLED, true);
    }

    static void setLocalDictationEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_LOCAL_DICTATION_ENABLED, enabled).commit();
    }

    static boolean prefersNemotron(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_PREFER_NEMOTRON, true);
    }

    static void setPrefersNemotron(Context context, boolean preferred) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_PREFER_NEMOTRON, preferred).apply();
    }

    static boolean holdMicLocalDictationEnabled(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_HOLD_MIC_LOCAL_DICTATION, false);
    }

    static void setHoldMicLocalDictationEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_HOLD_MIC_LOCAL_DICTATION, enabled).apply();
    }

    public static boolean preloadOnKeyboardOpen(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_PRELOAD_ON_KEYBOARD_OPEN, false);
    }

    static void setPreloadOnKeyboardOpen(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_PRELOAD_ON_KEYBOARD_OPEN, enabled).apply();
    }

    static boolean formatsLocalDictation(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_FORMAT_DICTATION, true);
    }

    static void setFormatsLocalDictation(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_FORMAT_DICTATION, enabled).apply();
    }

    static LocalDictationFormatter.Model formatterModel(Context context) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return LocalDictationFormatter.Model.LFM_350M;
        Object raw = prefs.getAll().get(PREF_KEY_FORMATTER_MODEL);
        return LocalDictationFormatter.Model.fromId(raw instanceof String stored ? stored : null);
    }

    static void setFormatterModel(Context context, LocalDictationFormatter.Model model) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null || model == null) return;
        prefs.edit().putString(PREF_KEY_FORMATTER_MODEL, model.id).apply();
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

    static boolean usesSystemUserDictionary(Context context) {
        return readBooleanStrict(preferences(context), PREF_KEY_USE_SYSTEM_USER_DICTIONARY, true);
    }

    static void setUsesSystemUserDictionary(Context context, boolean enabled) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return;
        prefs.edit().putBoolean(PREF_KEY_USE_SYSTEM_USER_DICTIONARY, enabled).commit();
    }

    static List<String> customDictionaryEntries(Context context) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return Collections.emptyList();
        Object raw = prefs.getAll().get(PREF_KEY_CUSTOM_DICTIONARY);
        if (!(raw instanceof String stored) || stored.trim().isEmpty()) {
            return Collections.emptyList();
        }
        Map<String, String> deduped = new LinkedHashMap<>();
        for (String line : stored.split("\\R")) {
            String normalized = LocalDictationDictionary.normalizeEntry(line);
            if (!normalized.isEmpty()) {
                deduped.put(normalized.toLowerCase(Locale.ROOT), normalized);
            }
        }
        return new ArrayList<>(deduped.values());
    }

    static boolean addCustomDictionaryEntry(Context context, String rawEntry) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null) return false;
        String normalized = LocalDictationDictionary.normalizeEntry(rawEntry);
        if (normalized.isEmpty()) return false;
        Map<String, String> updated = new LinkedHashMap<>();
        for (String existing : customDictionaryEntries(context)) {
            updated.put(existing.toLowerCase(Locale.ROOT), existing);
        }
        updated.put(normalized.toLowerCase(Locale.ROOT), normalized);
        return writeCustomDictionaryEntries(prefs, updated);
    }

    static boolean removeCustomDictionaryEntry(Context context, String entry) {
        SharedPreferences prefs = preferences(context);
        if (prefs == null || entry == null) return false;
        String normalized = LocalDictationDictionary.normalizeEntry(entry);
        if (normalized.isEmpty()) return false;
        Map<String, String> updated = new LinkedHashMap<>();
        for (String existing : customDictionaryEntries(context)) {
            updated.put(existing.toLowerCase(Locale.ROOT), existing);
        }
        if (updated.remove(normalized.toLowerCase(Locale.ROOT)) == null) {
            return false;
        }
        return writeCustomDictionaryEntries(prefs, updated);
    }

    private static boolean writeCustomDictionaryEntries(SharedPreferences prefs, Map<String, String> entries) {
        StringBuilder sb = new StringBuilder();
        for (String entry : entries.values()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(entry);
        }
        return prefs.edit().putString(PREF_KEY_CUSTOM_DICTIONARY, sb.toString()).commit();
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
