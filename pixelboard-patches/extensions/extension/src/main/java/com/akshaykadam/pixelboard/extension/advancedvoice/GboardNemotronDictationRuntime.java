package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.Toast;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class GboardNemotronDictationRuntime implements ServiceConnection {
    private static final ComponentName TRANSCRYPTING_SERVICE = new ComponentName(
            "app.transcrypting.mobile", "app.transcrypting.mobile.NemotronDictationService");
    private static final String TRANSCRYPTING_AUTHORITY = "app.transcrypting.mobile.nemotron";
    private static final int START = 1;
    private static final int READY = 1;
    private static final int RESULT = 2;
    private static final int ERROR = 3;
    private static final int SAMPLE_RATE = 16_000;
    private static final long MAX_CAPTURE_MS = 60_000;
    private static final long KEEP_WARM_MS = 60_000;
    private static GboardNemotronDictationRuntime active;
    private static GboardNemotronDictationRuntime retained;

    private final InputMethodService ime;
    private final Context context;
    private InputConnection connection;
    private final Handler main = new Handler(Looper.getMainLooper(), this::handleReply);
    private final Messenger client = new Messenger(main);
    private final Runnable releaseBinding = this::unbind;
    private ParcelFileDescriptor input;
    private ParcelFileDescriptor output;
    private boolean bound;
    private boolean recording;
    private volatile boolean stopping;
    private volatile boolean cancelled;
    private Toast status;

    private GboardNemotronDictationRuntime(InputMethodService ime, InputConnection connection) {
        this.ime = ime;
        this.context = ime.getApplicationContext();
        this.connection = connection;
    }

    public static boolean onMicPressed(InputMethodService ime) {
        if (active != null) {
            active.stop();
            return true;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || ime.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        InputConnection connection = ime.getCurrentInputConnection();
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        if (connection == null || editor == null || !acceptsDictation(editor.inputType)) return false;
        var session = new GboardNemotronDictationRuntime(ime, connection);
        if (localModelAvailable(session.context) && session.bind(localService(session.context))) {
            return true;
        }
        return peerModelAvailable(session.context) && session.bind(TRANSCRYPTING_SERVICE);
    }

    static boolean supportsLocalModel(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && Process.is64Bit()
                && Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a")
                && isServiceEnabled(context, localService(context));
    }

    static boolean localModelAvailable(Context context) {
        return supportsLocalModel(context) && Nemotron.getInstance(context.getFilesDir()).installed();
    }

    static boolean peerModelAvailable(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && isServiceEnabled(context, TRANSCRYPTING_SERVICE)
                && NemotronDictationService.remoteAvailable(context, TRANSCRYPTING_AUTHORITY);
    }

    private static ComponentName localService(Context context) {
        return new ComponentName(context, NemotronDictationService.class);
    }

    private static boolean isServiceEnabled(Context context, ComponentName component) {
        try {
            return context.getPackageManager().getServiceInfo(component, 0).enabled;
        } catch (PackageManager.NameNotFoundException | SecurityException error) {
            return false;
        }
    }

    private boolean bind(ComponentName component) {
        try {
            bound = context.bindService(new Intent().setComponent(component), this,
                    Context.BIND_AUTO_CREATE);
            if (bound) active = this;
            return bound;
        } catch (SecurityException error) {
            return false;
        } finally {
            if (!bound) {
                try {
                    context.unbindService(this);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    public static void cancel() {
        if (active != null) active.finish(false);
    }

    private static boolean acceptsDictation(int inputType) {
        int type = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        return type == InputType.TYPE_CLASS_TEXT
                && variation != InputType.TYPE_TEXT_VARIATION_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder service) {
        if (active != this) return;
        if (retained != null) retained.unbind();
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            input = pipe[0];
            output = pipe[1];
            Message request = Message.obtain(null, START);
            request.getData().putParcelable("audio", input);
            request.replyTo = client;
            new Messenger(service).send(request);
        } catch (IOException | RemoteException error) {
            onError(SpeechRecognizer.ERROR_SERVER);
        }
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
        onError(SpeechRecognizer.ERROR_SERVER);
    }

    @Override
    public void onNullBinding(ComponentName name) {
        onError(SpeechRecognizer.ERROR_SERVER);
    }

    @Override
    public void onBindingDied(ComponentName name) {
        onError(SpeechRecognizer.ERROR_SERVER);
    }

    private boolean handleReply(Message message) {
        if (active != this) return true;
        switch (message.what) {
            case READY -> {
                recording = true;
                new Thread(() -> record(output), "PixelBoard dictation").start();
            }
            case RESULT -> {
                String text = message.getData().getString("text", "");
                InputConnection target = connection;
                finish(true);
                if (!text.isEmpty() && ime.getCurrentInputConnection() == target) {
                    target.finishComposingText();
                    if (needsLeadingSpace(target, text, ime.getCurrentInputEditorInfo())) {
                        text = " " + text;
                    }
                    target.commitText(text, 1);
                }
            }
            case ERROR -> onError(message.arg1);
            default -> { return false; }
        }
        return true;
    }

    private static boolean needsLeadingSpace(InputConnection target, String text, EditorInfo editor) {
        if (editor == null || !Character.isLetterOrDigit(text.charAt(0))) return false;
        int variation = editor.inputType & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_URI
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) return false;
        CharSequence selected = target.getSelectedText(0);
        if (selected != null && selected.length() > 0) return false;
        CharSequence before = target.getTextBeforeCursor(1, 0);
        if (before == null || before.length() == 0) return false;
        char previous = before.charAt(0);
        return Character.isLetterOrDigit(previous) || ".,;:!?".indexOf(previous) >= 0;
    }

    @SuppressLint("MissingPermission")
    private void record(ParcelFileDescriptor pipe) {
        AudioRecord recorder = null;
        var stream = new ParcelFileDescriptor.AutoCloseOutputStream(pipe);
        try {
            int channels = AudioFormat.CHANNEL_IN_MONO;
            int format = AudioFormat.ENCODING_PCM_16BIT;
            int minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, channels, format);
            if (minBuffer <= 0) throw new IOException("Unsupported microphone format");
            recorder = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                            .setChannelMask(channels).setEncoding(format).build())
                    .setBufferSizeInBytes(Math.max(minBuffer, 8192))
                    .build();
            if (!stopping) recorder.startRecording();
            if (!stopping && recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("Microphone did not start");
            }
            main.post(() -> {
                if (active == this && !stopping) show("Nemotron escuchando. Toca el micrófono para terminar.");
            });
            short[] samples = new short[1600];
            ByteBuffer pcm = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            long deadline = SystemClock.elapsedRealtime() + MAX_CAPTURE_MS;
            while (!stopping && SystemClock.elapsedRealtime() < deadline) {
                int count = recorder.read(samples, 0, samples.length, AudioRecord.READ_BLOCKING);
                if (count < 0) throw new IOException("Microphone read failed");
                pcm.asShortBuffer().put(samples, 0, count);
                stream.write(pcm.array(), 0, count * 2);
            }
            if (cancelled) pipe.closeWithError("Dictation cancelled");
            else main.post(this::stop);
        } catch (IOException | RuntimeException error) {
            try {
                pipe.closeWithError("Microphone unavailable");
            } catch (IOException ignored) {
            }
            int code = error instanceof SecurityException
                    ? SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS : SpeechRecognizer.ERROR_AUDIO;
            main.post(() -> onError(code));
        } finally {
            if (recorder != null) recorder.release();
            try {
                stream.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void stop() {
        if (active != this || stopping) return;
        stopping = true;
        show("Transcribiendo con Nemotron…");
    }

    private void onError(int error) {
        if (retained == this) unbind();
        if (active != this) return;
        finish(error == SpeechRecognizer.ERROR_NO_MATCH);
        show(switch (error) {
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Revisa el modelo Nemotron en los ajustes de PixelBoard.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Permite el micrófono para dictar.";
            case SpeechRecognizer.ERROR_NO_MATCH -> "Nemotron no detectó voz.";
            default -> "No se pudo completar el dictado con Nemotron.";
        });
    }

    private void finish(boolean keepWarm) {
        active = null;
        connection = null;
        cancelled = true;
        stopping = true;
        if (status != null) status.cancel();
        if (keepWarm && bound) {
            retained = this;
            main.postDelayed(releaseBinding, KEEP_WARM_MS);
        } else {
            unbind();
        }
        if (input != null) {
            try {
                input.close();
            } catch (IOException ignored) {
            }
        }
        if (!recording && output != null) {
            try {
                output.closeWithError("Dictation cancelled");
            } catch (IOException ignored) {
            }
        }
    }

    private void unbind() {
        main.removeCallbacks(releaseBinding);
        if (retained == this) retained = null;
        if (bound) {
            bound = false;
            context.unbindService(this);
        }
    }

    private void show(String message) {
        if (status != null) status.cancel();
        status = Toast.makeText(ime, message, Toast.LENGTH_SHORT);
        status.show();
    }
}
