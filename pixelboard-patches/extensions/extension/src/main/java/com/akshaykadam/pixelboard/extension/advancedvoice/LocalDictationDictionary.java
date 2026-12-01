package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.content.Context;
import android.database.Cursor;
import android.provider.UserDictionary;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Custom and system user-dictionary support for offline dictation cleanup and LLM prompt biasing.
 */
final class LocalDictationDictionary {

    static final Snapshot EMPTY = new Snapshot(Collections.emptyList(), Collections.emptyList());

    private static final String TAG = "PixelBoardNemotron";
    private static final int MAX_PROMPT_TERMS = 24;
    private static final int MAX_SYSTEM_WORDS = 64;
    private static final Pattern ENTRY_MAPPING = Pattern.compile("^(.+?)\\s*(?:=>|->|=)\\s*(.+)$");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    static final class Replacement {
        final String source;
        final String target;
        final Pattern pattern;

        Replacement(String source, String target) {
            this.source = source;
            this.target = target;
            this.pattern = compileWholePhrasePattern(source);
        }
    }

    static final class Snapshot {
        final List<String> terms;
        final List<Replacement> replacements;

        Snapshot(List<String> terms, List<Replacement> replacements) {
            this.terms = Collections.unmodifiableList(terms);
            this.replacements = Collections.unmodifiableList(replacements);
        }

        boolean isEmpty() {
            return terms.isEmpty() && replacements.isEmpty();
        }

        String applyReplacements(String text) {
            if (text == null || text.isEmpty() || replacements.isEmpty()) {
                return text == null ? "" : text;
            }
            String updated = text;
            for (Replacement replacement : replacements) {
                if (replacement.pattern == null) {
                    continue;
                }
                updated = replacement.pattern.matcher(updated)
                        .replaceAll(Matcher.quoteReplacement(replacement.target));
            }
            return updated;
        }

        String promptHint() {
            if (terms.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder(
                    "\n- Vocabulario preferido del usuario (respeta exactamente estas grafías si aparecen o suenan parecido): ");
            int count = Math.min(terms.size(), MAX_PROMPT_TERMS);
            for (int i = 0; i < count; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(terms.get(i));
            }
            sb.append('.');
            return sb.toString();
        }
    }

    private LocalDictationDictionary() {}

    static Snapshot load(Context context) {
        if (context == null) {
            return EMPTY;
        }
        Context appContext = context.getApplicationContext();
        List<String> rawEntries = new ArrayList<>(GboardAdvancedVoiceSettings.customDictionaryEntries(appContext));
        if (GboardAdvancedVoiceSettings.usesSystemUserDictionary(appContext)) {
            readSystemUserDictionary(appContext, rawEntries);
        }
        return parse(rawEntries);
    }

    static Snapshot parse(List<String> rawEntries) {
        if (rawEntries == null || rawEntries.isEmpty()) {
            return EMPTY;
        }
        Map<String, Replacement> replacementMap = new LinkedHashMap<>();
        Map<String, String> termMap = new LinkedHashMap<>();
        for (String raw : rawEntries) {
            String normalized = normalizeEntry(raw);
            if (normalized.isEmpty()) {
                continue;
            }
            Matcher mapping = ENTRY_MAPPING.matcher(normalized);
            if (mapping.matches()) {
                String source = collapseSpaces(mapping.group(1));
                String target = collapseSpaces(mapping.group(2));
                if (!source.isEmpty() && !target.isEmpty()) {
                    replacementMap.put(source.toLowerCase(Locale.ROOT), new Replacement(source, target));
                    termMap.put(target.toLowerCase(Locale.ROOT), target);
                }
            } else {
                termMap.put(normalized.toLowerCase(Locale.ROOT), normalized);
            }
        }
        return new Snapshot(
                new ArrayList<>(termMap.values()),
                new ArrayList<>(replacementMap.values()));
    }

    static String normalizeEntry(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = collapseSpaces(raw);
        if (trimmed.isEmpty()) {
            return "";
        }
        Matcher mapping = ENTRY_MAPPING.matcher(trimmed);
        if (mapping.matches()) {
            String source = collapseSpaces(mapping.group(1));
            String target = collapseSpaces(mapping.group(2));
            if (source.isEmpty() || target.isEmpty()) {
                return "";
            }
            return source + " = " + target;
        }
        return trimmed;
    }

    static String formatEntryForDisplay(String raw) {
        String normalized = normalizeEntry(raw);
        if (normalized.isEmpty()) {
            return "";
        }
        Matcher mapping = ENTRY_MAPPING.matcher(normalized);
        if (mapping.matches()) {
            return collapseSpaces(mapping.group(1)) + " \u2192 " + collapseSpaces(mapping.group(2));
        }
        return normalized;
    }

    private static void readSystemUserDictionary(Context context, List<String> out) {
        Set<String> seen = new LinkedHashSet<>();
        String[] projection = new String[] {
                UserDictionary.Words.WORD,
                UserDictionary.Words.SHORTCUT
        };
        try (Cursor cursor = context.getContentResolver().query(
                UserDictionary.Words.CONTENT_URI,
                projection,
                null,
                null,
                UserDictionary.Words.FREQUENCY + " DESC")) {
            if (cursor == null) {
                return;
            }
            int wordIndex = cursor.getColumnIndex(UserDictionary.Words.WORD);
            int shortcutIndex = cursor.getColumnIndex(UserDictionary.Words.SHORTCUT);
            int count = 0;
            while (cursor.moveToNext() && count < MAX_SYSTEM_WORDS) {
                String word = wordIndex >= 0 ? collapseSpaces(cursor.getString(wordIndex)) : "";
                if (word.isEmpty()) {
                    continue;
                }
                String shortcut = shortcutIndex >= 0 ? collapseSpaces(cursor.getString(shortcutIndex)) : "";
                if (!shortcut.isEmpty() && !shortcut.equalsIgnoreCase(word)) {
                    String mapped = shortcut + " = " + word;
                    if (seen.add(mapped.toLowerCase(Locale.ROOT))) {
                        out.add(mapped);
                        count++;
                    }
                }
                if (seen.add(word.toLowerCase(Locale.ROOT))) {
                    out.add(word);
                    count++;
                }
            }
        } catch (SecurityException | IllegalArgumentException | IllegalStateException e) {
            Log.w(TAG, "Unable to read system UserDictionary", e);
        }
    }

    private static Pattern compileWholePhrasePattern(String source) {
        String[] parts = MULTI_SPACE.split(source.trim());
        if (parts.length == 0) {
            return null;
        }
        StringBuilder regex = new StringBuilder("(?iu)(?<![\\p{L}\\p{N}])");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                regex.append("\\s+");
            }
            regex.append(Pattern.quote(parts[i]));
        }
        regex.append("(?![\\p{L}\\p{N}])");
        return Pattern.compile(regex.toString());
    }

    private static String collapseSpaces(String value) {
        if (value == null) {
            return "";
        }
        return MULTI_SPACE.matcher(value.trim()).replaceAll(" ");
    }
}
