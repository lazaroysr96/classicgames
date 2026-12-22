package cu.lazaroysr96.classicgames;

import android.app.Application;
import android.util.Log;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

public class CrashLoggerApplication extends Application {
    private static final String CRASH_FILE = "last_crash.txt";

    @Override
    public void onCreate() {
        super.onCreate();

        final Thread.UncaughtExceptionHandler previousHandler =
            Thread.getDefaultUncaughtExceptionHandler();

        Thread.setDefaultUncaughtExceptionHandler(
            new Thread.UncaughtExceptionHandler() {
                @Override
                public void uncaughtException(Thread thread, Throwable error) {
                    try {
                        StringWriter writer = new StringWriter();
                        PrintWriter printer = new PrintWriter(writer);
                        printer.println("Classic Games - informe de cierre");
                        printer.println("Hilo: " + thread.getName());
                        printer.println();
                        error.printStackTrace(printer);
                        printer.flush();

                        FileOutputStream output = openFileOutput(CRASH_FILE, MODE_PRIVATE);
                        output.write(writer.toString().getBytes("UTF-8"));
                        output.flush();
                        output.close();
                    } catch (Exception writeError) {
                        Log.e("ClassicGamesCrash", "No se pudo guardar el informe", writeError);
                    }

                    if (previousHandler != null) {
                        previousHandler.uncaughtException(thread, error);
                    } else {
                        android.os.Process.killProcess(android.os.Process.myPid());
                        System.exit(10);
                    }
                }
            }
        );
    }
}
