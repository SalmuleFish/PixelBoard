package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.util.Log;

import com.google.mlkit.genai.common.FeatureStatus;
import com.google.mlkit.genai.prompt.GenerateContentRequest;
import com.google.mlkit.genai.prompt.Generation;
import com.google.mlkit.genai.prompt.GenerationConfig;
import com.google.mlkit.genai.prompt.ModelConfig;
import com.google.mlkit.genai.prompt.ModelPreference;
import com.google.mlkit.genai.prompt.ModelReleaseStage;
import com.google.mlkit.genai.prompt.TextPart;
import com.google.mlkit.genai.prompt.java.GenerativeModelFutures;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class GeminiNanoFormatter {
    private static final String PROMPT = """
            Edit this dictation in its original language. Return only the text to insert, without
            an introduction or surrounding quotes. Fix punctuation and capitalization and remove
            hesitation fillers. If the speaker explicitly says to keep only what comes after a cue,
            omit the preamble and the cue. When the speaker corrects themself, keep only the final correction.
            Follow explicit formatting directions, such as making a list. If asked to insert a
            definition, put the concise definition in place of the direction. Do not answer
            ordinary questions that are part of the dictated message or invent missing details.

            Dictation:
            """;
    private static GenerativeModelFutures client;

    private GeminiNanoFormatter() {
    }

    static boolean warmUp(Context context) {
        return run(context, null, SystemClock.elapsedRealtime() + 900) != null;
    }

    static String format(Context context, String transcript, long deadline) {
        return run(context, transcript, deadline);
    }

    private static String run(Context context, String transcript, long deadline) {
        if (deadline <= SystemClock.elapsedRealtime()) return null;
        try {
            context.getPackageManager().getApplicationInfo("com.google.android.aicore", 0);
            if (client == null) {
                var model = new ModelConfig.Builder();
                model.setReleaseStage(ModelReleaseStage.PREVIEW);
                model.setPreference(ModelPreference.FAST);
                var config = new GenerationConfig.Builder();
                config.setModelConfig(model.build());
                client = GenerativeModelFutures.from(Generation.INSTANCE.getClient(config.build()));
            }
            if (await(client.checkStatus(), deadline) != FeatureStatus.AVAILABLE) return null;
            if (transcript == null) {
                await(client.warmup(), deadline);
                return "";
            }
            var request = new GenerateContentRequest.Builder(new TextPart(PROMPT + transcript));
            request.setTemperature(0.1f);
            request.setMaxOutputTokens(Math.min(1024, transcript.length() + 128));
            var response = await(client.generateContent(request.build()), deadline);
            if (response.getCandidates().isEmpty()) return null;
            String result = response.getCandidates().get(0).getText().trim();
            return result.isEmpty() ? null : result;
        } catch (PackageManager.NameNotFoundException | TimeoutException ignored) {
            return null;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | RuntimeException | LinkageError error) {
            Throwable cause = error.getCause() == null ? error : error.getCause();
            Log.d("PixelBoardNemotron", "AICore unavailable: " + cause.getClass().getSimpleName());
            return null;
        }
    }

    private static <T> T await(Future<T> operation, long deadline)
            throws ExecutionException, InterruptedException, TimeoutException {
        try {
            return operation.get(Math.max(0, deadline - SystemClock.elapsedRealtime()),
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException | TimeoutException error) {
            operation.cancel(true);
            throw error;
        }
    }
}
