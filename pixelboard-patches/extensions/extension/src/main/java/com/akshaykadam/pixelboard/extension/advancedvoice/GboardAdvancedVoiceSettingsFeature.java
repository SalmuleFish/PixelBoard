/**
 * PixelBoard - Gboard Enhancement Mod
 *
 * Maintained and customized by Akshay Kadam (@Akshayykadam)
 * Repository: https://github.com/Akshayykadam/PixelBoard
 * Licensed under the GNU General Public License v3.0 (GPLv3)
 */
package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import com.akshaykadam.pixelboard.extension.R;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettingsContract;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesSettings;
import com.akshaykadam.pixelboard.extension.settings.GboardPatchesFeatureAvailability;
import com.akshaykadam.pixelboard.extension.settings.GboardSettingsText;

public final class GboardAdvancedVoiceSettingsFeature
        implements GboardPatchesSettingsContract.Feature {
    private static final String TAG = "GboardPatches";
    private static final String APKMIRROR_DOWNLOAD_URL =
            "https://www.apkmirror.com/apk/google-inc/gboard/gboard-the-google-keyboard-18-4-1-985164140-release/";
    private static final String ADVANCED_VOICE_GITHUB_URL =
            "https://github.com/Akshayykadam/PixelBoard";
    private static final int DOWNLOAD_IDLE = -1;
    private static final int DOWNLOAD_FAILED = -2;
    private static volatile int downloadProgress = DOWNLOAD_IDLE;
    private static volatile int formatterProgress = DOWNLOAD_IDLE;

    private final boolean localOnly;
    private boolean waveColorsExpanded;
    private final String entryTitle;
    private final String entrySummary;
    private final String headerBadge;
    private final String headerSummary;
    private final String errorTitle;
    private final String errorSummary;
    private final String enabledTitle;
    private final String enabledSummary;
    private final String sectionBehavior;
    private final String sectionInformation;
    private final String sectionOfflineSpeechModel;
    private final String sectionSupportedLanguages;
    private final String supportedLanguagesTitle;
    private final String supportedLanguagesSummary;
    private final String githubStarTitle;
    private final String githubStarSummary;
    private final String speechServicesPresentTitle;
    private final String speechServicesAbsentTitle;
    private final String speechServicesUnknownTitle;
    private final String speechServicesStatusSummary;
    private final String downloadedLanguagesTitle;
    private final String downloadedLanguagesLoadingSummary;
    private final String downloadedLanguagesEmptySummary;
    private final String downloadedLanguagesUnsupportedSummary;
    private final String downloadedLanguagesUnavailableSummary;
    private final String downloadedLanguagesErrorSummary;
    private final String downloadedLanguagesSeparator;
    private final String liveTranscribeManageTitle;
    private final String liveTranscribeManageSummary;
    private final String payloadPresentTitle;
    private final String payloadPresentSummary;
    private final String payloadPresentRequirementTitle;
    private final String payloadPresentRequirementSummary;
    private final String payloadAbsentTitle;
    private final String payloadAbsentSummary;
    private final String payloadAbsentRequirementTitle;
    private final String payloadAbsentRequirementSummary;
    private final String payloadUnknownTitle;
    private final String payloadUnknownSummary;
    private final String payloadUnknownRequirementTitle;
    private final String payloadUnknownRequirementSummary;

    public GboardAdvancedVoiceSettingsFeature(Context context) {
        this(context, false);
    }

    public GboardAdvancedVoiceSettingsFeature(Context context, boolean localOnly) {
        this.localOnly = localOnly;
        entryTitle = localOnly ? "Local Voice Typing" : GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_title);
        entrySummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_summary);
        headerBadge = GboardSettingsText.get(context,
                R.string.gboard_patches_header_badge);
        headerSummary = GboardSettingsText.get(context,
                localOnly ? R.string.gboard_patches_nemotron_online_summary
                        : R.string.gboard_patches_advanced_voice_header_summary);
        errorTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_error_title);
        errorSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_error_summary);
        enabledTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_enabled_title);
        enabledSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_enabled_summary);
        sectionBehavior = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_section_behavior);
        sectionInformation = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_section_information);
        sectionOfflineSpeechModel = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_section_offline_speech_model);
        sectionSupportedLanguages = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_section_supported_languages);
        supportedLanguagesTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_supported_languages_title);
        supportedLanguagesSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_supported_languages_summary);
        githubStarTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_github_star_title);
        githubStarSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_github_star_summary);
        speechServicesPresentTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_speech_services_present_title);
        speechServicesAbsentTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_speech_services_absent_title);
        speechServicesUnknownTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_speech_services_unknown_title);
        speechServicesStatusSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_speech_services_status_summary);
        downloadedLanguagesTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_title);
        downloadedLanguagesLoadingSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_loading_summary);
        downloadedLanguagesEmptySummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_empty_summary);
        downloadedLanguagesUnsupportedSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_unsupported_summary);
        downloadedLanguagesUnavailableSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_unavailable_summary);
        downloadedLanguagesErrorSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_error_summary);
        downloadedLanguagesSeparator = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_downloaded_languages_separator);
        liveTranscribeManageTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_live_transcribe_manage_title);
        liveTranscribeManageSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_live_transcribe_manage_summary);
        payloadPresentTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_present_title);
        payloadPresentSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_present_summary);
        payloadPresentRequirementTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_present_requirement_title);
        payloadPresentRequirementSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_present_requirement_summary);
        payloadAbsentTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_absent_title);
        payloadAbsentSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_absent_summary);
        payloadAbsentRequirementTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_absent_requirement_title);
        payloadAbsentRequirementSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_absent_requirement_summary);
        payloadUnknownTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_unknown_title);
        payloadUnknownSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_unknown_summary);
        payloadUnknownRequirementTitle = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_unknown_requirement_title);
        payloadUnknownRequirementSummary = GboardSettingsText.get(context,
                R.string.gboard_patches_advanced_voice_payload_unknown_requirement_summary);
    }

    @Override
    public String getEntryTitle() {
        return entryTitle;
    }

    @Override
    public String getEntrySummary() {
        return entrySummary;
    }

    @Override
    public boolean isAvailable(Context context) {
        return GboardPatchesFeatureAvailability.hasFeature(
                context,
                GboardPatchesFeatureAvailability.FEATURE_ADVANCED_VOICE_TYPING);
    }

    @Override
    public boolean requiresOfflineSpeechLanguages() {
        return !localOnly;
    }

    @Override
    public GboardPatchesSettingsContract.Screen buildScreen(
            GboardPatchesSettingsContract.FeatureHost host) {
        try {
            if (host == null || host.getContext() == null) {
                return buildErrorScreen();
            }

            Context context = host.getContext();
            int progress = downloadProgress;
            int textProgress = formatterProgress;
            GboardPatchesSettingsContract.Section localModel = new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_title),
                    nemotronRows(host, context, progress, textProgress));
            GboardPatchesSettingsContract.RefreshPolicy refreshPolicy = progress >= 0 || textProgress >= 0
                    ? GboardPatchesSettingsContract.RefreshPolicy.fullScreen(1000L)
                    : GboardPatchesSettingsContract.RefreshPolicy.none();
            if (localOnly) {
                return new GboardPatchesSettingsContract.Screen(
                        entryTitle, headerBadge, entryTitle, headerSummary, Collections.emptyList(),
                        Collections.singletonList(localModel), refreshPolicy,
                        GboardPatchesSettingsContract.PanelStyle.FLAT);
            }

            SharedPreferences preferences = GboardAdvancedVoiceSettings.preferences(context);
            GboardAdvancedVoiceSettings.ensureDefaults(preferences);
            boolean enabled = GboardAdvancedVoiceSettings.readEnabled(preferences);
            GboardDictationPayloadDetector.Detection payloadDetection =
                    GboardDictationPayloadDetector.detect(
                            context,
                            targetPackageNames(context));
            GboardSpeechServicesDetector.Status speechServicesStatus =
                    GboardSpeechServicesDetector.detect(context);
            GboardPatchesSettingsContract.OfflineSpeechLanguages offlineSpeechLanguages =
                    host.getOfflineSpeechLanguages();
            Log.i(TAG, "Loaded Advanced Voice Typing enabled=" + enabled
                    + ", payloadStatus=" + payloadDetection.getStatus()
                    + ", payloadPackage=" + payloadDetection.getPackageName()
                    + ", speechServicesStatus=" + speechServicesStatus
                    + ", offlineSpeechLanguagesStatus="
                    + (offlineSpeechLanguages == null
                    ? "null"
                    : offlineSpeechLanguages.getStatus()));

            List<GboardPatchesSettingsContract.Row> behaviorRows =
                    new ArrayList<GboardPatchesSettingsContract.Row>();
            behaviorRows.add(new GboardPatchesSettingsContract.ToggleRow(
                    enabledTitle,
                    enabledSummary,
                    true,
                    enabled,
                    value -> saveEnabled(host, context, value)));

            List<GboardPatchesSettingsContract.Row> informationRows =
                    new ArrayList<GboardPatchesSettingsContract.Row>();
            PayloadGuidance guidance = buildPayloadGuidance(payloadDetection);
            informationRows.add(new GboardPatchesSettingsContract.DetailRow(
                    guidance.statusTitle,
                    guidance.statusSummary,
                    true));
            informationRows.add(new GboardPatchesSettingsContract.CommandRow(
                    guidance.commandTitle,
                    guidance.commandSummary,
                    true,
                    () -> GboardPatchesSettingsContract.openExternalUrl(host, APKMIRROR_DOWNLOAD_URL)));

            List<GboardPatchesSettingsContract.Row> offlineSpeechModelRows =
                    new ArrayList<GboardPatchesSettingsContract.Row>();
            offlineSpeechModelRows.add(new GboardPatchesSettingsContract.CommandRow(
                    speechServicesStatusTitle(speechServicesStatus),
                    speechServicesStatusSummary,
                    true,
                    () -> GboardPatchesSettingsContract.openSpeechRecognitionAndSynthesisStoreListing(host)));
            offlineSpeechModelRows.add(new GboardPatchesSettingsContract.DetailRow(
                    downloadedLanguagesTitle,
                    downloadedLanguagesSummary(context, offlineSpeechLanguages),
                    true));
            offlineSpeechModelRows.add(new GboardPatchesSettingsContract.CommandRow(
                    liveTranscribeManageTitle,
                    liveTranscribeManageSummary,
                    true,
                    () -> GboardPatchesSettingsContract.openLiveTranscribeLanguageManager(host)));

            List<GboardPatchesSettingsContract.Row> supportedLocalesRows =
                    Collections.singletonList(new GboardPatchesSettingsContract.DetailRow(
                            supportedLanguagesTitle,
                            supportedLanguagesSummary,
                            true));
            List<GboardPatchesSettingsContract.Row> githubStarRows =
                    Collections.singletonList(new GboardPatchesSettingsContract.CommandRow(
                            githubStarTitle,
                            githubStarSummary,
                            true,
                            () -> GboardPatchesSettingsContract.openExternalUrl(host, ADVANCED_VOICE_GITHUB_URL)));

            return new GboardPatchesSettingsContract.Screen(
                    entryTitle,
                    headerBadge,
                    entryTitle,
                    headerSummary,
                    Collections.emptyList(),
                    Arrays.asList(
                            localModel,
                            new GboardPatchesSettingsContract.Section(
                                    sectionBehavior,
                                    behaviorRows),
                            new GboardPatchesSettingsContract.Section(
                                    sectionInformation,
                                    informationRows),
                            new GboardPatchesSettingsContract.Section(
                                    sectionOfflineSpeechModel,
                                    offlineSpeechModelRows),
                            new GboardPatchesSettingsContract.Section(
                                    sectionSupportedLanguages,
                                    supportedLocalesRows),
                            new GboardPatchesSettingsContract.Section(
                                    null,
                                    githubStarRows)),
                    refreshPolicy,
                    GboardPatchesSettingsContract.PanelStyle.FLAT);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render Advanced Voice Typing settings screen", throwable);
            return buildErrorScreen();
        }
    }

    private List<GboardPatchesSettingsContract.Row> nemotronRows(
            GboardPatchesSettingsContract.FeatureHost host, Context context, int progress, int textProgress) {
        List<GboardPatchesSettingsContract.Row> rows = new ArrayList<>();
        var waveColor = GboardAdvancedVoiceSettings.waveColor(context);
        rows.add(new GboardPatchesSettingsContract.SelectorRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_wave_color),
                null, waveColorLabel(context, waveColor), true, () -> {
                    waveColorsExpanded = !waveColorsExpanded;
                    refreshSafely(host);
                }));
        if (waveColorsExpanded) {
            for (var color : GboardAdvancedVoiceSettings.WaveColor.values()) {
                rows.add(new GboardPatchesSettingsContract.RadioRow(
                        waveColorLabel(context, color), null, true, color == waveColor, () -> {
                            GboardAdvancedVoiceSettings.setWaveColor(context, color);
                            waveColorsExpanded = false;
                            refreshSafely(host);
                        }));
            }
        }

        boolean localAvailable = GboardNemotronDictationRuntime.localModelAvailable(context);
        boolean peerAvailable = !localAvailable && GboardNemotronDictationRuntime.peerModelAvailable(context);
        int provider = localAvailable ? R.string.gboard_patches_nemotron_local
                : peerAvailable ? R.string.gboard_patches_nemotron_peer
                : R.string.gboard_patches_nemotron_google;
        rows.add(new GboardPatchesSettingsContract.DetailRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_provider),
                GboardSettingsText.get(context, provider), true));
        rows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_online_preference),
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_online_choice),
                true,
                GboardAdvancedVoiceSettings.prefersNemotron(context),
                preferred -> GboardAdvancedVoiceSettings.setPrefersNemotron(context, preferred)));
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            rows.add(new GboardPatchesSettingsContract.CommandRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_mic_permission),
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_mic_required),
                    true,
                    () -> GboardPatchesSettingsContract.requestRuntimePermission(
                            host, Manifest.permission.RECORD_AUDIO, granted -> refreshSafely(host))));
        }

        if (progress >= 0) {
            rows.add(new GboardPatchesSettingsContract.DetailRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_downloading),
                    GboardSettingsText.format(context, R.string.gboard_patches_nemotron_download_progress, progress),
                    true));
        } else if (!localAvailable && !peerAvailable) {
            if (GboardNemotronDictationRuntime.supportsLocalModel(context)) {
                int summary = progress == DOWNLOAD_FAILED ? R.string.gboard_patches_nemotron_download_failed
                        : R.string.gboard_patches_nemotron_download_summary;
                rows.add(new GboardPatchesSettingsContract.CommandRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_download),
                        GboardSettingsText.get(context, summary),
                        true,
                        () -> {
                            startNemotronDownload(context.getApplicationContext());
                            refreshSafely(host);
                        }));
            } else {
                rows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_title),
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_unsupported), true));
            }
        }
        if (GboardNemotronDictationRuntime.supportsLocalModel(context)) {
            rows.add(new GboardPatchesSettingsContract.ToggleRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_toggle),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_enabled_summary),
                    true, GboardAdvancedVoiceSettings.formatsLocalDictation(context),
                    enabled -> GboardAdvancedVoiceSettings.setFormatsLocalDictation(context, enabled)));
            LocalDictationFormatter.Source source = GboardAdvancedVoiceSettings.lastDictationSource(context);
            if (source != null) {
                rows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_last_result),
                        GboardSettingsText.get(context, source.label), true));
            }
            if (textProgress >= 0) {
                rows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_downloading),
                        GboardSettingsText.format(context,
                                R.string.gboard_patches_nemotron_download_progress, textProgress), true));
            } else if (!LocalDictationFormatter.installed(context)) {
                int summary = textProgress == DOWNLOAD_FAILED
                        ? R.string.gboard_patches_nemotron_download_failed
                        : R.string.gboard_patches_local_formatter_download_summary;
                rows.add(new GboardPatchesSettingsContract.CommandRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_download),
                        GboardSettingsText.get(context, summary), true, () -> {
                            startFormatterDownload(context.getApplicationContext());
                            refreshSafely(host);
                        }));
            }
        }
        return rows;
    }

    private static CharSequence waveColorLabel(
            Context context, GboardAdvancedVoiceSettings.WaveColor color) {
        SpannableString label = new SpannableString(
                "●  " + GboardSettingsText.get(context, color.label));
        label.setSpan(new ForegroundColorSpan(color.argb), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new RelativeSizeSpan(2.1f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private static synchronized void startNemotronDownload(Context context) {
        if (downloadProgress >= 0) return;
        downloadProgress = 0;
        Nemotron.WORKER.execute(() -> {
            try {
                Nemotron model = Nemotron.getInstance(context.getFilesDir());
                if (!model.installed() && !GboardNemotronDictationRuntime.peerModelAvailable(context)) {
                    model.install(percent -> downloadProgress = Math.min(99, percent));
                }
                downloadProgress = DOWNLOAD_IDLE;
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not download Nemotron", error);
                downloadProgress = DOWNLOAD_FAILED;
            }
        });
    }

    private static synchronized void startFormatterDownload(Context context) {
        if (formatterProgress >= 0) return;
        formatterProgress = 0;
        Nemotron.WORKER.execute(() -> {
            try {
                LocalDictationFormatter.install(context, percent -> formatterProgress = Math.min(99, percent));
                formatterProgress = DOWNLOAD_IDLE;
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not download local dictation formatter", error);
                formatterProgress = DOWNLOAD_FAILED;
            }
        });
    }

    private GboardPatchesSettingsContract.Screen buildErrorScreen() {
        List<GboardPatchesSettingsContract.StatusBlock> statusBlocks =
                new ArrayList<GboardPatchesSettingsContract.StatusBlock>();
        statusBlocks.add(new GboardPatchesSettingsContract.StatusBlock(
                errorTitle,
                errorSummary,
                GboardPatchesSettingsContract.StatusTone.WARNING));
        return new GboardPatchesSettingsContract.Screen(
                entryTitle,
                headerBadge,
                entryTitle,
                headerSummary,
                statusBlocks,
                Collections.emptyList());
    }

    private void saveEnabled(GboardPatchesSettingsContract.FeatureHost host,
            Context context, boolean enabled) {
        try {
            GboardAdvancedVoiceSettings.writeEnabled(context, enabled);
            Log.i(TAG, "Saved Advanced Voice Typing enabled=" + enabled);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to save enhanced voice typing state", throwable);
        }
        refreshSafely(host);
    }


    private void refreshSafely(GboardPatchesSettingsContract.FeatureHost host) {
        try {
            GboardPatchesSettingsContract.refresh(host);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to refresh Advanced Voice Typing settings", throwable);
        }
    }

    private PayloadGuidance buildPayloadGuidance(
            GboardDictationPayloadDetector.Detection detection) {
        if (detection != null
                && detection.getStatus() == GboardDictationPayloadDetector.Status.PRESENT
                && detection.getPackageName() != null) {
            return new PayloadGuidance(
                    payloadPresentTitle,
                    String.format(payloadPresentSummary, detection.getPackageName()),
                    payloadPresentRequirementTitle,
                    payloadPresentRequirementSummary);
        }
        if (detection != null
                && detection.getStatus() == GboardDictationPayloadDetector.Status.ABSENT
                && detection.getPackageName() != null) {
            return new PayloadGuidance(
                    payloadAbsentTitle,
                    String.format(payloadAbsentSummary, detection.getPackageName()),
                    payloadAbsentRequirementTitle,
                    payloadAbsentRequirementSummary);
        }
        return new PayloadGuidance(
                payloadUnknownTitle,
                payloadUnknownSummary,
                payloadUnknownRequirementTitle,
                payloadUnknownRequirementSummary);
    }

    private String speechServicesStatusTitle(GboardSpeechServicesDetector.Status status) {
        if (status == GboardSpeechServicesDetector.Status.PRESENT) {
            return speechServicesPresentTitle;
        }
        if (status == GboardSpeechServicesDetector.Status.ABSENT) {
            return speechServicesAbsentTitle;
        }
        return speechServicesUnknownTitle;
    }

    private String downloadedLanguagesSummary(
            Context context,
            GboardPatchesSettingsContract.OfflineSpeechLanguages offlineSpeechLanguages) {
        if (offlineSpeechLanguages == null) {
            return downloadedLanguagesErrorSummary;
        }
        switch (offlineSpeechLanguages.getStatus()) {
            case LOADING:
                return downloadedLanguagesLoadingSummary;
            case UNSUPPORTED:
                return downloadedLanguagesUnsupportedSummary;
            case UNAVAILABLE:
                return downloadedLanguagesUnavailableSummary;
            case ERROR:
                return downloadedLanguagesErrorSummary;
            case AVAILABLE:
            default:
                List<String> displayNames = GboardOfflineSpeechLanguageFormatter.format(
                        offlineSpeechLanguages.getLanguageTags(),
                        displayLocale(context));
                if (displayNames.isEmpty()) {
                    return downloadedLanguagesEmptySummary;
                }
                return String.join(downloadedLanguagesSeparator, displayNames);
        }
    }

    private static Locale displayLocale(Context context) {
        if (context == null || context.getResources() == null
                || context.getResources().getConfiguration() == null) {
            return Locale.getDefault();
        }
        Configuration configuration = context.getResources().getConfiguration();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            if (!configuration.getLocales().isEmpty()) {
                return configuration.getLocales().get(0);
            }
            return Locale.getDefault();
        }
        return configuration.locale == null ? Locale.getDefault() : configuration.locale;
    }


    private static List<String> targetPackageNames(Context context) {
        List<String> packageNames = new ArrayList<String>();
        addPackageName(packageNames, context == null ? null : context.getPackageName());
        addPackageName(packageNames, "com.google.android.inputmethod.latin");
        addPackageName(packageNames, "com.akshaykadam.pixelboard");
        return packageNames;
    }

    private static void addPackageName(List<String> packageNames, String packageName) {
        if (packageName != null
                && !packageName.isEmpty()
                && !packageNames.contains(packageName)) {
            packageNames.add(packageName);
        }
    }

    private static final class PayloadGuidance {
        private final String statusTitle;
        private final String statusSummary;
        private final String commandTitle;
        private final String commandSummary;

        private PayloadGuidance(
                String statusTitle,
                String statusSummary,
                String commandTitle,
                String commandSummary) {
            this.statusTitle = statusTitle;
            this.statusSummary = statusSummary;
            this.commandTitle = commandTitle;
            this.commandSummary = commandSummary;
        }
    }
}
