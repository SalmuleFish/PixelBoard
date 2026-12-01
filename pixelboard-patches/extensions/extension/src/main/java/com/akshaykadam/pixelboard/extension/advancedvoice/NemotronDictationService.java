package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.app.Service;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Process;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NemotronDictationService extends Service {
    private static final String TAG = "NemotronDictation";
    static final String MODEL_AUTHORITY = "com.akshaykadam.pixelboard.nemotron";
    static final String PEER_PACKAGE = "app.transcrypting.mobile";
    private static final String MODEL_TYPE = "application/vnd.nemotron.es-7691099";
    private static final int START = 1;
    private static final int TRANSCRIBE_WAV = 4;
    private static final int READY = 1;
    private static final int RESULT = 2;
    private static final int ERROR = 3;
    private static final int PROGRESS = 4;
    private static final int TEXT = 5;
    private static final int MAX_PCM_BYTES = Nemotron.SAMPLE_RATE * 2
            * GboardNemotronDictationRuntime.MAX_CAPTURE_SECONDS;
    private static final long CAPTURE_TIMEOUT_MS = (GboardNemotronDictationRuntime.MAX_CAPTURE_SECONDS + 5) * 1000L;

    private final ExecutorService captureWorker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper(), this::handleRequest);
    private final Messenger messenger = new Messenger(main);
    private ParcelFileDescriptor.AutoCloseInputStream active;

    @Override
    public void onCreate() {
        super.onCreate();
        File[] stale = getCacheDir().listFiles((dir, name) ->
                name.startsWith("dictation-") && name.endsWith(".wav"));
        if (stale != null) {
            for (File file : stale) {
                file.delete();
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    private boolean handleRequest(Message message) {
        Messenger client = message.replyTo;
        if ((message.what != START && message.what != TRANSCRIBE_WAV) || client == null) return false;
        if (message.sendingUid != Process.myUid()) {
            String[] packages = getPackageManager().getPackagesForUid(message.sendingUid);
            if (packages == null || !Arrays.asList(packages).contains(PEER_PACKAGE)) {
                reply(client, ERROR, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, "");
                return true;
            }
        }
        if (!(message.getData().getParcelable("audio") instanceof ParcelFileDescriptor pipe)) {
            reply(client, ERROR, SpeechRecognizer.ERROR_AUDIO, "");
            return true;
        }
        var input = new ParcelFileDescriptor.AutoCloseInputStream(pipe);
        Nemotron model = Nemotron.getInstance(getFilesDir());
        if (active != null) {
            close(input);
            reply(client, ERROR, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, "");
        } else if (!model.installed()) {
            close(input);
            reply(client, ERROR, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, "");
        } else if (message.what == TRANSCRIBE_WAV) {
            active = input;
            Nemotron.WORKER.execute(() -> transcribeWav(input, client, model));
        } else {
            active = input;
            if (reply(client, READY, 0, "")) {
                main.postAtTime(() -> {
                    close(input);
                    finish(input, client, ERROR, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, "");
                }, input, SystemClock.uptimeMillis() + CAPTURE_TIMEOUT_MS);
                captureWorker.execute(() -> receive(input, client, model));
            } else {
                active = null;
                close(input);
            }
        }
        return true;
    }

    private void receive(ParcelFileDescriptor.AutoCloseInputStream input, Messenger client, Nemotron model) {
        File audio = null;
        try (input) {
            audio = File.createTempFile("dictation-", ".wav", getCacheDir());
            try (RandomAccessFile wav = new RandomAccessFile(audio, "rw")) {
                wav.seek(Nemotron.HEADER_BYTES);
                byte[] buffer = new byte[8192];
                int bytes = 0;
                while (bytes < MAX_PCM_BYTES) {
                    int count = input.read(buffer, 0, Math.min(buffer.length, MAX_PCM_BYTES - bytes));
                    if (count == -1) break;
                    if (bytes == 0 && !model.loaded()) Nemotron.WORKER.execute(() -> preload(model));
                    wav.write(buffer, 0, count);
                    bytes += count;
                }
                if (bytes == 0) {
                    fail(input, client, SpeechRecognizer.ERROR_NO_MATCH);
                    return;
                }
                if ((bytes & 1) != 0) throw new IOException("Incomplete PCM sample");
                wav.seek(0);
                wav.write(wavHeader(bytes));
            }
            main.removeCallbacksAndMessages(input);
            File captured = audio;
            long stoppedAt = SystemClock.elapsedRealtime();
            Nemotron.WORKER.execute(() -> transcribe(input, client, model, captured, stoppedAt));
            audio = null;
        } catch (IOException | RuntimeException error) {
            Log.d(TAG, "Dictation stream ended: " + error.getMessage());
            fail(input, client, SpeechRecognizer.ERROR_AUDIO);
        } finally {
            if (audio != null) audio.delete();
        }
    }

    private static void preload(Nemotron model) {
        try {
            long loadMs = model.load();
            if (loadMs > 0) Log.i(TAG, "Nemotron preloaded during dictation in " + loadMs + " ms");
        } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.w(TAG, "Nemotron preload failed", error);
        }
    }

    private void transcribe(ParcelFileDescriptor.AutoCloseInputStream input, Messenger client,
            Nemotron model, File audio, long stoppedAt) {
        try (FileInputStream file = new FileInputStream(audio)) {
            Nemotron.Transcription result = model.transcribe(file.getChannel(), ignored -> {});
            Log.i(TAG, "Nemotron dictation: audio=" + result.audioSeconds + "s, load="
                    + result.modelLoadMs + "ms, after stop="
                    + (SystemClock.elapsedRealtime() - stoppedAt) + "ms");
            if (result.text.trim().isEmpty()) fail(input, client, SpeechRecognizer.ERROR_NO_MATCH);
            else main.post(() -> finish(input, client, RESULT, 0, result.text));
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.w(TAG, "Nemotron dictation failed", error);
            fail(input, client, SpeechRecognizer.ERROR_SERVER);
        } finally {
            audio.delete();
        }
    }

    private void transcribeWav(ParcelFileDescriptor.AutoCloseInputStream input, Messenger client, Nemotron model) {
        try (input) {
            Nemotron.Transcription result = model.transcribe(input.getChannel(),
                    percent -> reply(client, PROGRESS, percent, ""));
            for (int start = 0; start < result.text.length(); start += 16_000) {
                if (!reply(client, TEXT, 0, result.text.substring(start, Math.min(start + 16_000,
                        result.text.length())))) break;
            }
            Message response = Message.obtain(null, RESULT);
            response.getData().putDouble("audioSeconds", result.audioSeconds);
            response.getData().putLong("modelLoadMs", result.modelLoadMs);
            main.post(() -> {
                if (active != input) return;
                active = null;
                try {
                    client.send(response);
                } catch (RemoteException disconnected) {
                    response.recycle();
                }
            });
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
            Log.w(TAG, "Nemotron transcription failed", error);
            fail(input, client, SpeechRecognizer.ERROR_SERVER);
        }
    }

    private static byte[] wavHeader(int bytes) {
        return ByteBuffer.allocate(Nemotron.HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                .put(new byte[]{'R', 'I', 'F', 'F'}).putInt(bytes + 36)
                .put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}).putInt(16)
                .putShort((short) 1).putShort((short) 1)
                .putInt(Nemotron.SAMPLE_RATE).putInt(Nemotron.SAMPLE_RATE * 2).putShort((short) 2)
                .putShort((short) 16).put(new byte[]{'d', 'a', 't', 'a'}).putInt(bytes).array();
    }

    private void fail(ParcelFileDescriptor.AutoCloseInputStream input, Messenger client, int error) {
        main.post(() -> finish(input, client, ERROR, error, ""));
    }

    private void finish(ParcelFileDescriptor.AutoCloseInputStream input, Messenger client,
            int message, int error, String text) {
        if (active != input) return;
        active = null;
        main.removeCallbacksAndMessages(input);
        reply(client, message, error, text);
    }

    private static boolean reply(Messenger client, int what, int error, String text) {
        Message response = Message.obtain(null, what, error, 0);
        if (!text.isEmpty()) response.getData().putString("text", text);
        try {
            client.send(response);
            return true;
        } catch (RemoteException disconnected) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        if (active != null) {
            main.removeCallbacksAndMessages(active);
            close(active);
        }
        active = null;
        captureWorker.shutdown();
        super.onDestroy();
    }

    private static void close(ParcelFileDescriptor.AutoCloseInputStream input) {
        try {
            input.close();
        } catch (IOException ignored) {
        }
    }

    static boolean remoteAvailable(Context context, String authority) {
        try {
            Uri model = Uri.parse("content://" + authority + "/model");
            return MODEL_TYPE.equals(context.getContentResolver().getType(model));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public static final class Status extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        @Override public String getType(Uri uri) {
            Context context = getContext();
            if ("/text".equals(uri.getPath()) && context != null && LocalDictationFormatter.installed(context)) {
                return LocalTextService.MODEL_TYPE;
            }
            return "/model".equals(uri.getPath()) && context != null
                    && Nemotron.getInstance(context.getFilesDir()).installed() ? MODEL_TYPE : null;
        }

        @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args,
                String order) { return null; }
        @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
        @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
        @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    }
}
