package jarrunner.jr;

import org.teavm.interop.Address;
import org.teavm.interop.Function;
import org.teavm.interop.Unmanaged;

import static jarrunner.jr.N.*;

/** PRP-001W: a native-image app's System.exit ends the process from inside the library through neither the C
 *  runtime's exit list nor jr's thread (measured: an atexit handler never ran). The one place the app's own
 *  code runs on the way out is a Java shutdown hook, so the library's jarrunner entry registers one (export
 *  jr_set_exit_callback) that calls the handler below. It runs on a thread of the app, never jr's, and TeaVM
 *  code may run only on jr's own thread: so it is {@code @Unmanaged} and only writes a line prepared in advance
 *  to the log's C stream and flushes it. */
public final class NativeExitHook {
    private NativeExitHook() {}

    static boolean armed;
    private static long logFile, message;

    @Unsafe("turns NativeExitHook.onExit into a C function pointer; the library's jr_set_exit_callback takes a void (*)(void)")
    static void install(Address setCallback, Address thread) {
        logFile = Log.fileAddress();
        var text = "[INFO] The native app called System.exit; the process ends now\n";
        var m = WinApi.malloc(text.length() + 1);
        if (m.toLong() == 0 || setCallback.toLong() == 0) {
            return;
        }
        Address.fillZero(m, text.length() + 1);
        for (var i = 0; i < text.length(); i++) {
            m.add(i).putByte((byte) text.charAt(i));
        }
        message = m.toLong();
        var handler = (Address) (Object) Function.get(AtExitFn.class, NativeExitHook.class, "onExit");
        ((GraalSetExitCallbackFn) (Object) setCallback).invoke(thread, handler);
        armed = true;
    }

    @Unmanaged
    @ForeignThread("called by the app's shutdown hook, on an app thread")
    @Unsafe("reads the stream and the message prepared by install")
    static void onExit() {
        if (!armed) {
            return;
        }
        armed = false;
        if (logFile != 0) {
            WinApi.fputs(Address.fromLong(message), Address.fromLong(logFile));
            WinApi.fflush(Address.fromLong(logFile));
        }
    }
}
