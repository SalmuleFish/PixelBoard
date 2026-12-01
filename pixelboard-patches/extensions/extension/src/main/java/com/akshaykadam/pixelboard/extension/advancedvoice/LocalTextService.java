package com.akshaykadam.pixelboard.extension.advancedvoice;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.util.Arrays;

public final class LocalTextService extends Service {
    static final String MODEL_TYPE = "application/vnd.pixelboard.lfm2.5-350m";
    private static final int ASK = 1;
    private static final int RESULT = 2;
    private static final int ERROR = 3;
    private static final int PARTIAL = 5;

    private final Handler main = new Handler(Looper.getMainLooper(), this::ask);
    private final Messenger endpoint = new Messenger(main);
    private volatile boolean closed;
    private boolean busy;

    @Override
    public IBinder onBind(Intent intent) {
        return endpoint.getBinder();
    }

    private boolean ask(Message request) {
        Messenger client = request.replyTo;
        if (request.what != ASK || client == null) return false;
        String[] packages = getPackageManager().getPackagesForUid(request.sendingUid);
        if (packages == null || !Arrays.asList(packages).contains(NemotronDictationService.PEER_PACKAGE)) {
            reply(client, ERROR, "Esta app no tiene acceso al modelo.");
            return true;
        }

        String input = request.getData().getString("text", "");
        if (closed || busy) {
            reply(client, ERROR, "El modelo local está ocupado. Intenta de nuevo.");
        } else if (!LocalDictationFormatter.installed(this)) {
            reply(client, ERROR, "Descarga LFM 2.5 350M en PixelBoard.");
        } else if (input.trim().isEmpty() || input.length() > 8_500) {
            reply(client, ERROR, "La consulta excede el límite de LFM.");
        } else {
            busy = true;
            LocalDictationFormatter.answer(this, input, text -> !closed && reply(client, PARTIAL, text),
                    result -> main.post(() -> {
                        busy = false;
                        if (closed) return;
                        if (result.isEmpty()) {
                            reply(client, ERROR, "LFM no pudo completar la respuesta. Prueba con una pregunta más corta.");
                        } else {
                            reply(client, RESULT, result);
                        }
                    }));
        }
        return true;
    }

    private static boolean reply(Messenger client, int what, String text) {
        Message response = Message.obtain(null, what);
        response.getData().putString("text", text);
        try {
            client.send(response);
            return true;
        } catch (RemoteException disconnected) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        closed = true;
        super.onDestroy();
    }
}
