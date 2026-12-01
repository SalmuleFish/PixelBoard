package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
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
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.speech.SpeechRecognizer;
import android.util.Log;
import android.view.View;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.Future;

public final class GboardNemotronDictationRuntime implements ServiceConnection {
    private static final int START = 1;
    private static final int READY = 1;
    private static final int RESULT = 2;
    private static final int ERROR = 3;
    private static final int SAMPLE_RATE = 16_000;
    static final int MAX_CAPTURE_SECONDS = 5 * 60;
    private static final long MAX_CAPTURE_MS = MAX_CAPTURE_SECONDS * 1000L;
    private static final long KEEP_WARM_MS = 60_000;
    private static volatile GboardNemotronDictationRuntime active;
    private static GboardNemotronDictationRuntime retained;
    private static PorterDuffColorFilter waveFilter;
    private static int waveFilterColor;

    private final Context context;
    private final NativeCallbacks callbacks;
    private final byte[] replay;
    private final Handler main = new Handler(Looper.getMainLooper(), this::handleReply);
    private final Messenger client = new Messenger(main);
    private final Runnable releaseBinding = this::unbind;
    private Future<?> formatting;
    private Runnable formatFallback;
    private ParcelFileDescriptor input;
    private ParcelFileDescriptor output;
    private boolean bound;
    private boolean recording;
    private volatile boolean stopping;
    private volatile boolean cancelled;

    private GboardNemotronDictationRuntime(Context context, NativeCallbacks callbacks, byte[] replay) {
        this.context = context;
        this.callbacks = callbacks;
        this.replay = replay;
    }

    public static boolean shouldUseNemotron(Context context) {
        return selectedService(context) != null;
    }

    public static Object createRecognizer(Context context, Class<?> recognizer, Object type) {
        Context application = context.getApplicationContext();
        ComponentName service = selectedService(application);
        if (service == null) return null;
        return Proxy.newProxyInstance(recognizer.getClassLoader(), new Class<?>[]{recognizer},
                new NativeRecognizer(application, service, type));
    }

    private static ComponentName selectedService(Context context) {
        if (!GboardAdvancedVoiceSettings.localDictationEnabled(context)
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED
                || !prefersLocal(context)) return null;
        return localModelAvailable(context) ? localService(context) : null;
    }

    private static boolean prefersLocal(Context context) {
        if (GboardAdvancedVoiceSettings.prefersNemotron(context)) return true;
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities network = connectivity == null
                ? null : connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return network == null || !network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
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

    private static final class NativeRecognizer implements InvocationHandler {
        private final Context context;
        private final ComponentName service;
        private final Object type;
        private final Handler main = new Handler(Looper.getMainLooper());
        private GboardNemotronDictationRuntime session;

        NativeRecognizer(Context context, ComponentName service, Object type) {
            this.context = context;
            this.service = service;
            this.type = type;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> "PixelBoard Nemotron";
                };
            }
            if (method.getReturnType().isInstance(type)) return type;
            if (method.getReturnType() == byte[].class) return new byte[0];
            int count = method.getParameterCount();
            if (count == 3 || count == 4) {
                NativeCallbacks callbacks = new NativeCallbacks(
                        method.getParameterTypes()[count - 1], args[count - 1]);
                byte[] replay = count == 4 ? (byte[]) args[0] : null;
                main.post(() -> {
                    if (active != null) active.finish(false);
                    session = new GboardNemotronDictationRuntime(context, callbacks, replay);
                    if (!session.bind(service)) callbacks.error("OTHER");
                });
            } else {
                main.post(() -> {
                    if (session == null || active != session) return;
                    if (count == 1) session.stop();
                    else session.finish(false);
                });
            }
            return null;
        }
    }

    private static final class NativeCallbacks {
        private final Class<?> type;
        private final Object callback;

        NativeCallbacks(Class<?> type, Object callback) {
            this.type = type;
            this.callback = callback;
        }

        void emit(String method) {
            emit(method, new Class<?>[0]);
        }

        void level(int level) {
            emit("e", new Class<?>[]{int.class}, level);
        }

        void error(String name) {
            try {
                Method error = callbackMethod("b");
                for (Object value : error.getParameterTypes()[0].getEnumConstants()) {
                    if (((Enum<?>) value).name().equals(name)) {
                        error.invoke(callback, value);
                        return;
                    }
                }
            } catch (ReflectiveOperationException error) {
                Log.e("PixelBoardNemotron", "Rambler error callback failed", error);
            }
            emit("i");
        }

        void result(String text) {
            try {
                Method receive = callbackMethod("j");
                Class<?> resultType = receive.getParameterTypes()[0];
                boolean latest = resultType.getName().equals("aaks");
                String builderFactory = latest ? "n" : "l";
                Class<?> spanType = Class.forName(latest ? "aakw" : "aary", false, type.getClassLoader());
                Class<?> actionType = spanType.getField("j").getType();
                Object action = builder(actionType, builderFactory);
                Object actionMessage = draft(action);
                actionType.getField("b").setInt(actionMessage, 0x09);
                actionType.getField("c").setInt(actionMessage, 2);
                actionType.getField("d").set(actionMessage, text);

                Object span = builder(spanType, builderFactory);
                Object spanMessage = draft(span);
                spanType.getField("b").setInt(spanMessage, 0x43);
                spanType.getField("c").set(spanMessage, text);
                spanType.getField("d").setBoolean(spanMessage, true);
                spanType.getField("j").set(spanMessage, build(action));

                Object result = builder(resultType, builderFactory);
                result.getClass().getMethod(latest ? "cg" : "ch", spanType).invoke(result, build(span));
                receive.invoke(callback, build(result));
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.e("PixelBoardNemotron", "Rambler transcript could not be delivered", error);
                error("OTHER");
                return;
            }
            emit("i");
        }

        private static Object builder(Class<?> message, String factory) throws ReflectiveOperationException {
            return message.getMethod(factory).invoke(message.getField("a").get(null));
        }

        private static Object draft(Object builder) throws ReflectiveOperationException {
            Method copyOnWrite = builder.getClass().getDeclaredMethod("t");
            copyOnWrite.setAccessible(true);
            copyOnWrite.invoke(builder);
            return builder.getClass().getField("b").get(builder);
        }

        private static Object build(Object builder) throws ReflectiveOperationException {
            return builder.getClass().getMethod("o").invoke(builder);
        }

        private Method callbackMethod(String name) throws NoSuchMethodException {
            for (Method method : type.getDeclaredMethods()) {
                if (method.getName().equals(name)) {
                    method.setAccessible(true);
                    return method;
                }
            }
            throw new NoSuchMethodException(name);
        }

        private void emit(String name, Class<?>[] parameters, Object... args) {
            try {
                Method method = type.getDeclaredMethod(name, parameters);
                method.setAccessible(true);
                method.invoke(callback, args);
            } catch (ReflectiveOperationException error) {
                Log.e("PixelBoardNemotron", "Rambler callback failed: " + name, error);
            }
        }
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
                LocalDictationFormatter.warmUp(context);
            }
            case RESULT -> {
                String transcript = message.getData().getString("text", "");
                if (formatting != null) return true;
                if (transcript.trim().isEmpty()) {
                    callbacks.error("NO_SPEECH_DETECTED");
                    finish(true);
                } else {
                    String prepared = LocalDictationFormatter.prepare(context, transcript);
                    if (prepared == null) {
                        deliverResult(new LocalDictationFormatter.Result(
                                transcript, LocalDictationFormatter.Source.RAW));
                    } else {
                        formatting = LocalDictationFormatter.format(context, prepared,
                                result -> main.post(() -> deliverResult(result)));
                        formatFallback = () -> deliverResult(LocalDictationFormatter.basicFormat(prepared));
                        main.postDelayed(formatFallback, LocalDictationFormatter.timeoutMs(context));
                    }
                }
            }
            case ERROR -> onError(message.arg1);
            default -> { return false; }
        }
        return true;
    }

    @SuppressLint("MissingPermission")
    private void record(ParcelFileDescriptor pipe) {
        AudioRecord recorder = null;
        var stream = new ParcelFileDescriptor.AutoCloseOutputStream(pipe);
        try {
            if (replay != null) {
                main.post(this::startListening);
                stream.write(replay);
                main.post(this::stop);
                return;
            }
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
            main.post(this::startListening);
            short[] samples = new short[480];
            ByteBuffer pcm = ByteBuffer.allocate(samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            long deadline = SystemClock.elapsedRealtime() + MAX_CAPTURE_MS;
            int remaining = SAMPLE_RATE * MAX_CAPTURE_SECONDS;
            float smoothedLevel = 0f;
            while (!stopping && remaining > 0 && SystemClock.elapsedRealtime() < deadline) {
                int count = recorder.read(samples, 0, Math.min(samples.length, remaining),
                        AudioRecord.READ_BLOCKING);
                if (count < 0) throw new IOException("Microphone read failed");
                pcm.asShortBuffer().put(samples, 0, count);
                stream.write(pcm.array(), 0, count * 2);
                remaining -= count;
                smoothedLevel = computeWaveLevel(samples, count, smoothedLevel);
                int level = Math.round(smoothedLevel);
                main.post(() -> {
                    if (active == this && !stopping) callbacks.level(level);
                });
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

    static float computeWaveLevel(short[] samples, int count, float previousLevel) {
        if (samples == null || count <= 0) return 0f;
        double sumSquares = 0.0;
        for (int index = 0; index < count; index++) {
            double sample = samples[index];
            sumSquares += sample * sample;
        }
        double rms = Math.sqrt(sumSquares / count);
        double db = 20.0 * Math.log10(Math.max(rms, 1.0) / 32768.0);
        float raw = (float) Math.max(0.0, Math.min(100.0, (db + 48.0) * (100.0 / 32.0)));
        float alpha = raw >= previousLevel ? 0.78f : 0.45f;
        return previousLevel + alpha * (raw - previousLevel);
    }

    private void startListening() {
        if (active != this || stopping) return;
        callbacks.emit("g");
        callbacks.emit("a");
        callbacks.emit("d");
    }

    private void stop() {
        if (active != this || stopping) return;
        stopping = true;
        callbacks.emit("h");
    }

    private void deliverResult(LocalDictationFormatter.Result result) {
        if (active != this) return;
        GboardAdvancedVoiceSettings.setLastDictationSource(context, result.source);
        callbacks.result(result.text);
        finish(true);
    }

    private void onError(int error) {
        if (formatting != null) return;
        if (retained == this) unbind();
        if (active != this) return;
        callbacks.error(switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH -> "NO_SPEECH_DETECTED";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                    SpeechRecognizer.ERROR_AUDIO -> "AUDIO";
            default -> "OTHER";
        });
        finish(error == SpeechRecognizer.ERROR_NO_MATCH);
    }

    private void finish(boolean keepWarm) {
        active = null;
        if (formatFallback != null) main.removeCallbacks(formatFallback);
        if (formatting != null) formatting.cancel(false);
        formatting = null;
        formatFallback = null;
        cancelled = true;
        stopping = true;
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

    public static void tintRamblerWave(View view, Object drawable) {
        if (drawable == null) return;
        try {
            var field = drawable.getClass().getDeclaredField("l");
            field.setAccessible(true);
            Paint paint = (Paint) field.get(drawable);
            GboardNemotronDictationRuntime session = active;
            if (session == null) {
                if (paint.getColorFilter() == waveFilter && waveFilter != null) paint.setColorFilter(null);
                return;
            }
            GboardAdvancedVoiceSettings.WaveColor selected =
                    GboardAdvancedVoiceSettings.waveColor(view.getContext());
            if (selected.usesThemeColor()) {
                if (paint.getColorFilter() == waveFilter && waveFilter != null) paint.setColorFilter(null);
                return;
            }
            int color = selected.argb;
            if (waveFilter == null || waveFilterColor != color) {
                waveFilter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
                waveFilterColor = color;
            }
            if (paint.getColorFilter() != waveFilter) paint.setColorFilter(waveFilter);
        } catch (ReflectiveOperationException error) {
            Log.e("PixelBoardNemotron", "Rambler waveform tint failed", error);
        }
    }
}
