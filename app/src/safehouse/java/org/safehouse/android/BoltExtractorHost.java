package org.safehouse.android;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.ResultReceiver;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import dev.boltnative.engine.HostedExtractor;

/**
 * Bolt Native: runs SafeHouse's extractor service the way SafeHouse's own launcher does
 * (NativeBridge.startChild), but from Bolt's setup worker, which reads the output itself. The
 * extractor service is bound as important, so Android keeps its process while Bolt's foreground
 * work runs, also with the screens off.
 */
public final class BoltExtractorHost implements HostedExtractor {

    private static final class Pipes extends Binder {
        private ParcelFileDescriptor input, output;
        Pipes(ParcelFileDescriptor input, ParcelFileDescriptor output) { this.input = input; this.output = output; }
        @Override protected synchronized boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
            data.enforceInterface("org.safehouse.android.SessionPipes");
            if (Binder.getCallingUid() != android.os.Process.myUid()) throw new SecurityException("private");
            if (input == null || output == null) throw new IllegalStateException("already attached");
            reply.writeNoException();
            input.writeToParcel(reply, 0); output.writeToParcel(reply, 0);
            close(); return true;
        }
        synchronized void close() {
            try { if (input != null) input.close(); } catch (IOException ignored) { }
            try { if (output != null) output.close(); } catch (IOException ignored) { }
            input = output = null;
        }
    }

    private static final class Run implements HostedExtractor.Session {
        final CountDownLatch ended = new CountDownLatch(1);
        volatile Integer code;
        volatile boolean alive = true;
        volatile int pid;
        volatile String reason;
        InputStream out;
        ParcelFileDescriptor stdin;
        ServiceConnection keep;
        Context context;

        @Override public InputStream getOutput() { return out; }
        @Override public Integer waitFor(long timeoutMs) {
            try { ended.await(timeoutMs, TimeUnit.MILLISECONDS); } catch (InterruptedException ignored) { }
            return code;
        }
        @Override public boolean isAlive() { return alive; }
        @Override public String getDeathReason() { return reason; }
        @Override public void cancel() {
            if (pid != 0) android.os.Process.killProcess(pid);
            finish(null, "annullato");
        }
        synchronized void finish(Integer exit, String why) {
            if (!alive) return;
            if (exit != null) code = exit;
            if (why != null && reason == null) reason = why;
            alive = false;
            try { if (stdin != null) stdin.close(); } catch (IOException ignored) { }
            if (keep != null) try { context.unbindService(keep); } catch (RuntimeException ignored) { }
            ended.countDown();
        }
    }

    @Override
    public HostedExtractor.Session start(Context context, String[] arguments) {
        final Context app = context.getApplicationContext();
        final Run run = new Run();
        run.context = app;
        try {
            ParcelFileDescriptor[] input = ParcelFileDescriptor.createPipe();
            ParcelFileDescriptor[] output = ParcelFileDescriptor.createPipe();
            final Pipes pipes = new Pipes(input[0], output[1]);
            run.stdin = input[1];
            run.out = new ParcelFileDescriptor.AutoCloseInputStream(output[0]);
            ResultReceiver owner = new ResultReceiver(new Handler(Looper.getMainLooper())) {
                @Override protected void onReceiveResult(int resultCode, Bundle result) {
                    if (resultCode == NativeBridge.EVENT_PID) {
                        run.pid = result.getInt("pid");
                        IBinder token = result.getBinder("alive");
                        if (token != null) {
                            try {
                                token.linkToDeath(() -> {
                                    // The exit code is sent before the process ends: give it a moment.
                                    new Handler(Looper.getMainLooper()).postDelayed(
                                        () -> run.finish(null, "il processo dell'estrattore si è chiuso senza codice di uscita"), 1500);
                                }, 0);
                            } catch (RemoteException gone) {
                                run.finish(null, "il processo dell'estrattore è terminato subito");
                            }
                        }
                    } else if (resultCode == NativeBridge.EVENT_EXIT) {
                        run.finish(result.getInt("code", 1), result.getString("reason"));
                    }
                }
            };
            Intent intent = new Intent(app, ExtractorService.class);
            intent.putExtra("arguments", arguments);
            Bundle channel = new Bundle();
            channel.putBinder("pipes", pipes);
            intent.putExtra("channel", channel);
            intent.putExtra("owner", owner);
            app.startService(intent);
            run.keep = new ServiceConnection() {
                @Override public void onServiceConnected(ComponentName name, IBinder service) { }
                @Override public void onServiceDisconnected(ComponentName name) { }
            };
            app.bindService(new Intent(app, ExtractorService.class), run.keep,
                Context.BIND_AUTO_CREATE | Context.BIND_IMPORTANT | Context.BIND_ABOVE_CLIENT);
        } catch (Exception e) {
            run.finish(null, "avvio dell'estrattore non riuscito: " + e);
        }
        return run;
    }
}
