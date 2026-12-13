package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import com.akshaykadam.pixelboard.extension.R;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LocalDictationFormatter {
    static final long TIMEOUT_MS = 10_000;
    private static final long KEEP_WARM_MS = 60_000;
    private static final long CONSTRAINED_KEEP_WARM_MS = 15_000L;
    private static final long LARGE_MODEL_BYTES = 500_000_000L;
    private static final long CONSTRAINED_RAM_THRESHOLD_BYTES = 5_500_000_000L;
    private static final int MAX_INPUT_CHARS = 2_400;
    private static final String EDIT_SYSTEM =
            "Eres un corrector de dictado en español. Corrige el texto encerrado entre <<< y >>> y devuelve únicamente ese texto corregido, sin <<<, sin >>>, sin comillas y sin notas ni explicaciones. "
                    + "Conserva TODAS las palabras e ideas originales; nunca resumas, acortes, respondas ni agregues contenido nuevo. "
                    + "Corrige solo puntuación, tildes, mayúsculas, signos ¿ ¡ y errores obvios de transcripción, y elimina muletillas ('eh', 'este', 'estem') o repeticiones.";
    private static final String EDIT_FEW_SHOT =
            "<|im_start|>user\n<<<\nhola che te escribo para avisarte que mañana llego un poco mas tarde porque tengo que pasar por el banco antes\n>>><|im_end|>\n"
                    + "<|im_start|>assistant\nHola che, te escribo para avisarte que mañana llego un poco más tarde porque tengo que pasar por el banco antes.<|im_end|>\n"
                    + "<|im_start|>user\n<<<\neh este vamos a salir el sabado con los chicos queres venir vos tambien\n>>><|im_end|>\n"
                    + "<|im_start|>assistant\nVamos a salir el sábado con los chicos. ¿Querés venir vos también?<|im_end|>\n";
    private static final String DEFINITION_PROMPT =
            "Responde en español con una sola oración factual. Devuelve solo la definición.";
    private static final String EMOJIFY_SYSTEM =
            "Agrega emojis relevantes al texto en español. Conserva TODAS las palabras y líneas exactamente iguales, sin traducir, sin saludos y sin explicaciones. Devuelve SOLO el texto con emojis.";
    private static final String EMOJIFY_FEW_SHOT =
            "<|im_start|>user\nHoy salimos a festejar con amigos.<|im_end|>\n"
                    + "<|im_start|>assistant\nHoy salimos a festejar con amigos 🎉🥂.<|im_end|>\n"
                    + "<|im_start|>user\nLista de compras:\n- pan\n- leche\n- café<|im_end|>\n"
                    + "<|im_start|>assistant\nLista de compras: 🛒\n- pan 🍞\n- leche 🥛\n- café ☕<|im_end|>\n";
    private static final String TRANSLATE_SYSTEM =
            "Traduce el texto según la instrucción. Devuelve ÚNICAMENTE la traducción final, sin comillas extra ni explicaciones.";
    private static final String TRANSLATE_FEW_SHOT =
            "<|im_start|>user\nInstrucción: tradúcelo al inglés\nTexto:\nHola, nos vemos mañana.<|im_end|>\n"
                    + "<|im_start|>assistant\nHello, see you tomorrow.<|im_end|>\n";
    private static final String GENERAL_COMMAND_SYSTEM =
            "Eres un editor de texto en español. Aplica la instrucción al texto original y devuelve ÚNICAMENTE el texto final en español, sin saludos, sin comillas extra y sin explicaciones.";
    private static final String GENERAL_COMMAND_FEW_SHOT =
            "<|im_start|>user\nInstrucción: hazlo más formal\nTexto:\nche fijate si podes mandarme el archivo hoy<|im_end|>\n"
                    + "<|im_start|>assistant\nPor favor, ¿podría enviarme el archivo hoy? Muchas gracias.<|im_end|>\n"
                    + "<|im_start|>user\nInstrucción: corrígelo\nTexto:\nhola como estas manana paso por tu casa<|im_end|>\n"
                    + "<|im_start|>assistant\nHola, ¿cómo estás? Mañana paso por tu casa.<|im_end|>\n";
    private static final Pattern CODE_FENCE = Pattern.compile("^```[\\p{Alnum}_-]*\\s*(.*?)\\s*```$", Pattern.DOTALL);
    private static final Pattern COMMAND_PREFIX = Pattern.compile(
            "(?iu)^(?:(?:(?:ok(?:ay)?|sure|claro|por\\s+supuesto|perfecto|listo)[,!.:\\s]+)?(?:here(?:'s|\\s+is)\\s+[^\\n:]*|aqu[ií]\\s+(?:tienes|est[aá])\\s+[^\\n:]*|resultado|texto\\s+(?:final|editado|modificado|resultante))\\s*:?\\s*(?:\\r?\\n+)?)");
    private static final Pattern ECHOED_COMMAND_LABEL = Pattern.compile(
            "(?im)^\\s*(?:instruction|instrucci[oó]n|texto\\s+seleccionado)\\s*:");
    private static final Pattern ENGLISH_CHATTY_REPLY = Pattern.compile(
            "(?iu)^(?:ok(?:ay)?[,!\\s]|here(?:'s|\\s+is)\\b|sure[,!\\s]|i\\s+(?:added|updated|converted|changed)\\b)");
    private static final Pattern COMMAND_EMOJIFY_TRIGGER = Pattern.compile(
            "(?iu)\\b(?:emojis?|emoticon(?:es|os)?|emojif\\w*|caritas?|iconos?|íconos?)\\b");
    private static final Pattern COMMAND_REMOVE_WORD = Pattern.compile(
            "(?iu)\\b(?:quit\\w*|elimin\\w*|borr\\w*|sac\\w*|sin)\\b");
    private static final Pattern COMMAND_TRANSLATE_TRIGGER = Pattern.compile(
            "(?iu)\\b(?:traduc\\w*|trad[uú]c\\w*|en\\s+(?:ingl[eé]s|franc[eé]s|portugu[eé]s|alem[aá]n|italiano|espa[ñn]ol)|al\\s+(?:ingl[eé]s|franc[eé]s|portugu[eé]s|alem[aá]n|italiano|espa[ñn]ol))\\b");
    private static final Pattern COMMAND_STRIP_EMOJIS_TRIGGER = Pattern.compile(
            "(?iu)^(?:por\\s+favor\\s+)?(?:qu[ií]t[aá]|elimin[aá]|b[oó]rr[aá]|sac[aá])(?:le|me|los)?\\s+(?:todos\\s+)?(?:los\\s+)?emojis?[.!?\\s]*$");
    private static final Pattern COMMAND_DELETE = Pattern.compile(
            "(?iu)^(?:por\\s+favor\\s+)?(?:b[oó]rr[aá](?:lo|la|me)?|[eé]lim[ií]n[aá](?:lo|la|me)?|qu[ií]t[aá](?:lo|la|me)?)(?:\\s+(?:esto|todo|eso))?[.!?\\s]*$");
    private static final Pattern COMMAND_UPPER = Pattern.compile(
            "(?iu)^(?:por\\s+favor\\s+)?(?:p[aá]sa(?:lo|la)?\\s+a|p[oó]n(?:lo|la)?\\s+en|c[aá]mbia(?:lo|la)?\\s+a|todo\\s+en)\\s+may[uú]sculas[.!?\\s]*$");
    private static final Pattern COMMAND_LOWER = Pattern.compile(
            "(?iu)^(?:por\\s+favor\\s+)?(?:p[aá]sa(?:lo|la)?\\s+a|p[oó]n(?:lo|la)?\\s+en|c[aá]mbia(?:lo|la)?\\s+a|todo\\s+en)\\s+min[uú]sculas[.!?\\s]*$");
    private static final Pattern DICTATION_PREAMBLE = Pattern.compile(
            "(?iu)^\\s*(?:(?:esp[eé]rate|este|a\\s+ver|(?:estoy\\s+)?haciendo\\s+una\\s+prueba"
                    + "(?:\\s+nada\\s+m[aá]s)?)[\\s,.…:;]+)*"
                    + "(?:mant[eé]n|escribe|conserva)\\s+(?:solo\\s+)?lo\\s+que\\s+"
                    + "(?:te\\s+)?(?:voy\\s+a\\s+decir|diga)\\s+a\\s+partir\\s+de\\s+ahora"
                    + "[\\s,.…:;]+(?=\\S)");
    private static final Pattern LEADING_FILLERS = Pattern.compile(
            "(?iu)^(?:(?:eh+|em+|uh+|um+|mm+|este+m+|o\\s+sea|este\\s+bueno|este\\s+pues"
                    + "|este(?=\\s*[,…:;])|bueno(?=\\s*[,…:;])|pues(?=\\s*[,…:;]))[\\s,…:;]+)+(?=\\S)");
    private static final Pattern SENTENCE_START_FILLERS = Pattern.compile(
            "(?iu)([.!?]\\s+)(?:(?:eh+|em+|uh+|um+|mm+|este+m+|este\\s+bueno|este\\s+pues"
                    + "|este(?=\\s*[,…:;]))[\\s,…:;]+)+([\\p{L}\\p{M}])");
    private static final Pattern PARENTHETICAL_FILLER = Pattern.compile(
            "(?iu),\\s*(?:eh+|em+|uh+|um+|este+m+|este)\\s*,\\s*");
    private static final Pattern INLINE_HESITATION = Pattern.compile(
            "(?iu)(?:,\\s*|\\s+)(?:este+m+|eh{2,}|em{2,}|uh{2,}|um{2,}|m{3,})(?:\\s*,)?(?=\\s+\\S)");
    private static final Pattern MODEL_LABEL_PREFIX = Pattern.compile(
            "(?iu)^(?:(?:este|el|aqu[ií]\\s+tienes\\s+(?:el|la)?)\\s+)?(?:texto|dictado|resultado|versi[oó]n)"
                    + "\\s*(?:corregid[oa]|final|editad[oa])?\\s*:\\s*");
    private static final Pattern TOMORROW_AT_START = Pattern.compile("(?iu)^el\\s+d[ií]a\\s+de\\s+ma[ñn]ana\\b");
    private static final Pattern DEFINITION = Pattern.compile(
            "(?iu)(?:\\b(?:y\\s+)?aqu[ií]\\s+(?:di|dime|pon|escribe|agrega|incluye|explica)"
                    + "\\s+(?:qu[eé]\\s+(?:significa|es|son)|el significado de)\\s+|^\\s*define\\s+)"
                    + "(?=\\S)");
    private static final Pattern DEFINITION_END = Pattern.compile(
            "(?iu)[.!?,;:]\\s*|\\s+(?:y\\s+)?(?:luego|despu[eé]s)\\b\\s*");
    private static final Pattern NEXT_INSTRUCTION = Pattern.compile(
            "(?iu)^(?:(?:y\\s+)?(?:luego|despu[eé]s)\\s+)?(?:(?:di|pon|agrega|escribe)\\s+que\\s+)?");
    private static final Pattern LIST = Pattern.compile(
            "(?isu)(?:^\\s*|\\besto\\s+|\\b)"
                    + "(?:(?:p[oó]n(?:me)?l[oa]|pon[eé](?:me)?l[oa]"
                    + "|(?:cre[aá]|haz|hac[eé]|arm[aá]|escrib[eií]|pon[eé]?|redact[aá]|anot[aá]|agreg[aá]|a[ñn]ad[eií]|hacer)(?:me)?"
                    + "|hacemos|hagamos)\\s+(?:(?:como|en)\\s+)?(?:una\\s+)?lista\\b"
                    + "(?:\\s+(?:de|con|que\\s+(?:tenga|incluya|contenga))\\b)?"
                    + "|(?:una\\s+)?lista\\s+(?:de|con|que\\s+(?:tenga|incluya|contenga))\\b"
                    + "|(?:una\\s+)?lista\\s*:)"
                    + "[\\s,:]+((?:[^.!?]|\\.(?!\\s|$))+)(?:[.!?]+(?:\\s+(.*)|$))?$");
    private static final Pattern NEGATED_LIST_PREFIX = Pattern.compile(
            "(?iu)(?:^|\\s)(?:no|ni|sin|nunca)\\s*$");
    private static final Pattern SPOKEN_EXTENSION = Pattern.compile(
            "(?iu)\\b([\\p{L}\\p{M}\\d_-]+)\\s+puntos?\\s+"
                    + "(txt|pdf|png|jpe?g|webp|gif|svg|mp3|mp4|wav|docx?|xlsx?|pptx?|csv|json|xml|ya?ml|html?|css|js|ts|py|java|kt|cpp|apkm?|zip|rar|tar|gz|md|exe|sh|ps1|com|org|net|edu|gov|io|dev|app|ai|es|ar|mx|co|cl|pe)\\b");
    private static final Pattern SPOKEN_EMAIL_AT = Pattern.compile(
            "(?iu)\\b([\\p{L}\\p{M}\\d._+-]+)\\s+arroba\\s+([\\p{L}\\p{M}\\d.-]+\\.[a-z]{2,5})\\b");
    private static final String QUANTITY =
            "(?:un|una|uno|unos|unas|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|\\d+)";
    private static final String MEASUREMENT = QUANTITY
            + "\\s+(?:kilos?|kilogramos?|gramos?|miligramos?|litros?|mililitros?)\\s+de\\s+";
    private static final String MEASURED_ITEM = "[\\p{L}\\p{M}]+"
            + "(?:\\s+(?!" + QUANTITY + "\\b)[\\p{L}\\p{M}]+){0,5}?";
    private static final String SPEECH_BREAK = "(?:\\s*[,;]\\s*|\\s+)";
    private static final String CORRECTION_CUE = "(?:perd[oó]n|quise\\s+decir|digo)";
    private static final Pattern CORRECTION_BEFORE = Pattern.compile(
            "(?iu)\\b" + MEASUREMENT + "(" + MEASURED_ITEM + ")" + SPEECH_BREAK
                    + CORRECTION_CUE + SPEECH_BREAK + "(" + MEASUREMENT + "\\1)\\b");
    private static final Pattern CORRECTION_AFTER = Pattern.compile(
            "(?iu)\\b" + MEASUREMENT + "(" + MEASURED_ITEM + ")" + SPEECH_BREAK
                    + "(" + MEASUREMENT + "\\1)\\b" + SPEECH_BREAK + CORRECTION_CUE
                    + "(?=\\s*(?:$|[.!?,;:]|(?:y\\s+)?" + QUANTITY + "\\b))");
    private static final Pattern LIST_SEPARATOR = Pattern.compile(
            "(?iu)(?:,(?!\\d)|(?<!\\d),|[;\\n]+)\\s*(?:y\\s+)?"
                    + "|(?<!\\bde)(?<!\\bcon)\\s+(?:y\\s+)?(?=" + MEASUREMENT
                    + ")|\\s+y\\s+(?=[^,;\\n]+$)");
    private static final Pattern WORD = Pattern.compile(
            "[+−-]?\\d+(?:[.,:/]\\d+)*%?|[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*");
    private static final Pattern LETTER_WORD = Pattern.compile("[\\p{L}\\p{M}]+");
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Set<String> FILLERS = new HashSet<>(Arrays.asList(
            "eh", "ehh", "em", "emm", "uh", "um", "mm", "mmm",
            "este", "estem", "pues", "aja", "bueno"));
    private static final String[] CHATTY_PREAMBLES = {
            "aqui tienes",
            "texto corregido",
            "dictado corregido",
            "claro,",
            "por supuesto",
            "lo siento",
            "no puedo",
            "sure,",
            "here is",
            "i cannot"
    };
    private static final ScheduledThreadPoolExecutor WORKER = new ScheduledThreadPoolExecutor(
            1, task -> new Thread(task, "PixelBoard dictation formatter"));

    static {
        WORKER.setRemoveOnCancelPolicy(true);
    }

    private static boolean libraryUnavailable;
    private static long handle;
    private static String loadedPath;
    private static int loadedContextSize;
    private static ScheduledFuture<?> release;
    private static volatile long lastKeyboardOpenWarmUpAtMs;

    enum Model {
        LFM_350M(
                "lfm2.5-350m",
                "LFM2.5-350M-Q4_0.gguf",
                219_309_792L,
                "https://huggingface.co/LiquidAI/LFM2.5-350M-GGUF/resolve/"
                        + "657e078c94084481950a2d555a941481f715536b/LFM2.5-350M-Q4_0.gguf",
                "85e32858daafad55b7bcd6b97a1343ee0661188e8036f9862d14d6b563142f50",
                R.string.gboard_patches_local_formatter_model_lfm_350m,
                R.string.gboard_patches_local_formatter_model_lfm_350m_summary,
                Source.LFM,
                10_000L),
        LFM_1_2B(
                "lfm2.5-1.2b",
                "LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
                730_895_168L,
                "https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF/resolve/"
                        + "8ed288026e23958ad9dfa92d53ed773a8eee7125/LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
                "b1b3de114215d9507409a662a501a631095a479a419584e8a2ded6304b19b4f5",
                R.string.gboard_patches_local_formatter_model_lfm_1_2b,
                R.string.gboard_patches_local_formatter_model_lfm_1_2b_summary,
                Source.LFM_1_2B,
                14_000L),
        QWEN_1_5B(
                "qwen2.5-1.5b",
                "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                1_117_320_736L,
                "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/"
                        + "91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
                R.string.gboard_patches_local_formatter_model_qwen_1_5b,
                R.string.gboard_patches_local_formatter_model_qwen_1_5b_summary,
                Source.QWEN_1_5B,
                16_000L);

        final String id;
        final String fileName;
        final long bytes;
        final String url;
        final String sha256;
        final int label;
        final int summary;
        final Source source;
        final long timeoutMs;

        Model(String id, String fileName, long bytes, String url, String sha256,
                int label, int summary, Source source, long timeoutMs) {
            this.id = id;
            this.fileName = fileName;
            this.bytes = bytes;
            this.url = url;
            this.sha256 = sha256;
            this.label = label;
            this.summary = summary;
            this.source = source;
            this.timeoutMs = timeoutMs;
        }

        File file(Context context) {
            return new File(context.getFilesDir(), fileName);
        }

        File partFile(Context context) {
            return new File(context.getFilesDir(), fileName + ".part");
        }

        static Model fromId(String id) {
            if (id != null) {
                for (Model candidate : values()) {
                    if (candidate.id.equals(id)) return candidate;
                }
            }
            return LFM_350M;
        }
    }

    enum CommandKind {
        EMOJIFY,
        TRANSLATE,
        GENERAL
    }

    enum Source {
        LFM(R.string.gboard_patches_local_formatter_source_lfm),
        LFM_1_2B(R.string.gboard_patches_local_formatter_source_lfm_1_2b),
        QWEN_1_5B(R.string.gboard_patches_local_formatter_source_qwen_1_5b),
        RULES(R.string.gboard_patches_local_formatter_source_rules),
        RAW(R.string.gboard_patches_local_formatter_source_raw);

        final int label;

        Source(int label) {
            this.label = label;
        }
    }

    static final class Result {
        final String text;
        final Source source;

        Result(String text, Source source) {
            this.text = text;
            this.source = source;
        }
    }

    private LocalDictationFormatter() {
    }

    static boolean isConstrainedRam(Context context) {
        if (context == null) return false;
        try {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            if (am == null) return false;
            ActivityManager.MemoryInfo memInfo = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(memInfo);
            return memInfo.totalMem > 0L && memInfo.totalMem <= CONSTRAINED_RAM_THRESHOLD_BYTES;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isLargeModelActive(Context context) {
        Model active = activeModel(context);
        return active != null && active.bytes >= LARGE_MODEL_BYTES;
    }

    static Model selectedModel(Context context) {
        return GboardAdvancedVoiceSettings.formatterModel(context);
    }

    static Model activeModel(Context context) {
        if (context == null) return null;
        Model selected = selectedModel(context);
        if (installed(context, selected)) return selected;
        for (Model candidate : Model.values()) {
            if (installed(context, candidate)) return candidate;
        }
        return null;
    }

    static long timeoutMs(Context context) {
        Model active = activeModel(context);
        if (active == null) return TIMEOUT_MS;
        if (isConstrainedRam(context)) {
            if (active == Model.LFM_1_2B) return 22_000L;
            if (active == Model.QWEN_1_5B) return 24_000L;
        }
        return active.timeoutMs;
    }

    static long commandTimeoutMs(Context context) {
        Model active = activeModel(context);
        boolean constrained = isConstrainedRam(context);
        if (active == Model.QWEN_1_5B) {
            return constrained ? 30_000L : 26_000L;
        }
        if (active == Model.LFM_1_2B) {
            return constrained ? 28_000L : 24_000L;
        }
        return 18_000L;
    }

    static boolean installed(Context context) {
        return activeModel(context) != null;
    }

    static boolean installed(Context context, Model model) {
        return context != null && model != null && model.file(context).length() == model.bytes;
    }

    static long storageBytes(Context context, Model model) {
        if (context == null || model == null) return 0L;
        return model.file(context).length() + model.partFile(context).length();
    }

    static boolean enabled(Context context) {
        return GboardAdvancedVoiceSettings.formatsLocalDictation(context);
    }

    static void install(Context context, Nemotron.Progress progress) throws IOException {
        install(context, selectedModel(context), progress);
    }

    static void install(Context context, Model model, Nemotron.Progress progress) throws IOException {
        if (context == null || model == null) return;
        if (!installed(context, model)) {
            Nemotron.download(model.file(context), model.url, model.bytes, model.sha256,
                    0, model.bytes, progress);
        }
    }

    static boolean deleteModel(Context context, Model model) {
        if (context == null || model == null) return false;
        Context appContext = context.getApplicationContext();
        File target = model.file(appContext);
        File part = model.partFile(appContext);
        String targetPath = target.getAbsolutePath();
        try {
            WORKER.submit(() -> {
                if (targetPath.equals(loadedPath)) {
                    releaseHandle();
                }
            }).get(2, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException | TimeoutException error) {
            Log.w("PixelBoardNemotron", "Timed out releasing handle before deleting " + model.id, error);
        }
        boolean deleted = deleteFileIfExists(target) & deleteFileIfExists(part);
        if (deleted && GboardAdvancedVoiceSettings.formatterModel(appContext) == model) {
            for (Model candidate : Model.values()) {
                if (candidate != model && installed(appContext, candidate)) {
                    GboardAdvancedVoiceSettings.setFormatterModel(appContext, candidate);
                    break;
                }
            }
        }
        Log.i("PixelBoardNemotron", "Deleted model " + model.id + " ok=" + deleted);
        return deleted;
    }

    private static boolean deleteFileIfExists(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        try {
            Files.deleteIfExists(file.toPath());
            return !file.exists();
        } catch (IOException | SecurityException error) {
            return file.delete() || !file.exists();
        }
    }

    static String formatStorageSize(long bytes) {
        if (bytes <= 0L) return "0 MB";
        if (bytes < 1_000_000L) return "< 1 MB";
        if (bytes < 1_000_000_000L) return Math.round(bytes / 1_000_000.0) + " MB";
        return String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0);
    }

    public static void warmUpOnKeyboardOpen(Context context) {
        if (context == null) return;
        Context appContext = context.getApplicationContext();
        if (!GboardAdvancedVoiceSettings.localDictationEnabled(appContext)
                || !GboardAdvancedVoiceSettings.preloadOnKeyboardOpen(appContext)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastKeyboardOpenWarmUpAtMs < 5_000L) {
            return;
        }
        lastKeyboardOpenWarmUpAtMs = now;
        warmUp(appContext);
    }

    static void warmUp(Context context) {
        if (!enabled(context)) return;
        Model active = activeModel(context);
        if (active == null) return;
        if (isConstrainedRam(context) && active.bytes >= LARGE_MODEL_BYTES) {
            return;
        }
        String path = active.file(context).getAbsolutePath();
        WORKER.execute(() -> {
            if (installed(context, active) && load(path, 1024)) {
                scheduleRelease(context);
            }
        });
    }

    static void releaseModelAsync() {
        WORKER.execute(LocalDictationFormatter::releaseHandle);
    }

    static String prepare(Context context, String transcript) {
        if (transcript.length() > MAX_INPUT_CHARS || !enabled(context)) return null;
        return cleanDictation(transcript, LocalDictationDictionary.load(context));
    }

    static String cleanDictation(String transcript) {
        return cleanDictation(transcript, LocalDictationDictionary.EMPTY);
    }

    static String cleanDictation(String transcript, LocalDictationDictionary.Snapshot dictionary) {
        String content = DICTATION_PREAMBLE.matcher(transcript).replaceFirst("").trim();
        content = LEADING_FILLERS.matcher(content).replaceFirst("").trim();
        content = stripSentenceStartFillers(content);
        content = PARENTHETICAL_FILLER.matcher(content).replaceAll(" ");
        content = INLINE_HESITATION.matcher(content).replaceAll("");
        content = collapseImmediateRepeats(content);
        content = normalizeSpokenTechnicalTokens(content);
        if (dictionary != null && !dictionary.isEmpty()) {
            content = dictionary.applyReplacements(content);
        }
        content = TOMORROW_AT_START.matcher(content).replaceFirst("Mañana");
        content = CORRECTION_BEFORE.matcher(content).replaceAll("$2");
        return CORRECTION_AFTER.matcher(content).replaceAll("$2");
    }

    private static String normalizeSpokenTechnicalTokens(String text) {
        Matcher ext = SPOKEN_EXTENSION.matcher(text);
        if (ext.find()) {
            StringBuffer out = new StringBuffer(text.length());
            do {
                String prefix = smallSpanishNumber(ext.group(1));
                if (prefix == null) prefix = ext.group(1);
                String replacement = prefix + "." + ext.group(2).toLowerCase(Locale.ROOT);
                ext.appendReplacement(out, Matcher.quoteReplacement(replacement));
            } while (ext.find());
            ext.appendTail(out);
            text = out.toString();
        }
        Matcher email = SPOKEN_EMAIL_AT.matcher(text);
        if (!email.find()) return text;
        StringBuffer out = new StringBuffer(text.length());
        do {
            String replacement = email.group(1) + "@" + email.group(2).toLowerCase(Locale.ROOT);
            email.appendReplacement(out, Matcher.quoteReplacement(replacement));
        } while (email.find());
        email.appendTail(out);
        return out.toString();
    }

    private static String smallSpanishNumber(String word) {
        if (word == null) return null;
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "cero" -> "0";
            case "uno", "una" -> "1";
            case "dos" -> "2";
            case "tres" -> "3";
            case "cuatro" -> "4";
            case "cinco" -> "5";
            case "seis" -> "6";
            case "siete" -> "7";
            case "ocho" -> "8";
            case "nueve" -> "9";
            case "diez" -> "10";
            default -> null;
        };
    }

    private static String stripSentenceStartFillers(String text) {
        Matcher matcher = SENTENCE_START_FILLERS.matcher(text);
        if (!matcher.find()) return text;
        StringBuffer out = new StringBuffer(text.length());
        do {
            String replacement = matcher.group(1) + matcher.group(2).toUpperCase(Locale.ROOT);
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        } while (matcher.find());
        matcher.appendTail(out);
        return out.toString();
    }

    private static String collapseImmediateRepeats(String text) {
        Matcher matcher = LETTER_WORD.matcher(text);
        if (!matcher.find()) return text;
        StringBuilder out = new StringBuilder(text.length());
        int cursor = 0;
        String prevNorm = null;
        int prevEnd = -1;
        do {
            int start = matcher.start();
            int end = matcher.end();
            String norm = stripAccents(matcher.group().toLowerCase(Locale.ROOT));
            if (prevNorm != null && norm.equals(prevNorm) && start > prevEnd
                    && isAllWhitespace(text, prevEnd, start)) {
                out.append(text, cursor, prevEnd);
                cursor = end;
                prevEnd = end;
            } else {
                out.append(text, cursor, end);
                cursor = end;
                prevNorm = norm;
                prevEnd = end;
            }
        } while (matcher.find());
        out.append(text, cursor, text.length());
        return out.toString();
    }

    private static boolean isAllWhitespace(String text, int start, int end) {
        for (int index = start; index < end; index++) {
            if (!Character.isWhitespace(text.charAt(index))) return false;
        }
        return true;
    }

    static Result basicFormat(String transcript) {
        return formatText(transcript, 0, false);
    }

    static Future<?> format(Context context, String transcript, Consumer<Result> callback) {
        Model active = activeModel(context);
        String path = active == null ? null : active.file(context).getAbsolutePath();
        Source lfmSource = active == null ? Source.LFM : active.source;
        String modelId = active == null ? "none" : active.id;
        boolean constrained = isConstrainedRam(context);
        long startedAt = SystemClock.elapsedRealtime();
        long deadline = startedAt + timeoutMs(context);
        return WORKER.submit(() -> {
            Result result;
            String lfmState = "not_run";
            String lfmDetail = "";
            int outWords = 0;
            long loadMs = 0L;
            long genMs = 0L;
            boolean loaded = false;
            try {
                boolean isInstalled = active != null && installed(context, active);
                boolean useLfm = false;
                if (!isInstalled) {
                    lfmState = "not_installed";
                } else if (SystemClock.elapsedRealtime() >= deadline) {
                    lfmState = "timeout";
                } else {
                    long loadStart = SystemClock.elapsedRealtime();
                    loaded = load(path, 1024);
                    loadMs = SystemClock.elapsedRealtime() - loadStart;
                    if (!loaded) {
                        lfmState = "load_failed";
                    } else {
                        useLfm = true;
                    }
                }
                int remaining = (int) Math.max(0, deadline - SystemClock.elapsedRealtime());
                if (useLfm && remaining <= 0) {
                    useLfm = false;
                    lfmState = "timeout";
                }
                long genStart = SystemClock.elapsedRealtime();
                FormatOutcome outcome = formatTextWithReason(
                        transcript, remaining, useLfm, lfmState, lfmSource,
                        EDIT_SYSTEM + LocalDictationDictionary.load(context).promptHint());
                genMs = SystemClock.elapsedRealtime() - genStart;
                result = outcome.result;
                lfmState = outcome.reason;
                lfmDetail = outcome.detail;
                outWords = tokenize(result.text).size();
            } catch (RuntimeException error) {
                Log.w("PixelBoardNemotron", "Local formatting failed", error);
                result = basicFormat(transcript);
                lfmState = "exception";
                outWords = tokenize(result.text).size();
            } finally {
                if (loaded) {
                    if (constrained && active != null && active.bytes >= LARGE_MODEL_BYTES) {
                        releaseHandle();
                    } else {
                        scheduleRelease(context);
                    }
                }
            }
            Log.i("PixelBoardNemotron",
                    "Local format model=" + modelId
                            + " source=" + result.source
                            + " state=" + lfmState + lfmDetail
                            + " inWords=" + tokenize(transcript).size()
                            + " outWords=" + outWords
                            + " loadMs=" + loadMs
                            + " genMs=" + genMs
                            + " ms=" + (SystemClock.elapsedRealtime() - startedAt));
            callback.accept(result);
        });
    }

    static CommandKind classifySelectionCommand(String instruction) {
        if (instruction == null) return CommandKind.GENERAL;
        String trimmed = instruction.trim();
        if (trimmed.isEmpty()) return CommandKind.GENERAL;
        if (COMMAND_EMOJIFY_TRIGGER.matcher(trimmed).find()
                && !COMMAND_REMOVE_WORD.matcher(trimmed).find()) {
            return CommandKind.EMOJIFY;
        }
        if (COMMAND_TRANSLATE_TRIGGER.matcher(trimmed).find()) {
            return CommandKind.TRANSLATE;
        }
        return CommandKind.GENERAL;
    }

    static Result commandFallbackResult(String selectedText, String instruction) {
        String safeSelected = selectedText == null ? "" : selectedText;
        if (classifySelectionCommand(instruction) == CommandKind.EMOJIFY) {
            return new Result(addBasicSpanishEmojis(safeSelected), Source.RULES);
        }
        return new Result(safeSelected, Source.RULES);
    }

    static Future<?> formatSelectedTextCommand(
            Context context, String selectedText, String instruction, Consumer<Result> callback) {
        String safeSelected = selectedText == null ? "" : selectedText;
        String safeInstruction = instruction == null ? "" : instruction.trim();
        Result deterministic = applyDeterministicSelectionCommand(safeSelected, safeInstruction);
        if (deterministic != null) {
            return WORKER.submit(() -> callback.accept(deterministic));
        }
        CommandKind kind = classifySelectionCommand(safeInstruction);
        Model active = activeModel(context);
        String path = active == null ? null : active.file(context).getAbsolutePath();
        Source lfmSource = active == null ? Source.LFM : active.source;
        String modelId = active == null ? "none" : active.id;
        boolean constrained = isConstrainedRam(context);
        long startedAt = SystemClock.elapsedRealtime();
        long budgetMs = commandTimeoutMs(context);
        long deadline = startedAt + budgetMs;
        return WORKER.submit(() -> {
            Result result = new Result(safeSelected, Source.RULES);
            String state = "not_run";
            long loadMs = 0L;
            long genMs = 0L;
            boolean loaded = false;
            try {
                if (active == null || !installed(context, active) || safeSelected.length() > MAX_INPUT_CHARS) {
                    state = active == null ? "no_model" : "skipped";
                    if (kind == CommandKind.EMOJIFY && safeSelected.length() <= MAX_INPUT_CHARS) {
                        result = new Result(addBasicSpanishEmojis(safeSelected), Source.RULES);
                        state = "rules_emoji_fallback";
                    }
                } else {
                    long loadStart = SystemClock.elapsedRealtime();
                    loaded = load(path, 1024);
                    loadMs = SystemClock.elapsedRealtime() - loadStart;
                    int remaining = (int) Math.max(0, deadline - SystemClock.elapsedRealtime());
                    if (!loaded) {
                        state = "load_failed";
                    } else if (remaining <= 0) {
                        state = "timeout";
                    } else {
                        String dictHint = LocalDictationDictionary.load(context).promptHint();
                        String systemPrompt;
                        String fewShot;
                        String userInput;
                        String cleanSelected = safeSelected.replace("<<<", "").replace(">>>", "");
                        if (kind == CommandKind.EMOJIFY) {
                            systemPrompt = EMOJIFY_SYSTEM + dictHint;
                            fewShot = EMOJIFY_FEW_SHOT;
                            userInput = cleanSelected;
                        } else if (kind == CommandKind.TRANSLATE) {
                            systemPrompt = TRANSLATE_SYSTEM + dictHint;
                            fewShot = TRANSLATE_FEW_SHOT;
                            userInput = "Instrucción: " + safeInstruction + "\nTexto:\n" + cleanSelected;
                        } else {
                            systemPrompt = GENERAL_COMMAND_SYSTEM + dictHint;
                            fewShot = GENERAL_COMMAND_FEW_SHOT;
                            userInput = "Instrucción: " + safeInstruction + "\nTexto:\n" + cleanSelected;
                        }
                        long genStart = SystemClock.elapsedRealtime();
                        String raw = complete(systemPrompt, fewShot, userInput, remaining);
                        genMs = SystemClock.elapsedRealtime() - genStart;
                        String validated = validateSelectionCommandOutput(kind, safeSelected, raw);
                        if (validated != null && !validated.isEmpty()) {
                            result = new Result(validated, lfmSource);
                            state = "ok_command";
                        } else if (kind == CommandKind.EMOJIFY) {
                            result = new Result(addBasicSpanishEmojis(safeSelected), Source.RULES);
                            state = "rules_emoji_fallback";
                        } else {
                            state = raw == null || raw.isEmpty() ? "empty_or_timeout" : "rejected";
                        }
                    }
                    if (!"ok_command".equals(state) && kind == CommandKind.EMOJIFY
                            && !"rules_emoji_fallback".equals(state)) {
                        result = new Result(addBasicSpanishEmojis(safeSelected), Source.RULES);
                        state = "rules_emoji_fallback";
                    }
                }
            } catch (RuntimeException error) {
                Log.w("PixelBoardNemotron", "Local selection command failed", error);
                state = "exception";
                if (kind == CommandKind.EMOJIFY) {
                    result = new Result(addBasicSpanishEmojis(safeSelected), Source.RULES);
                    state = "rules_emoji_fallback";
                }
            } finally {
                if (loaded) {
                    if (constrained && active != null && active.bytes >= LARGE_MODEL_BYTES) {
                        releaseHandle();
                    } else {
                        scheduleRelease(context);
                    }
                }
            }
            Log.i("PixelBoardNemotron",
                    "Local command model=" + modelId
                            + " kind=" + kind
                            + " source=" + result.source
                            + " state=" + state
                            + " selWords=" + tokenize(safeSelected).size()
                            + " cmdWords=" + tokenize(safeInstruction).size()
                            + " outWords=" + tokenize(result.text).size()
                            + " loadMs=" + loadMs
                            + " genMs=" + genMs
                            + " ms=" + (SystemClock.elapsedRealtime() - startedAt));
            callback.accept(result);
        });
    }

    static Result applyDeterministicSelectionCommand(String selectedText, String instruction) {
        if (selectedText == null || instruction == null) {
            return null;
        }
        String trimmed = instruction.trim();
        if (COMMAND_STRIP_EMOJIS_TRIGGER.matcher(trimmed).matches()) {
            return new Result(stripEmojis(selectedText), Source.RULES);
        }
        if (COMMAND_DELETE.matcher(trimmed).matches()) {
            return new Result("", Source.RULES);
        }
        if (COMMAND_UPPER.matcher(trimmed).matches()) {
            return new Result(selectedText.toUpperCase(Locale.getDefault()), Source.RULES);
        }
        if (COMMAND_LOWER.matcher(trimmed).matches()) {
            return new Result(selectedText.toLowerCase(Locale.getDefault()), Source.RULES);
        }
        return null;
    }

    static String cleanSelectionCommandOutput(String rawOutput) {
        if (rawOutput == null) {
            return null;
        }
        String cleaned = rawOutput.trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        cleaned = stripOuterQuotesIfAdded("", cleaned);
        cleaned = COMMAND_PREFIX.matcher(cleaned).replaceFirst("").trim();
        Matcher fence = CODE_FENCE.matcher(cleaned);
        if (fence.matches()) {
            cleaned = fence.group(1).trim();
        }
        if (cleaned.startsWith("<<<")) {
            cleaned = cleaned.substring(3).trim();
        }
        if (cleaned.endsWith(">>>")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3).trim();
        }
        cleaned = COMMAND_PREFIX.matcher(cleaned).replaceFirst("").trim();
        cleaned = stripOuterQuotesIfAdded("", cleaned);
        if (cleaned.startsWith("<<<")) {
            cleaned = cleaned.substring(3).trim();
        }
        if (cleaned.endsWith(">>>")) {
            cleaned = cleaned.substring(0, cleaned.length() - 3).trim();
        }
        if (cleaned.isEmpty() || ECHOED_COMMAND_LABEL.matcher(cleaned).find()) {
            return null;
        }
        String lower = stripAccents(cleaned.toLowerCase(Locale.ROOT));
        for (String refusal : new String[]{
                "lo siento", "no puedo", "i cannot", "sorry,", "como modelo de lenguaje", "as an ai"}) {
            if (lower.startsWith(refusal)) {
                return null;
            }
        }
        return cleaned;
    }

    static String validateSelectionCommandOutput(CommandKind kind, String selectedText, String rawOutput) {
        String cleaned = cleanSelectionCommandOutput(rawOutput);
        if (cleaned == null || cleaned.isEmpty()) {
            return null;
        }
        if (kind == CommandKind.EMOJIFY) {
            if (!containsEmoji(cleaned)) {
                return null;
            }
            List<String> inTokens = tokenize(selectedText == null ? "" : selectedText);
            List<String> outTokens = tokenize(cleaned);
            if (!inTokens.isEmpty()) {
                int lcs = lcsLength(inTokens, outTokens);
                int minPreserve = (int) Math.ceil(inTokens.size() * 0.70);
                int maxOut = inTokens.size() + Math.max(3, inTokens.size() / 4);
                if (lcs < minPreserve || outTokens.size() > maxOut) {
                    return null;
                }
            }
            return cleaned;
        }
        if (kind == CommandKind.GENERAL) {
            List<String> inTokens = tokenize(selectedText == null ? "" : selectedText);
            if (inTokens.size() >= 3 && ENGLISH_CHATTY_REPLY.matcher(cleaned.trim()).find()) {
                return null;
            }
        }
        return cleaned;
    }

    static boolean isEmojiCodePoint(int cp) {
        return (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x2300 && cp <= 0x23FF)
                || cp == 0x2B50
                || cp == 0x2B55
                || cp == 0x203C
                || cp == 0x2049
                || cp == 0x2139
                || (cp >= 0x2194 && cp <= 0x21AA)
                || (cp >= 0x25AA && cp <= 0x25FE)
                || (cp >= 0x2934 && cp <= 0x2935)
                || (cp >= 0x3030 && cp <= 0x3299);
    }

    static boolean containsEmoji(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (isEmojiCodePoint(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    static String stripEmojis(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            int count = Character.charCount(cp);
            if (isEmojiCodePoint(cp) || cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D || cp == 0x20E3) {
                i += count;
                continue;
            }
            out.appendCodePoint(cp);
            i += count;
        }
        return out.toString()
                .replaceAll("[ \\t]{2,}", " ")
                .replaceAll("[ \\t]+(\\r?\\n)", "$1")
                .replaceAll("(\\r?\\n)[ \\t]+", "$1")
                .replaceAll("[ \\t]+([,.;:!?])", "$1")
                .trim();
    }

    static String addBasicSpanishEmojis(String text) {
        if (text == null || text.isEmpty()) return "";
        String[] lines = text.split("\\n", -1);
        StringBuilder out = new StringBuilder(text.length() + lines.length * 4);
        boolean anyAdded = false;
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) out.append('\n');
            String line = lines[i];
            if (line.trim().isEmpty() || containsEmoji(line)) {
                out.append(line);
                continue;
            }
            String emoji = emojiForLine(line);
            if (emoji != null) {
                out.append(appendEmojiToLine(line, emoji));
                anyAdded = true;
            } else {
                out.append(line);
            }
        }
        if (!anyAdded && lines.length == 1 && !lines[0].trim().isEmpty()) {
            return appendEmojiToLine(lines[0], "✨");
        }
        return out.toString();
    }

    private static String appendEmojiToLine(String line, String emoji) {
        String trimmedRight = line.replaceFirst("[ \\t]+$", "");
        int trailingPunctStart = trimmedRight.length();
        while (trailingPunctStart > 0) {
            char c = trimmedRight.charAt(trailingPunctStart - 1);
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                trailingPunctStart--;
            } else {
                break;
            }
        }
        if (trailingPunctStart < trimmedRight.length()) {
            return trimmedRight.substring(0, trailingPunctStart)
                    + " " + emoji
                    + trimmedRight.substring(trailingPunctStart);
        }
        return trimmedRight + " " + emoji;
    }

    private static String emojiForLine(String line) {
        for (String token : tokenize(line)) {
            String emoji = emojiForToken(token);
            if (emoji != null) {
                return emoji;
            }
        }
        return null;
    }

    private static String emojiForToken(String token) {
        return switch (token) {
            case "huevo", "huevos" -> "🥚";
            case "harina", "trigo", "avena" -> "🌾";
            case "cacao", "chocolate" -> "🍫";
            case "leche" -> "🥛";
            case "pan" -> "🍞";
            case "cafe" -> "☕";
            case "aceite", "oliva" -> "🫒";
            case "arroz" -> "🍚";
            case "agua" -> "💧";
            case "fruta", "frutas", "manzana", "manzanas" -> "🍎";
            case "platano", "platanos", "banana", "bananas" -> "🍌";
            case "naranja", "naranjas" -> "🍊";
            case "queso" -> "🧀";
            case "carne", "pollo" -> "🍗";
            case "pescado", "atun" -> "🐟";
            case "azucar", "dulce", "dulces" -> "🍬";
            case "sal" -> "🧂";
            case "tomate", "tomates" -> "🍅";
            case "papa", "papas", "patata", "patatas" -> "🥔";
            case "verdura", "verduras", "ensalada" -> "🥗";
            case "pizza" -> "🍕";
            case "hamburguesa" -> "🍔";
            case "taco", "tacos" -> "🌮";
            case "pastel", "torta" -> "🎂";
            case "cerveza", "birra" -> "🍺";
            case "vino" -> "🍷";
            case "prueba", "test", "experimento" -> "🧪";
            case "local", "offline", "celular", "telefono", "movil" -> "📱";
            case "funcionando", "funciona", "listo", "ok", "correcto" -> "✅";
            case "lista", "compras", "super", "supermercado" -> "🛒";
            case "trabajo", "oficina", "proyecto", "informe" -> "💼";
            case "reunion", "junta", "calendario", "cita" -> "📅";
            case "casa", "hogar", "depto", "departamento" -> "🏠";
            case "dinero", "banco", "pago", "pagar", "plata" -> "💰";
            case "coche", "auto", "carro", "manejar" -> "🚗";
            case "avion", "viaje", "viajar", "vuelo" -> "✈️";
            case "musica", "cancion", "cantar" -> "🎵";
            case "foto", "fotos", "album", "camara" -> "📸";
            case "festejar", "fiesta", "cumpleanos", "celebrar" -> "🎉";
            case "amor", "quiero", "corazon", "amo" -> "❤️";
            case "gracias", "agradecido" -> "🙏";
            case "hola", "saludos", "chao", "adios" -> "👋";
            case "manana", "sol", "dia" -> "☀️";
            case "noche", "dormir", "luna" -> "🌙";
            case "lluvia", "llover" -> "🌧️";
            case "fuego", "calor" -> "🔥";
            case "idea", "pensar" -> "💡";
            case "libro", "libros", "estudiar", "leer" -> "📚";
            case "llamar", "llamada" -> "📞";
            case "correo", "email", "mensaje", "chat" -> "📩";
            case "tiempo", "hora", "horas", "tarde" -> "⏰";
            case "familia", "amigos", "chicos" -> "🙌";
            default -> null;
        };
    }


    private static final class FormatOutcome {
        final Result result;
        final String reason;
        final String detail;

        FormatOutcome(Result result, String reason) {
            this(result, reason, "");
        }

        FormatOutcome(Result result, String reason, String detail) {
            this.result = result;
            this.reason = reason;
            this.detail = detail;
        }
    }

    private static Result formatText(String transcript, int timeoutMs, boolean useLfm) {
        return formatTextWithReason(
                transcript, timeoutMs, useLfm, useLfm ? "ready" : "not_run", Source.LFM, EDIT_SYSTEM).result;
    }

    private static FormatOutcome formatTextWithReason(
            String transcript, int timeoutMs, boolean useLfm, String initialState, Source lfmSource,
            String systemPrompt) {
        Matcher definition = DEFINITION.matcher(transcript);
        if (definition.find()) {
            String remainder = transcript.substring(definition.end()).trim();
            Matcher end = DEFINITION_END.matcher(remainder);
            boolean hasTail = end.find();
            String term = hasTail ? remainder.substring(0, end.start()).trim() : remainder;
            if (term.isEmpty()) return new FormatOutcome(new Result(transcript, Source.RULES), "rules_definition");
            String answer;
            Source source = Source.RULES;
            String reason = "rules_definition";
            if ("IMSS".equalsIgnoreCase(term)) {
                answer = "IMSS significa Instituto Mexicano del Seguro Social.";
            } else if (!useLfm || term.matches("[\\p{Lu}]{2,10}")) {
                answer = "Significado de " + term + " por confirmar.";
            } else {
                answer = complete(DEFINITION_PROMPT, "Define " + term + ".", timeoutMs);
                answer = answer.split("\\R", 2)[0].trim();
                if (answer.isEmpty() || answer.startsWith("¿") || answer.startsWith("Define ")) {
                    answer = "Significado de " + term + " por confirmar.";
                    reason = answer.isEmpty() ? "timeout" : "rules_definition";
                } else {
                    source = lfmSource;
                    reason = "ok_definition";
                }
            }
            String before = transcript.substring(0, definition.start()).replaceFirst("[,;:\\s]+$", "");
            String after = hasTail
                    ? NEXT_INSTRUCTION.matcher(remainder.substring(end.end()).trim()).replaceFirst("")
                    : "";
            return new FormatOutcome(
                    new Result((sentence(before) + " " + sentence(answer) + " " + sentence(after)).trim(), source),
                    reason);
        }

        Matcher list = LIST.matcher(transcript);
        int searchFrom = 0;
        while (searchFrom < transcript.length() && list.find(searchFrom)) {
            String rawBefore = transcript.substring(0, list.start());
            if (NEGATED_LIST_PREFIX.matcher(rawBefore).find()) {
                int idx = transcript.toLowerCase(Locale.ROOT).indexOf("lista", list.start());
                searchFrom = idx >= 0 ? idx + 5 : list.start() + 1;
                continue;
            }
            String before = rawBefore.replaceFirst("(?iu)(?:[,;:\\s]+|(?:^|\\s)y)+$", "").trim();
            StringBuilder result = new StringBuilder();
            int itemCount = 0;
            String content = list.group(1).trim().replaceFirst("(?<!\\.)[ \\t]*\\.$", "");
            for (String item : LIST_SEPARATOR.split(content)) {
                if (item.trim().isEmpty()) continue;
                if (result.length() != 0) result.append('\n');
                result.append("- ").append(capitalize(item.trim()));
                itemCount++;
            }
            boolean midSentence = !before.isEmpty() && ".?!…".indexOf(before.charAt(before.length() - 1)) < 0;
            if (itemCount == 0 || (midSentence && itemCount < 2)) {
                int idx = transcript.toLowerCase(Locale.ROOT).indexOf("lista", list.start());
                searchFrom = idx >= 0 ? idx + 5 : list.start() + 1;
                continue;
            }
            String after = list.group(2) == null ? "" : list.group(2).trim();
            StringBuilder full = new StringBuilder();
            if (!before.isEmpty()) full.append(sentence(before)).append('\n');
            full.append(result);
            if (!after.isEmpty()) full.append('\n').append(sentence(after));
            return new FormatOutcome(new Result(full.toString(), Source.RULES), "rules_list");
        }

        if (useLfm) {
            if (timeoutMs <= 0) {
                return new FormatOutcome(new Result(sentence(transcript), Source.RULES), "timeout");
            }
            String wrapped = "<<<\n" + transcript.replace("<<<", "").replace(">>>", "") + "\n>>>";
            String rawEdited = complete(systemPrompt, EDIT_FEW_SHOT, wrapped, timeoutMs);
            EditEvaluation evaluation = evaluateEdit(transcript, rawEdited);
            if (evaluation.acceptedText != null) {
                return new FormatOutcome(
                        new Result(evaluation.acceptedText, lfmSource), evaluation.reason, evaluation.detail);
            }
            return new FormatOutcome(
                    new Result(sentence(transcript), Source.RULES), evaluation.reason, evaluation.detail);
        }
        return new FormatOutcome(new Result(sentence(transcript), Source.RULES), initialState);
    }

    private static String complete(String system, String input, int timeoutMs) {
        return complete(system, "", input, timeoutMs);
    }

    private static String complete(String system, String fewShot, String input, int timeoutMs) {
        if (timeoutMs <= 0) return "";
        String prompt = "<|im_start|>system\n" + system + "<|im_end|>\n"
                + fewShot
                + "<|im_start|>user\n"
                + input.replace("<|", "< |") + "<|im_end|>\n<|im_start|>assistant\n";
        byte[] output = generate(handle, prompt.getBytes(StandardCharsets.UTF_8), timeoutMs, null);
        return output == null ? "" : new String(output, StandardCharsets.UTF_8).trim();
    }

    static String acceptEditedText(String transcript, String rawEdited) {
        return evaluateEdit(transcript, rawEdited).acceptedText;
    }

    static String rejectReason(String transcript, String rawEdited) {
        return evaluateEdit(transcript, rawEdited).reason;
    }

    private static final class EditEvaluation {
        final String acceptedText;
        final String reason;
        final String detail;

        EditEvaluation(String acceptedText, String reason) {
            this(acceptedText, reason, "");
        }

        EditEvaluation(String acceptedText, String reason, String detail) {
            this.acceptedText = acceptedText;
            this.reason = reason;
            this.detail = detail;
        }
    }

    private static EditEvaluation evaluateEdit(String transcript, String rawEdited) {
        if (transcript == null || rawEdited == null) {
            return new EditEvaluation(null, "empty");
        }
        String trimmedTranscript = transcript.trim();
        String edited = stripModelWrapper(trimmedTranscript, rawEdited.trim());
        if (edited.isEmpty()) {
            return new EditEvaluation(null, "empty");
        }
        if (hasUnexpectedPreamble(transcript, edited)) {
            return new EditEvaluation(null, "preamble");
        }
        List<String> inTokens = tokenize(transcript);
        if (inTokens.isEmpty()) {
            return new EditEvaluation(null, "empty");
        }
        EditEvaluation primary = evaluateCandidate(inTokens, edited, false);
        if (primary.acceptedText != null) {
            return primary;
        }
        if (!transcript.contains("\n\n")) {
            String[] paragraphs = edited.split("\\R\\s*\\R");
            if (paragraphs.length > 1) {
                String firstBlock = stripModelWrapper(trimmedTranscript, paragraphs[0].trim());
                if (!firstBlock.isEmpty() && !hasUnexpectedPreamble(transcript, firstBlock)) {
                    EditEvaluation blockEval = evaluateCandidate(inTokens, firstBlock, true);
                    if (blockEval.acceptedText != null) {
                        return new EditEvaluation(blockEval.acceptedText, "ok_first_block", blockEval.detail);
                    }
                }
            }
            if ("length".equals(primary.reason) || "overlap".equals(primary.reason)) {
                String detailWithParas = primary.detail.endsWith(")")
                        ? primary.detail.substring(0, primary.detail.length() - 1)
                                + ",paras=" + paragraphs.length + ")"
                        : primary.detail + "(paras=" + paragraphs.length + ")";
                return new EditEvaluation(null, primary.reason, detailWithParas);
            }
        }
        return primary;
    }

    private static EditEvaluation evaluateCandidate(List<String> inTokens, String edited, boolean strictFirstBlock) {
        List<String> outTokens = tokenize(edited);
        if (outTokens.isEmpty()) {
            return new EditEvaluation(null, "empty");
        }
        if (inTokens.equals(outTokens)) {
            return new EditEvaluation(edited, "ok_exact");
        }
        int minOutStandard = Math.max(1, (int) Math.ceil(inTokens.size() * 0.55));
        int minOutRetract = Math.max(1, (int) Math.ceil(inTokens.size() * 0.40));
        int maxOut = inTokens.size() + Math.max(2, inTokens.size() / 5);
        int minAllowedOut = strictFirstBlock ? minOutStandard : minOutRetract;
        if (outTokens.size() < minAllowedOut || outTokens.size() > maxOut) {
            String detail = "(rawOut=" + outTokens.size() + ",min=" + minAllowedOut + ",max=" + maxOut + ")";
            return new EditEvaluation(null, "length", detail);
        }
        if (inTokens.size() > 500 || outTokens.size() > 500) {
            return new EditEvaluation(null, "overlap");
        }
        int lcs = lcsLength(inTokens, outTokens);
        int pctIn = lcs * 100 / inTokens.size();
        int pctOut = lcs * 100 / outTokens.size();
        String detail = "(in=" + pctIn + "%,out=" + pctOut + "%)";
        if (strictFirstBlock) {
            int minStrictOut = (int) Math.ceil(outTokens.size() * 0.80);
            int minStrictIn = (int) Math.ceil(inTokens.size() * 0.75);
            if (lcs >= minStrictOut && lcs >= minStrictIn) {
                return new EditEvaluation(edited, "ok_lcs", detail);
            }
            return new EditEvaluation(null, "overlap", detail);
        }
        boolean preservesTail = sharesTailToken(inTokens, outTokens);
        int minLcsOut = (int) Math.ceil(outTokens.size() * 0.72);
        int minLcsIn = (int) Math.ceil(inTokens.size() * 0.60);
        if (outTokens.size() >= minOutStandard && lcs >= minLcsOut && lcs >= minLcsIn) {
            return new EditEvaluation(edited, "ok_lcs", detail);
        }
        if (preservesTail && lcs >= (int) Math.ceil(outTokens.size() * 0.85) && lcs >= minOutRetract) {
            return new EditEvaluation(edited, "ok_lcs", "(in=" + pctIn + "%,out=" + pctOut + "%,tail)");
        }
        if (outTokens.size() < minOutStandard) {
            return new EditEvaluation(
                    null, "length", "(rawOut=" + outTokens.size() + ",min=" + minOutStandard + ",max=" + maxOut + ")");
        }
        return new EditEvaluation(null, "overlap", detail);
    }

    private static boolean sharesTailToken(List<String> inTokens, List<String> outTokens) {
        int outStart = Math.max(0, outTokens.size() - 2);
        int inStart = Math.max(0, inTokens.size() - 3);
        for (int i = outStart; i < outTokens.size(); i++) {
            String outToken = outTokens.get(i);
            for (int j = inStart; j < inTokens.size(); j++) {
                if (tokensMatch(outToken, inTokens.get(j))) return true;
            }
        }
        return false;
    }

    private static String stripModelWrapper(String transcript, String rawEdited) {
        String edited = rawEdited;
        if (!transcript.startsWith("<<<") && edited.startsWith("<<<")) {
            edited = edited.substring(3).trim();
        }
        if (!transcript.endsWith(">>>") && edited.endsWith(">>>")) {
            edited = edited.substring(0, edited.length() - 3).trim();
        }
        if (!MODEL_LABEL_PREFIX.matcher(transcript).find()) {
            edited = MODEL_LABEL_PREFIX.matcher(edited).replaceFirst("").trim();
        }
        return stripOuterQuotesIfAdded(transcript, edited);
    }

    private static String stripOuterQuotesIfAdded(String transcript, String edited) {
        if (edited.length() < 2) return edited;
        boolean doubleQuoted = edited.startsWith("\"") && edited.endsWith("\"")
                && !(transcript.startsWith("\"") && transcript.endsWith("\""));
        boolean angleQuoted = edited.startsWith("«") && edited.endsWith("»")
                && !(transcript.startsWith("«") && transcript.endsWith("»"));
        boolean curlyQuoted = edited.startsWith("“") && edited.endsWith("”")
                && !(transcript.startsWith("“") && transcript.endsWith("”"));
        if (doubleQuoted || angleQuoted || curlyQuoted) {
            return edited.substring(1, edited.length() - 1).trim();
        }
        return edited;
    }

    private static boolean hasUnexpectedPreamble(String transcript, String edited) {
        String normOut = stripAccents(edited.trim().toLowerCase(Locale.ROOT));
        String normIn = stripAccents(transcript.trim().toLowerCase(Locale.ROOT));
        for (String preamble : CHATTY_PREAMBLES) {
            if (normOut.startsWith(preamble) && !normIn.startsWith(preamble)) {
                return true;
            }
        }
        return false;
    }

    private static List<String> tokenize(String text) {
        List<String> raw = new ArrayList<>();
        Matcher matcher = WORD.matcher(stripAccents(text.toLowerCase(Locale.ROOT)));
        while (matcher.find()) {
            String word = matcher.group();
            if (!FILLERS.contains(word)) {
                raw.add(word);
            }
        }
        List<String> tokens = new ArrayList<>(raw.size());
        for (int index = 0; index < raw.size(); index++) {
            String token = raw.get(index);
            if ("o".equals(token) && index + 1 < raw.size() && "sea".equals(raw.get(index + 1))) {
                index++;
                continue;
            }
            if (tokens.isEmpty() || !tokens.get(tokens.size() - 1).equals(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static String stripAccents(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        return COMBINING_MARKS.matcher(decomposed).replaceAll("");
    }

    private static int lcsLength(List<String> a, List<String> b) {
        int m = a.size();
        int n = b.size();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int i = 1; i <= m; i++) {
            String ai = a.get(i - 1);
            for (int j = 1; j <= n; j++) {
                String bj = b.get(j - 1);
                if (tokensMatch(ai, bj)) {
                    curr[j] = prev[j - 1] + 1;
                } else {
                    curr[j] = Math.max(prev[j], curr[j - 1]);
                }
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    private static boolean tokensMatch(String a, String b) {
        if (a.equals(b)) return true;
        String numA = smallSpanishNumber(a);
        if (numA != null && numA.equals(b)) return true;
        String numB = smallSpanishNumber(b);
        if (numB != null && numB.equals(a)) return true;
        return a.length() >= 4 && b.length() >= 4 && editDistanceAtMostOne(a, b);
    }

    private static boolean editDistanceAtMostOne(String a, String b) {
        int lenA = a.length();
        int lenB = b.length();
        if (Math.abs(lenA - lenB) > 1) return false;
        if (lenA == lenB) {
            int diffs = 0;
            for (int i = 0; i < lenA; i++) {
                if (a.charAt(i) != b.charAt(i) && ++diffs > 1) return false;
            }
            return true;
        }
        String shorter = lenA < lenB ? a : b;
        String longer = lenA < lenB ? b : a;
        int i = 0;
        int j = 0;
        boolean skipped = false;
        while (i < shorter.length() && j < longer.length()) {
            if (shorter.charAt(i) == longer.charAt(j)) {
                i++;
                j++;
            } else if (skipped) {
                return false;
            } else {
                skipped = true;
                j++;
            }
        }
        return true;
    }

    private static String sentence(String text) {
        String value = capitalize(text.trim());
        if (value.isEmpty() || ".?!…".indexOf(value.charAt(value.length() - 1)) >= 0) return value;
        if (value.matches("(?iu)^(?:¿|qu[eé]\\s+(?:significa|es|son)\\b).*")) {
            return (value.startsWith("¿") ? "" : "¿") + value + "?";
        }
        return value + ".";
    }

    private static String capitalize(String text) {
        if (text.isEmpty()) return text;
        int idx = (text.charAt(0) == '¿' || text.charAt(0) == '¡') && text.length() > 1 ? 1 : 0;
        return text.substring(0, idx)
                + Character.toUpperCase(text.charAt(idx))
                + text.substring(idx + 1);
    }

    private static boolean load(String path, int contextSize) {
        if (libraryUnavailable || path == null) return false;
        if (handle != 0) {
            if (path.equals(loadedPath) && contextSize <= loadedContextSize) return true;
            releaseHandle();
        }
        try {
            System.loadLibrary("pixelboard_dictation_text");
            handle = open(path, contextSize);
            if (handle != 0) {
                loadedPath = path;
                loadedContextSize = contextSize;
            }
        } catch (LinkageError error) {
            libraryUnavailable = true;
            Log.w("PixelBoardNemotron", "Local formatter native library unavailable", error);
        } catch (RuntimeException error) {
            Log.w("PixelBoardNemotron", "Local formatter could not open the model", error);
        }
        return handle != 0;
    }

    private static void releaseHandle() {
        if (release != null) {
            release.cancel(false);
            release = null;
        }
        if (handle != 0) {
            close(handle);
            handle = 0;
        }
        loadedPath = null;
        loadedContextSize = 0;
    }

    private static void scheduleRelease() {
        scheduleRelease(KEEP_WARM_MS);
    }

    private static void scheduleRelease(Context context) {
        scheduleRelease(isConstrainedRam(context) ? CONSTRAINED_KEEP_WARM_MS : KEEP_WARM_MS);
    }

    private static void scheduleRelease(long delayMs) {
        if (release != null) release.cancel(false);
        release = WORKER.schedule(LocalDictationFormatter::releaseHandle, delayMs, TimeUnit.MILLISECONDS);
    }

    private static native long open(String path, int contextSize);
    private static native byte[] generate(long handle, byte[] prompt, int timeoutMs, Predicate<byte[]> partial);
    private static native void close(long handle);
}
