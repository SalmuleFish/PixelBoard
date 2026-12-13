/**
 * PixelBoard - Gboard Enhancement Mod
 *
 * Maintained and customized by Akshay Kadam (@Akshayykadam)
 * Repository: https://github.com/Akshayykadam/PixelBoard
 * Licensed under the GNU General Public License v3.0 (GPLv3)
 */
package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.Manifest;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.ScrollView;
import android.widget.TextView;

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
    private static volatile LocalDictationFormatter.Model downloadingFormatterModel;

    private final boolean localOnly;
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
            List<GboardPatchesSettingsContract.Section> localSections =
                    buildLocalSections(host, context, progress, textProgress);
            GboardPatchesSettingsContract.RefreshPolicy refreshPolicy = progress >= 0 || textProgress >= 0
                    ? GboardPatchesSettingsContract.RefreshPolicy.fullScreen(1000L)
                    : GboardPatchesSettingsContract.RefreshPolicy.none();
            if (localOnly) {
                return new GboardPatchesSettingsContract.Screen(
                        entryTitle, headerBadge, entryTitle, headerSummary, Collections.emptyList(),
                        localSections, refreshPolicy,
                        GboardPatchesSettingsContract.PanelStyle.FLAT,
                        null,
                        false);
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

            List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();
            sections.addAll(localSections);
            sections.add(new GboardPatchesSettingsContract.Section(
                    sectionBehavior,
                    behaviorRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    sectionInformation,
                    informationRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    sectionOfflineSpeechModel,
                    offlineSpeechModelRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    sectionSupportedLanguages,
                    supportedLocalesRows));
            sections.add(new GboardPatchesSettingsContract.Section(
                    null,
                    githubStarRows));

            return new GboardPatchesSettingsContract.Screen(
                    entryTitle,
                    headerBadge,
                    entryTitle,
                    headerSummary,
                    Collections.emptyList(),
                    sections,
                    refreshPolicy,
                    GboardPatchesSettingsContract.PanelStyle.FLAT);
        } catch (Throwable throwable) {
            Log.w(TAG, "Failed to render Advanced Voice Typing settings screen", throwable);
            return buildErrorScreen();
        }
    }

    private List<GboardPatchesSettingsContract.Section> buildLocalSections(
            GboardPatchesSettingsContract.FeatureHost host, Context context, int progress, int textProgress) {
        Context appContext = context.getApplicationContext();
        List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();

        List<GboardPatchesSettingsContract.Row> recognitionRows = new ArrayList<>();
        boolean localEnabled = GboardAdvancedVoiceSettings.localDictationEnabled(appContext);
        recognitionRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_local_dictation_enabled_title),
                GboardSettingsText.get(context, R.string.gboard_patches_local_dictation_enabled_summary),
                true,
                localEnabled,
                enabled -> GboardAdvancedVoiceSettings.setLocalDictationEnabled(appContext, enabled)));
        boolean localAvailable = GboardNemotronDictationRuntime.localModelAvailable(appContext);
        recognitionRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_online_preference),
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_online_choice),
                localEnabled,
                GboardAdvancedVoiceSettings.prefersNemotron(appContext),
                preferred -> GboardAdvancedVoiceSettings.setPrefersNemotron(appContext, preferred)));
        recognitionRows.add(new GboardPatchesSettingsContract.ToggleRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_hold_mic_title),
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_hold_mic_summary),
                localEnabled,
                GboardAdvancedVoiceSettings.holdMicLocalDictationEnabled(appContext),
                enabled -> GboardAdvancedVoiceSettings.setHoldMicLocalDictationEnabled(appContext, enabled)));
        recognitionRows.add(new GboardPatchesSettingsContract.ToggleRow(
                "Precargar modelo al abrir el teclado",
                "Carga el modelo de IA local en cuanto abres el teclado. Desactívalo para cargarlo solo al activar el micrófono (sistema anterior).",
                localEnabled && localAvailable,
                GboardAdvancedVoiceSettings.preloadOnKeyboardOpen(appContext),
                enabled -> GboardAdvancedVoiceSettings.setPreloadOnKeyboardOpen(appContext, enabled)));
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            recognitionRows.add(new GboardPatchesSettingsContract.CommandRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_mic_permission),
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_mic_required),
                    true,
                    () -> GboardPatchesSettingsContract.requestRuntimePermission(
                            host, Manifest.permission.RECORD_AUDIO, granted -> refreshSafely(host))));
        }
        if (progress >= 0) {
            recognitionRows.add(new GboardPatchesSettingsContract.DetailRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_nemotron_downloading),
                    GboardSettingsText.format(context, R.string.gboard_patches_nemotron_download_progress, progress),
                    true));
        } else if (!localAvailable) {
            if (GboardNemotronDictationRuntime.supportsLocalModel(appContext)) {
                int summary = progress == DOWNLOAD_FAILED ? R.string.gboard_patches_nemotron_download_failed
                        : R.string.gboard_patches_nemotron_download_summary;
                recognitionRows.add(new GboardPatchesSettingsContract.PrimaryCommandRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_download),
                        GboardSettingsText.get(context, summary),
                        true,
                        () -> {
                            startNemotronDownload(appContext);
                            refreshSafely(host);
                        }));
            } else {
                recognitionRows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_title),
                        GboardSettingsText.get(context, R.string.gboard_patches_nemotron_unsupported), true));
            }
        }
        sections.add(new GboardPatchesSettingsContract.Section(
                GboardSettingsText.get(context, R.string.gboard_patches_local_section_recognition),
                recognitionRows));

        boolean supportsLocal = GboardNemotronDictationRuntime.supportsLocalModel(appContext);
        if (supportsLocal) {
            List<GboardPatchesSettingsContract.Row> formattingRows = new ArrayList<>();
            formattingRows.add(new GboardPatchesSettingsContract.ToggleRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_toggle),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_enabled_summary),
                    localEnabled, GboardAdvancedVoiceSettings.formatsLocalDictation(appContext),
                    enabled -> GboardAdvancedVoiceSettings.setFormatsLocalDictation(appContext, enabled)));
            var selectedModel = LocalDictationFormatter.selectedModel(appContext);
            var downloading = downloadingFormatterModel;
            String selectedLabel = GboardSettingsText.get(context, selectedModel.label);
            formattingRows.add(new GboardPatchesSettingsContract.SelectorRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_model_title),
                    GboardSettingsText.get(context, selectedModel.summary),
                    selectedLabel,
                    localEnabled,
                    () -> showFormatterModelDialog(host, context, appContext, selectedModel)));
            if (textProgress >= 0 && downloading != null) {
                String downloadingName = GboardSettingsText.get(context, downloading.label);
                formattingRows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.format(
                                context, R.string.gboard_patches_local_formatter_downloading_model, downloadingName),
                        GboardSettingsText.format(
                                context, R.string.gboard_patches_nemotron_download_progress, textProgress),
                        true));
            } else if (!LocalDictationFormatter.installed(appContext, selectedModel)) {
                String summary = textProgress == DOWNLOAD_FAILED
                        ? GboardSettingsText.get(context, R.string.gboard_patches_nemotron_download_failed)
                        : GboardSettingsText.get(context, selectedModel.summary);
                formattingRows.add(new GboardPatchesSettingsContract.PrimaryCommandRow(
                        GboardSettingsText.format(
                                context, R.string.gboard_patches_local_formatter_download_model, selectedLabel),
                        summary,
                        true,
                        () -> {
                            startFormatterDownload(appContext, selectedModel);
                            refreshSafely(host);
                        }));
            }
            LocalDictationFormatter.Source source = GboardAdvancedVoiceSettings.lastDictationSource(appContext);
            if (source != null) {
                formattingRows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_last_result),
                        GboardSettingsText.get(context, source.label), true));
            }
            sections.add(new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_section_formatting),
                    formattingRows));
        }

        List<GboardPatchesSettingsContract.Row> appearanceRows = new ArrayList<>();
        var waveColor = GboardAdvancedVoiceSettings.waveColor(appContext);
        String waveSummary = waveColor.usesThemeColor()
                ? GboardSettingsText.get(context, R.string.gboard_patches_nemotron_wave_theme_summary)
                : null;
        appearanceRows.add(new GboardPatchesSettingsContract.SelectorRow(
                GboardSettingsText.get(context, R.string.gboard_patches_nemotron_wave_color),
                waveSummary,
                waveColorLabel(context, waveColor),
                localEnabled,
                () -> showWaveColorDialog(host, context, appContext, waveColor)));
        sections.add(new GboardPatchesSettingsContract.Section(
                GboardSettingsText.get(context, R.string.gboard_patches_local_section_appearance),
                appearanceRows));

        if (supportsLocal) {
            List<GboardPatchesSettingsContract.Row> dataRows = new ArrayList<>();
            List<String> dictEntries = GboardAdvancedVoiceSettings.customDictionaryEntries(appContext);
            String dictValue = dictEntries.isEmpty()
                    ? GboardSettingsText.get(context, R.string.gboard_patches_local_dict_empty_value)
                    : GboardSettingsText.format(
                            context, R.string.gboard_patches_local_dict_count_value, dictEntries.size());
            dataRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_title),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_nav_summary),
                    dictValue,
                    true,
                    () -> GboardPatchesSettingsContract.openFeature(host, new LocalDictionarySettingsFeature())));

            long totalBytes = totalLocalStorageBytes(appContext);
            String totalLabel = totalBytes == 0L
                    ? GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_empty_value)
                    : LocalDictationFormatter.formatStorageSize(totalBytes);
            dataRows.add(new GboardPatchesSettingsContract.NavigationRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_title),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_summary),
                    totalLabel,
                    true,
                    () -> GboardPatchesSettingsContract.openFeature(host, new LocalModelsStorageSettingsFeature())));
            sections.add(new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_section_data),
                    dataRows));
        }

        return sections;
    }

    private void showFormatterModelDialog(
            GboardPatchesSettingsContract.FeatureHost host,
            Context context,
            Context appContext,
            LocalDictationFormatter.Model selectedModel) {
        LocalDictationFormatter.Model[] models = LocalDictationFormatter.Model.values();
        String[] labels = new String[models.length];
        String[] values = new String[models.length];
        String installedLabel = GboardSettingsText.get(
                context, R.string.gboard_patches_local_formatter_status_installed);
        String missingLabel = GboardSettingsText.get(
                context, R.string.gboard_patches_local_formatter_status_not_installed);
        for (int i = 0; i < models.length; i++) {
            LocalDictationFormatter.Model model = models[i];
            boolean modelInstalled = LocalDictationFormatter.installed(appContext, model);
            labels[i] = GboardSettingsText.get(context, model.label)
                    + " · " + GboardSettingsText.get(context, model.summary)
                    + " · " + (modelInstalled ? installedLabel : missingLabel);
            values[i] = model.id;
        }
        GboardPatchesSettingsContract.showChoiceDialog(
                host,
                GboardSettingsText.get(context, R.string.gboard_patches_local_formatter_model_title),
                labels,
                values,
                selectedModel.id,
                null,
                null,
                chosenId -> {
                    LocalDictationFormatter.Model chosen = LocalDictationFormatter.Model.fromId(chosenId);
                    GboardAdvancedVoiceSettings.setFormatterModel(appContext, chosen);
                    if (chosen != selectedModel) {
                        LocalDictationFormatter.releaseModelAsync();
                    }
                    refreshSafely(host);
                });
    }

    private void showWaveColorDialog(
            GboardPatchesSettingsContract.FeatureHost host,
            Context context,
            Context appContext,
            GboardAdvancedVoiceSettings.WaveColor current) {
        GboardPatchesSettingsContract.showManagedDialog(host, onDismiss -> {
            if (context == null) {
                onDismiss.run();
                return false;
            }
            boolean nightMode = (context.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            int textPrimary = nightMode ? 0xFFE3E3E3 : 0xFF1F1F1F;
            int textSecondary = nightMode ? 0xFFB0B3B8 : 0xFF5F6368;
            int strokeColor = nightMode ? 0x44FFFFFF : 0x26000000;

            ScrollView scrollView = new ScrollView(context);
            LinearLayout container = new LinearLayout(context);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 4));
            scrollView.addView(container, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            final Dialog[] dialogHolder = new Dialog[1];
            TypedValue selectableBg = new TypedValue();
            boolean hasSelectableBg = context.getTheme() != null
                    && context.getTheme().resolveAttribute(
                            android.R.attr.selectableItemBackground, selectableBg, true);

            for (var color : GboardAdvancedVoiceSettings.WaveColor.values()) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(dp(context, 48));
                row.setPadding(dp(context, 8), dp(context, 12), dp(context, 8), dp(context, 12));
                if (hasSelectableBg && selectableBg.resourceId != 0) {
                    row.setBackgroundResource(selectableBg.resourceId);
                }

                View swatch = new View(context);
                swatch.setBackground(buildWaveColorSwatch(color, strokeColor, dp(context, 1)));
                LinearLayout.LayoutParams swatchParams = new LinearLayout.LayoutParams(
                        dp(context, 24), dp(context, 24));
                swatchParams.rightMargin = dp(context, 16);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                    swatchParams.setMarginEnd(dp(context, 16));
                }
                row.addView(swatch, swatchParams);

                LinearLayout textColumn = new LinearLayout(context);
                textColumn.setOrientation(LinearLayout.VERTICAL);
                textColumn.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView titleView = new TextView(context);
                titleView.setText(GboardSettingsText.get(context, color.label));
                titleView.setTextColor(textPrimary);
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                textColumn.addView(titleView);

                if (color.usesThemeColor()) {
                    TextView subView = new TextView(context);
                    subView.setText(GboardSettingsText.get(
                            context, R.string.gboard_patches_nemotron_wave_theme_summary));
                    subView.setTextColor(textSecondary);
                    subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    subParams.topMargin = dp(context, 2);
                    textColumn.addView(subView, subParams);
                }

                row.addView(textColumn);

                RadioButton radio = new RadioButton(context);
                radio.setClickable(false);
                radio.setFocusable(false);
                radio.setChecked(color == current);
                LinearLayout.LayoutParams radioParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                radioParams.leftMargin = dp(context, 12);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
                    radioParams.setMarginStart(dp(context, 12));
                }
                row.addView(radio, radioParams);

                row.setOnClickListener(view -> {
                    GboardAdvancedVoiceSettings.setWaveColor(appContext, color);
                    if (dialogHolder[0] != null) {
                        dialogHolder[0].dismiss();
                    }
                    refreshSafely(host);
                });
                container.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setColor(nightMode ? 0xFF1F2329 : 0xFFFFFFFF);
            cardBg.setCornerRadius(dp(context, 28));
            card.setBackground(cardBg);
            card.setPadding(dp(context, 24), dp(context, 22), dp(context, 24), dp(context, 16));

            TextView dialogTitle = new TextView(context);
            dialogTitle.setText(GboardSettingsText.get(context, R.string.gboard_patches_nemotron_wave_color));
            dialogTitle.setTextColor(textPrimary);
            dialogTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            dialogTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleParams.bottomMargin = dp(context, 10);
            card.addView(dialogTitle, titleParams);

            card.addView(scrollView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout buttonBar = new LinearLayout(context);
            buttonBar.setOrientation(LinearLayout.HORIZONTAL);
            buttonBar.setGravity(Gravity.END);
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            barParams.topMargin = dp(context, 12);

            TextView cancelButton = new TextView(context);
            cancelButton.setText(GboardSettingsText.get(context, R.string.gboard_patches_dialog_cancel));
            cancelButton.setTextColor(nightMode ? 0xFFA8C7FA : 0xFF0B57D0);
            cancelButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            cancelButton.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            cancelButton.setMinimumHeight(dp(context, 44));
            cancelButton.setGravity(Gravity.CENTER);
            cancelButton.setPadding(dp(context, 16), dp(context, 10), dp(context, 16), dp(context, 10));
            if (hasSelectableBg && selectableBg.resourceId != 0) {
                cancelButton.setBackgroundResource(selectableBg.resourceId);
            }
            cancelButton.setClickable(true);
            cancelButton.setFocusable(true);
            cancelButton.setOnClickListener(v -> {
                if (dialogHolder[0] != null) {
                    dialogHolder[0].dismiss();
                }
            });
            buttonBar.addView(cancelButton);
            card.addView(buttonBar, barParams);

            Dialog dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setContentView(card);
            dialog.setCancelable(true);
            dialog.setCanceledOnTouchOutside(true);
            dialogHolder[0] = dialog;
            dialog.setOnDismissListener(ignored -> onDismiss.run());
            try {
                Window window = dialog.getWindow();
                int dialogWidth = Math.min(
                        dp(context, 420),
                        Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.90f));
                if (window != null) {
                    window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    window.setDimAmount(0.45f);
                    window.setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                dialog.show();
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                return true;
            } catch (Throwable throwable) {
                Log.w(TAG, "Failed to show wave color dialog", throwable);
                onDismiss.run();
                return false;
            }
        });
    }

    private static Drawable buildWaveColorSwatch(
            GboardAdvancedVoiceSettings.WaveColor color, int strokeColor, int strokePx) {
        return new Drawable() {
            private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            {
                fillPaint.setStyle(Paint.Style.FILL);
                if (!color.usesThemeColor()) {
                    fillPaint.setColor(color.argb);
                }
                strokePaint.setStyle(Paint.Style.STROKE);
                strokePaint.setColor(strokeColor);
                strokePaint.setStrokeWidth(Math.max(1f, strokePx));
            }

            @Override
            public void draw(Canvas canvas) {
                Rect bounds = getBounds();
                float cx = bounds.exactCenterX();
                float cy = bounds.exactCenterY();
                float radius = Math.min(bounds.width(), bounds.height()) / 2f;
                if (radius <= 0f) {
                    return;
                }
                if (color.usesThemeColor() && fillPaint.getShader() == null) {
                    fillPaint.setShader(new SweepGradient(
                            cx,
                            cy,
                            new int[] { 0xFF4285F4, 0xFFEA4335, 0xFFFBBC05, 0xFF34A853, 0xFF4285F4 },
                            null));
                }
                canvas.drawCircle(cx, cy, Math.max(0f, radius - strokePaint.getStrokeWidth() / 2f), fillPaint);
                canvas.drawCircle(cx, cy, Math.max(0f, radius - strokePaint.getStrokeWidth() / 2f), strokePaint);
            }

            @Override
            public void setAlpha(int alpha) {
                fillPaint.setAlpha(alpha);
                strokePaint.setAlpha(alpha);
            }

            @Override
            public void setColorFilter(ColorFilter colorFilter) {
                fillPaint.setColorFilter(colorFilter);
                strokePaint.setColorFilter(colorFilter);
            }

            @Override
            public int getOpacity() {
                return PixelFormat.TRANSLUCENT;
            }
        };
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static long totalLocalStorageBytes(Context appContext) {
        long total = Nemotron.getInstance(appContext.getFilesDir()).storageBytes();
        for (var model : LocalDictationFormatter.Model.values()) {
            total += LocalDictationFormatter.storageBytes(appContext, model);
        }
        return total;
    }

    private final class LocalDictionarySettingsFeature implements GboardPatchesSettingsContract.Feature {
        @Override
        public String getEntryTitle() {
            return GboardSettingsText.get(null, R.string.gboard_patches_local_dict_title);
        }

        @Override
        public String getEntrySummary() {
            return GboardSettingsText.get(null, R.string.gboard_patches_local_dict_nav_summary);
        }

        @Override
        public GboardPatchesSettingsContract.Screen buildScreen(
                GboardPatchesSettingsContract.FeatureHost host) {
            if (host == null || host.getContext() == null) {
                return buildErrorScreen();
            }
            Context context = host.getContext();
            Context appContext = context.getApplicationContext();
            String title = GboardSettingsText.get(context, R.string.gboard_patches_local_dict_title);

            List<GboardPatchesSettingsContract.Row> sourceRows = new ArrayList<>();
            sourceRows.add(new GboardPatchesSettingsContract.ToggleRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_system_toggle),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_system_summary),
                    true,
                    GboardAdvancedVoiceSettings.usesSystemUserDictionary(appContext),
                    enabled -> GboardAdvancedVoiceSettings.setUsesSystemUserDictionary(appContext, enabled)));
            sourceRows.add(new GboardPatchesSettingsContract.PrimaryCommandRow(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_add_title),
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_add_summary),
                    true,
                    () -> GboardPatchesSettingsContract.showTextInputDialog(
                            host,
                            GboardSettingsText.get(context, R.string.gboard_patches_local_dict_add_title),
                            GboardSettingsText.get(context, R.string.gboard_patches_local_dict_input_hint),
                            "",
                            value -> {
                                if (GboardAdvancedVoiceSettings.addCustomDictionaryEntry(appContext, value)) {
                                    refreshSafely(host);
                                }
                            })));

            List<String> dictEntries = GboardAdvancedVoiceSettings.customDictionaryEntries(appContext);
            List<GboardPatchesSettingsContract.Row> entryRows = new ArrayList<>();
            if (dictEntries.isEmpty()) {
                entryRows.add(new GboardPatchesSettingsContract.DetailRow(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_dict_empty_note),
                        null, true));
            } else {
                for (String entry : dictEntries) {
                    String display = LocalDictationDictionary.formatEntryForDisplay(entry);
                    entryRows.add(new GboardPatchesSettingsContract.DangerRow(
                            display,
                            GboardSettingsText.get(context, R.string.gboard_patches_local_dict_entry_summary),
                            true,
                            () -> {
                                GboardAdvancedVoiceSettings.removeCustomDictionaryEntry(appContext, entry);
                                refreshSafely(host);
                            },
                            GboardSettingsText.format(
                                    context, R.string.gboard_patches_local_dict_remove_confirm_title, display),
                            GboardSettingsText.get(
                                    context, R.string.gboard_patches_local_dict_remove_confirm_message)));
                }
            }

            List<GboardPatchesSettingsContract.Section> sections = Arrays.asList(
                    new GboardPatchesSettingsContract.Section(
                            GboardSettingsText.get(context, R.string.gboard_patches_local_dict_section_source),
                            sourceRows),
                    new GboardPatchesSettingsContract.Section(
                            GboardSettingsText.get(context, R.string.gboard_patches_local_dict_section_entries),
                            entryRows));
            return new GboardPatchesSettingsContract.Screen(
                    title,
                    null,
                    title,
                    GboardSettingsText.get(context, R.string.gboard_patches_local_dict_nav_summary),
                    Collections.emptyList(),
                    sections,
                    GboardPatchesSettingsContract.RefreshPolicy.none(),
                    GboardPatchesSettingsContract.PanelStyle.FLAT,
                    null,
                    false);
        }
    }

    private final class LocalModelsStorageSettingsFeature implements GboardPatchesSettingsContract.Feature {
        @Override
        public String getEntryTitle() {
            return GboardSettingsText.get(null, R.string.gboard_patches_local_models_manage_title);
        }

        @Override
        public String getEntrySummary() {
            return GboardSettingsText.get(null, R.string.gboard_patches_local_models_manage_summary);
        }

        @Override
        public GboardPatchesSettingsContract.Screen buildScreen(
                GboardPatchesSettingsContract.FeatureHost host) {
            if (host == null || host.getContext() == null) {
                return buildErrorScreen();
            }
            Context context = host.getContext();
            Context appContext = context.getApplicationContext();
            int progress = downloadProgress;
            int textProgress = formatterProgress;
            var downloading = downloadingFormatterModel;
            var activeModel = LocalDictationFormatter.activeModel(appContext);

            long nemotronBytes = Nemotron.getInstance(appContext.getFilesDir()).storageBytes();
            long totalBytes = totalLocalStorageBytes(appContext);
            String title = GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_title);
            String totalLabel = totalBytes == 0L
                    ? GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_empty)
                    : LocalDictationFormatter.formatStorageSize(totalBytes);

            List<GboardPatchesSettingsContract.Section> sections = new ArrayList<>();
            sections.add(new GboardPatchesSettingsContract.Section(
                    GboardSettingsText.get(context, R.string.gboard_patches_local_models_section_summary),
                    Collections.singletonList(new GboardPatchesSettingsContract.DetailRow(
                            GboardSettingsText.get(context, R.string.gboard_patches_local_models_total_title),
                            totalLabel,
                            true))));

            if (totalBytes > 0L) {
                List<GboardPatchesSettingsContract.Row> downloadedRows = new ArrayList<>();
                if (nemotronBytes > 0L) {
                    String nemotronName = GboardSettingsText.get(context, R.string.gboard_patches_nemotron_title);
                    String nemotronSize = LocalDictationFormatter.formatStorageSize(nemotronBytes);
                    downloadedRows.add(new GboardPatchesSettingsContract.DangerRow(
                            GboardSettingsText.format(
                                    context, R.string.gboard_patches_local_models_delete_title, nemotronName),
                            GboardSettingsText.format(
                                    context, R.string.gboard_patches_local_models_delete_summary, nemotronSize),
                            progress < 0,
                            () -> deleteInBackground(host, appContext, nemotronName,
                                    () -> Nemotron.getInstance(appContext.getFilesDir()).delete()),
                            GboardSettingsText.format(
                                    context, R.string.gboard_patches_local_models_delete_confirm_title,
                                    nemotronName),
                            GboardSettingsText.format(
                                    context, R.string.gboard_patches_local_models_delete_confirm_message,
                                    nemotronSize)));
                }
                for (var model : LocalDictationFormatter.Model.values()) {
                    long modelBytes = LocalDictationFormatter.storageBytes(appContext, model);
                    if (modelBytes > 0L) {
                        String modelName = GboardSettingsText.get(context, model.label);
                        String modelSize = LocalDictationFormatter.formatStorageSize(modelBytes);
                        int summaryRes = model == activeModel
                                ? R.string.gboard_patches_local_models_delete_active_summary
                                : R.string.gboard_patches_local_models_delete_summary;
                        downloadedRows.add(new GboardPatchesSettingsContract.DangerRow(
                                GboardSettingsText.format(
                                        context, R.string.gboard_patches_local_models_delete_title, modelName),
                                GboardSettingsText.format(context, summaryRes, modelSize),
                                !(textProgress >= 0 && downloading == model),
                                () -> deleteInBackground(host, appContext, modelName,
                                        () -> LocalDictationFormatter.deleteModel(appContext, model)),
                                GboardSettingsText.format(
                                        context, R.string.gboard_patches_local_models_delete_confirm_title,
                                        modelName),
                                GboardSettingsText.format(
                                        context, R.string.gboard_patches_local_models_delete_confirm_message,
                                        modelSize)));
                    }
                }
                sections.add(new GboardPatchesSettingsContract.Section(
                        GboardSettingsText.get(context, R.string.gboard_patches_local_models_section_list),
                        downloadedRows));
            }

            GboardPatchesSettingsContract.RefreshPolicy refreshPolicy = progress >= 0 || textProgress >= 0
                    ? GboardPatchesSettingsContract.RefreshPolicy.fullScreen(1000L)
                    : GboardPatchesSettingsContract.RefreshPolicy.none();
            return new GboardPatchesSettingsContract.Screen(
                    title,
                    null,
                    title,
                    GboardSettingsText.get(context, R.string.gboard_patches_local_models_manage_summary),
                    Collections.emptyList(),
                    sections,
                    refreshPolicy,
                    GboardPatchesSettingsContract.PanelStyle.FLAT,
                    null,
                    false);
        }
    }

    private void deleteInBackground(
            GboardPatchesSettingsContract.FeatureHost host,
            Context appContext,
            String modelName,
            java.util.function.BooleanSupplier deleter) {
        Nemotron.WORKER.execute(() -> {
            boolean deleted = false;
            try {
                deleted = deleter.getAsBoolean();
            } catch (RuntimeException error) {
                Log.w(TAG, "Could not delete local model", error);
            }
            boolean result = deleted;
            new Handler(Looper.getMainLooper()).post(() -> {
                GboardPatchesSettingsContract.showMessage(
                        host,
                        GboardSettingsText.format(
                                appContext,
                                result
                                        ? R.string.gboard_patches_local_models_deleted_toast
                                        : R.string.gboard_patches_local_models_delete_failed_toast,
                                modelName));
                refreshSafely(host);
            });
        });
    }

    private static CharSequence waveColorLabel(
            Context context, GboardAdvancedVoiceSettings.WaveColor color) {
        if (color.usesThemeColor()) {
            return GboardSettingsText.get(context, color.label);
        }
        SpannableString label = new SpannableString(
                "●  " + GboardSettingsText.get(context, color.label));
        label.setSpan(new ForegroundColorSpan(color.argb), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new RelativeSizeSpan(1.4f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private static synchronized void startNemotronDownload(Context context) {
        if (downloadProgress >= 0) return;
        downloadProgress = 0;
        Nemotron.WORKER.execute(() -> {
            try {
                Nemotron model = Nemotron.getInstance(context.getFilesDir());
                if (!model.installed()) {
                    model.install(percent -> downloadProgress = Math.min(99, percent));
                }
                downloadProgress = DOWNLOAD_IDLE;
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not download Nemotron", error);
                downloadProgress = DOWNLOAD_FAILED;
            }
        });
    }

    private static synchronized void startFormatterDownload(
            Context context, LocalDictationFormatter.Model model) {
        if (formatterProgress >= 0 || model == null) return;
        formatterProgress = 0;
        downloadingFormatterModel = model;
        Nemotron.WORKER.execute(() -> {
            try {
                LocalDictationFormatter.install(context, model,
                        percent -> formatterProgress = Math.min(99, percent));
                formatterProgress = DOWNLOAD_IDLE;
            } catch (IOException | RuntimeException error) {
                Log.w(TAG, "Could not download local dictation formatter", error);
                formatterProgress = DOWNLOAD_FAILED;
            } finally {
                downloadingFormatterModel = null;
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
                Collections.emptyList(),
                GboardPatchesSettingsContract.RefreshPolicy.none(),
                GboardPatchesSettingsContract.PanelStyle.FLAT,
                null,
                !localOnly);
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
