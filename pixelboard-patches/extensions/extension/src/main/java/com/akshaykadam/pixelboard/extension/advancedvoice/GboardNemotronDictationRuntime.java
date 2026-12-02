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
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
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
    private static final long PENDING_LOCAL_TTL_MS = 10_000L;
    private static final String DUPLICATE_GUARD_SUFFIX = "\u200B";
    private static final int KEYCODE_PUSH_TO_RAMBLE_DOWN = -10224;
    private static final int KEYCODE_PUSH_TO_RAMBLE_UP = -10225;
    static final long HOLD_MIC_LOCAL_THRESHOLD_MS = 350L;
    static final long HOLD_MIC_PUSH_TO_TALK_STOP_MS = 1_000L;
    private static final long FORCE_LOCAL_TTL_MS = 3_000L;
    private static final long HOLD_RELEASE_TTL_MS = 15_000L;
    private static final long QUICK_START_GRACE_MS = 250L;
    private static final Object PENDING_LOCK = new Object();
    private static final Object HOLD_MIC_LOCK = new Object();
    private static volatile Handler mainHandler;
    private static volatile GboardNemotronDictationRuntime active;
    private static GboardNemotronDictationRuntime retained;
    private static String pendingLocalText;
    private static long pendingLocalAtMs;
    private static long forceLocalUntilMs;
    private static long holdDownAtMs;
    private static boolean holdPending;
    private static boolean holdTriggeredLocal;
    private static long lastQuickStartMs;
    private static Runnable pendingHoldRunnable;
    private static PorterDuffColorFilter waveFilter;
    private static int waveFilterColor;
    private static final float DEFAULT_LOCAL_PROCESSING_DOTS_ALPHA = 1.5f;
    private static final long LOCAL_PROCESSING_DOTS_DURATION_MS = 100L;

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
        if (GboardAdvancedVoiceSettings.prefersNemotron(context) || isForceLocalActive()) {
            return true;
        }
        return !isNetworkValidated(context);
    }

    private static boolean isNetworkValidated(Context context) {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities network = connectivity == null
                ? null : connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        return network != null && network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private static boolean isForceLocalActive() {
        synchronized (HOLD_MIC_LOCK) {
            long now = SystemClock.elapsedRealtime();
            if (forceLocalUntilMs > 0L && now <= forceLocalUntilMs) {
                return true;
            }
            forceLocalUntilMs = 0L;
            return false;
        }
    }

    private static void clearForceLocalWindow() {
        synchronized (HOLD_MIC_LOCK) {
            forceLocalUntilMs = 0L;
        }
    }

    static boolean shouldTriggerPushToTalkStop(long downAtMs, long upAtMs) {
        return downAtMs > 0L && (upAtMs - downAtMs) >= HOLD_MIC_PUSH_TO_TALK_STOP_MS;
    }

    public static boolean handleMicKeyEvent(Object extension, Object event) {
        int keyCode = extractEventKeyCode(event);
        if (keyCode != KEYCODE_PUSH_TO_RAMBLE_DOWN && keyCode != KEYCODE_PUSH_TO_RAMBLE_UP) {
            return false;
        }

        long now = SystemClock.elapsedRealtime();
        if (keyCode == KEYCODE_PUSH_TO_RAMBLE_UP) {
            Runnable toCancel = null;
            boolean startCloudOnQuickRelease = false;
            boolean swallowHoldRelease = false;
            boolean stopLocalPushToTalk = false;
            synchronized (HOLD_MIC_LOCK) {
                if (holdPending) {
                    toCancel = pendingHoldRunnable;
                    pendingHoldRunnable = null;
                    holdPending = false;
                    holdTriggeredLocal = false;
                    holdDownAtMs = 0L;
                    forceLocalUntilMs = 0L;
                    lastQuickStartMs = now;
                    startCloudOnQuickRelease = true;
                } else if (holdTriggeredLocal) {
                    boolean withinTtl = holdDownAtMs > 0L && (now - holdDownAtMs) <= HOLD_RELEASE_TTL_MS;
                    stopLocalPushToTalk = withinTtl && shouldTriggerPushToTalkStop(holdDownAtMs, now);
                    swallowHoldRelease = withinTtl;
                    holdTriggeredLocal = false;
                    holdDownAtMs = 0L;
                }
            }
            if (toCancel != null) {
                mainHandler().removeCallbacks(toCancel);
            }
            if (startCloudOnQuickRelease) {
                resetRamblerControllerDebounce(extension);
                invokeExtensionStartOrStop(extension);
                return true;
            }
            if (swallowHoldRelease) {
                if (stopLocalPushToTalk
                        && (active != null || !isExtensionIdle(extension) || isVoiceHandlerRunning(extension))) {
                    resetRamblerControllerDebounce(extension);
                    invokeExtensionStartOrStop(extension);
                }
                return true;
            }
            return false;
        }

        if (extension == null
                || !isExtensionActivated(extension)
                || !hasRamblerController(extension)) {
            cancelPendingHold();
            return false;
        }
        Context appContext = resolveExtensionContext(extension);
        if (appContext == null
                || !GboardAdvancedVoiceSettings.localDictationEnabled(appContext)
                || !GboardAdvancedVoiceSettings.holdMicLocalDictationEnabled(appContext)
                || !localModelAvailable(appContext)
                || GboardAdvancedVoiceSettings.prefersNemotron(appContext)
                || !isNetworkValidated(appContext)) {
            cancelPendingHold();
            return false;
        }
        if (active != null || !isExtensionIdle(extension) || isVoiceHandlerRunning(extension)) {
            cancelPendingHold();
            return false;
        }

        Runnable previousRunnable;
        final long downAt = now;
        Runnable triggerLocal = () -> {
            synchronized (HOLD_MIC_LOCK) {
                if (!holdPending || holdDownAtMs != downAt) {
                    return;
                }
                holdPending = false;
                pendingHoldRunnable = null;
                holdTriggeredLocal = true;
                forceLocalUntilMs = SystemClock.elapsedRealtime() + FORCE_LOCAL_TTL_MS;
            }
            if (active != null || !isExtensionIdle(extension) || isVoiceHandlerRunning(extension)) {
                synchronized (HOLD_MIC_LOCK) {
                    holdTriggeredLocal = false;
                    holdDownAtMs = 0L;
                    forceLocalUntilMs = 0L;
                }
                return;
            }
            resetRamblerControllerDebounce(extension);
            if (!invokeExtensionStartOrStop(extension)) {
                synchronized (HOLD_MIC_LOCK) {
                    holdTriggeredLocal = false;
                    holdDownAtMs = 0L;
                    forceLocalUntilMs = 0L;
                }
            }
        };
        synchronized (HOLD_MIC_LOCK) {
            if (lastQuickStartMs > 0L && (now - lastQuickStartMs) < QUICK_START_GRACE_MS) {
                return false;
            }
            previousRunnable = pendingHoldRunnable;
            pendingHoldRunnable = triggerLocal;
            holdDownAtMs = downAt;
            holdPending = true;
            holdTriggeredLocal = false;
        }
        if (previousRunnable != null) {
            mainHandler().removeCallbacks(previousRunnable);
        }
        mainHandler().postDelayed(triggerLocal, HOLD_MIC_LOCAL_THRESHOLD_MS);
        return true;
    }

    private static void cancelPendingHold() {
        Runnable toCancel;
        synchronized (HOLD_MIC_LOCK) {
            toCancel = pendingHoldRunnable;
            pendingHoldRunnable = null;
            holdPending = false;
        }
        if (toCancel != null) {
            mainHandler().removeCallbacks(toCancel);
        }
    }

    private static boolean hasRamblerController(Object extension) {
        try {
            Field controllerField = findField(extension.getClass(), "C");
            return controllerField != null && controllerField.get(extension) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean invokeExtensionStartOrStop(Object extension) {
        if (extension == null) {
            return false;
        }
        try {
            Method toggleMethod = findMethod(extension.getClass(), "z");
            if (toggleMethod != null) {
                toggleMethod.invoke(extension);
                return true;
            }
        } catch (Throwable error) {
            Log.w("PixelBoardNemotron", "Invoking Rambler start/stop failed", error);
        }
        return false;
    }

    private static int extractEventKeyCode(Object event) {
        if (event == null) {
            return 0;
        }
        try {
            Method keyDataMethod = findMethod(event.getClass(), "g");
            Object keyData = keyDataMethod != null ? keyDataMethod.invoke(event) : null;
            Field codeField = keyData != null ? findField(keyData.getClass(), "c") : null;
            return codeField != null ? codeField.getInt(keyData) : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isExtensionActivated(Object extension) {
        try {
            Method method = findMethod(extension.getClass(), "ah");
            return method != null && Boolean.TRUE.equals(method.invoke(extension));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Context resolveExtensionContext(Object extension) {
        try {
            Field contextField = findField(extension.getClass(), "b");
            Object raw = contextField != null ? contextField.get(extension) : null;
            return raw instanceof Context ctx ? ctx.getApplicationContext() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isExtensionIdle(Object extension) {
        try {
            Field uiField = findField(extension.getClass(), "c");
            Object uiManager = uiField != null ? uiField.get(extension) : null;
            if (uiManager == null) {
                return true;
            }
            Method stateMethod = findMethod(uiManager.getClass(), "h");
            Object state = stateMethod != null ? stateMethod.invoke(uiManager) : null;
            if (!(state instanceof Enum<?> enumState)) {
                return true;
            }
            String name = enumState.name();
            return "IDLING".equals(name) || "POST_SESSION_NOTICE".equals(name) || "ERROR".equals(name);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static void resetRamblerControllerDebounce(Object extension) {
        try {
            Field controllerField = findField(extension.getClass(), "C");
            Object controller = controllerField != null ? controllerField.get(extension) : null;
            if (controller == null) {
                return;
            }
            Field lastTapField = findField(controller.getClass(), "f");
            if (lastTapField != null) {
                lastTapField.setLong(controller, 0L);
            }
            Field debounceField = findField(controller.getClass(), "i");
            if (debounceField != null) {
                debounceField.setBoolean(controller, false);
            }
            Field pushField = findField(controller.getClass(), "h");
            if (pushField != null) {
                pushField.setBoolean(controller, false);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isVoiceHandlerRunning(Object extension) {
        try {
            Field handlerField = findField(extension.getClass(), "f");
            Object handler = handlerField != null ? handlerField.get(extension) : null;
            if (handler == null) {
                return false;
            }
            Method runningMethod = findMethod(handler.getClass(), "d");
            return runningMethod != null && Boolean.TRUE.equals(runningMethod.invoke(handler));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Handler mainHandler() {
        Handler current = mainHandler;
        if (current == null) {
            current = new Handler(Looper.getMainLooper());
            mainHandler = current;
        }
        return current;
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
                actionType.getField("c").setInt(actionMessage, 0);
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
                clearPendingLocalText();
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
        clearForceLocalWindow();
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
        setPendingLocalText(result.text);
        callbacks.result(result.text);
        finish(true);
    }

    private static void setPendingLocalText(String text) {
        synchronized (PENDING_LOCK) {
            pendingLocalText = text;
            pendingLocalAtMs = text == null ? 0L : SystemClock.elapsedRealtime();
        }
    }

    private static void clearPendingLocalText() {
        synchronized (PENDING_LOCK) {
            pendingLocalText = null;
            pendingLocalAtMs = 0L;
        }
    }

    public static boolean prepareLocalVoiceText(Object voiceTextProto) {
        if (voiceTextProto == null) {
            return false;
        }
        try {
            Field spansField = findField(voiceTextProto.getClass(), "b");
            if (spansField == null) {
                return false;
            }
            Object spansObj = spansField.get(voiceTextProto);
            if (!(spansObj instanceof List<?> spans) || spans.size() != 1) {
                return false;
            }
            Object span = spans.get(0);
            if (span == null) {
                return false;
            }
            Field textField = findField(span.getClass(), "c");
            if (textField == null) {
                return false;
            }
            Object value = textField.get(span);
            if (!(value instanceof String spanText)) {
                return false;
            }
            synchronized (PENDING_LOCK) {
                if (pendingLocalText == null) {
                    return false;
                }
                if (SystemClock.elapsedRealtime() - pendingLocalAtMs > PENDING_LOCAL_TTL_MS) {
                    pendingLocalText = null;
                    pendingLocalAtMs = 0L;
                    return false;
                }
                if (!spanText.equals(pendingLocalText)) {
                    return false;
                }
                textField.set(span, pendingLocalText + DUPLICATE_GUARD_SUFFIX);
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean tryCommitLocalSpan(Object operator, Object surroundingText, Object span) {
        if (span == null) {
            return false;
        }
        Field textField = findField(span.getClass(), "c");
        if (textField == null) {
            return false;
        }
        String text;
        try {
            Object raw = textField.get(span);
            if (!(raw instanceof String spanText)) {
                return false;
            }
            synchronized (PENDING_LOCK) {
                if (pendingLocalText == null) {
                    return false;
                }
                if (SystemClock.elapsedRealtime() - pendingLocalAtMs > PENDING_LOCAL_TTL_MS) {
                    pendingLocalText = null;
                    pendingLocalAtMs = 0L;
                    return false;
                }
                if (!pendingLocalText.equals(spanText)
                        && !(pendingLocalText + DUPLICATE_GUARD_SUFFIX).equals(spanText)) {
                    return false;
                }
                text = pendingLocalText;
                pendingLocalText = null;
                pendingLocalAtMs = 0L;
            }
            textField.set(span, text);
        } catch (Throwable ignored) {
            return false;
        }

        if (text.isEmpty()) {
            try {
                textField.set(span, "");
            } catch (Throwable ignored) {
            }
            return true;
        }

        try {
            String before = readCharSequenceMethod(surroundingText, "n");
            String selected = readCharSequenceMethod(surroundingText, "l");
            String after = readCharSequenceMethod(surroundingText, "m");
            String replacement = buildRamblerSpanText(before, selected, after, text);
            textField.set(span, replacement);
            return false;
        } catch (Throwable error) {
            Log.w("PixelBoardNemotron", "Local span prepare failed", error);
            return false;
        }
    }

    static String buildRamblerSpanText(String before, String selected, String after, String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String safeBefore = before == null ? "" : before;
        String safeAfter = after == null ? "" : after;
        String leading = "";
        if (!safeBefore.isEmpty() && !Character.isWhitespace(safeBefore.charAt(safeBefore.length() - 1))) {
            char first = text.charAt(0);
            if (first == '\n' || isAttachingPunctuation(first)) {
                leading = "";
            } else if (text.startsWith("- ")) {
                leading = "\n";
            } else {
                leading = " ";
            }
        }
        String trailing = "";
        if (!safeAfter.isEmpty()
                && !Character.isWhitespace(safeAfter.charAt(0))
                && safeAfter.charAt(0) != '\u200B'
                && !isAttachingPunctuation(safeAfter.charAt(0))
                && !Character.isWhitespace(text.charAt(text.length() - 1))) {
            trailing = " ";
        }
        return safeBefore + leading + text + trailing + safeAfter;
    }

    private static boolean isAttachingPunctuation(char c) {
        return c == ',' || c == '.' || c == ';' || c == ':'
                || c == '!' || c == '?' || c == ')' || c == ']' || c == '}' || c == '\u2026';
    }

    private static String readCharSequenceMethod(Object target, String name) {
        if (target == null) {
            return "";
        }
        try {
            Method method = findMethod(target.getClass(), name);
            if (method != null) {
                Object value = method.invoke(target);
                return value == null ? "" : value.toString();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static Field findField(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> clazz, String name, Class<?>... parameterTypes) {
        try {
            Method publicMethod = clazz.getMethod(name, parameterTypes);
            publicMethod.setAccessible(true);
            return publicMethod;
        } catch (NoSuchMethodException ignored) {
        }
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                Method method = current.getDeclaredMethod(name, parameterTypes);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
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
        if (active == this) {
            clearForceLocalWindow();
        }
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

    static float resolveLocalProcessingDotsAlpha(float flagDotsAlpha) {
        return flagDotsAlpha > 0f ? flagDotsAlpha : DEFAULT_LOCAL_PROCESSING_DOTS_ALPHA;
    }

    public static void enableLocalProcessingDots(Object drawable, Class<?> waveHelperClass) {
        if (active == null || drawable == null || waveHelperClass == null) {
            return;
        }
        try {
            float dotsAlpha = DEFAULT_LOCAL_PROCESSING_DOTS_ALPHA;
            Method alphaMethod = findStaticMethod(waveHelperClass, "g");
            if (alphaMethod != null && alphaMethod.getReturnType() == float.class) {
                Object rawAlpha = alphaMethod.invoke(null);
                if (rawAlpha instanceof Float value) {
                    dotsAlpha = resolveLocalProcessingDotsAlpha(value);
                }
            }
            Method animMethod = findStaticMethodBySignature(waveHelperClass, List.class, float.class, long.class);
            if (animMethod == null) {
                return;
            }
            Object keyframes = animMethod.invoke(null, dotsAlpha, LOCAL_PROCESSING_DOTS_DURATION_MS);
            if (!(keyframes instanceof List<?>)) {
                return;
            }
            Field dotsField = findField(drawable.getClass(), "d");
            Object dotsController = dotsField != null ? dotsField.get(drawable) : null;
            if (dotsController == null) {
                return;
            }
            Method applyMethod = findMethod(dotsController.getClass(), "a", List.class);
            if (applyMethod != null) {
                applyMethod.invoke(dotsController, keyframes);
            }
        } catch (Throwable error) {
            Log.w("PixelBoardNemotron", "Enabling local processing dots failed", error);
        }
    }

    private static Method findStaticMethod(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            try {
                Method method = current.getDeclaredMethod(name);
                if (Modifier.isStatic(method.getModifiers())) {
                    method.setAccessible(true);
                    return method;
                }
            } catch (NoSuchMethodException ignored) {
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Method findStaticMethodBySignature(
            Class<?> clazz, Class<?> returnType, Class<?>... parameterTypes) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers())
                        && returnType.isAssignableFrom(method.getReturnType())
                        && Arrays.equals(method.getParameterTypes(), parameterTypes)) {
                    method.setAccessible(true);
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }
}
