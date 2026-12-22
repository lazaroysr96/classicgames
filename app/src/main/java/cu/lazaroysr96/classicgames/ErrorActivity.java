package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.InputStreamReader;

public class ErrorActivity extends Activity {
    private String errorText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.WHITE);
        layout.setPadding(12, 12, 12, 12);

        TextView title = new TextView(this);
        title.setText("La aplicación se detuvo\nInforme del error");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(Color.WHITE);
        title.setBackgroundColor(0xff0060ff);
        title.setPadding(14, 14, 14, 14);
        layout.addView(title);

        TextView intro = new TextView(this);
        intro.setText("El cierre anterior quedó registrado. Copia el informe y envíalo para analizar la causa.");
        intro.setTextSize(15);
        intro.setTextColor(Color.DKGRAY);
        intro.setPadding(8, 12, 8, 12);
        layout.addView(intro);

        ScrollView scroll = new ScrollView(this);
        TextView details = new TextView(this);
        details.setTextSize(13);
        details.setTypeface(Typeface.MONOSPACE);
        details.setTextColor(0xff183b75);
        details.setPadding(8, 8, 8, 8);
        errorText = readCrashReport();
        details.setText(errorText.isEmpty()
            ? "No se encontró un informe guardado."
            : errorText);
        scroll.addView(details);
        layout.addView(scroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        Button copy = new Button(this);
        copy.setText("Copiar informe");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                ClipboardManager clipboard = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText(
                        "Classic Games crash report", errorText));
                    android.widget.Toast.makeText(ErrorActivity.this,
                        "Informe copiado", android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        });
        layout.addView(copy);

        Button clear = new Button(this);
        clear.setText("Borrar informe y abrir la app");
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                deleteFile("last_crash.txt");
                Intent intent = new Intent(ErrorActivity.this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                finish();
            }
        });
        layout.addView(clear);

        setContentView(layout);
    }

    private String readCrashReport() {
        StringBuilder result = new StringBuilder();
        try {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(openFileInput("last_crash.txt"), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                result.append(line).append('\n');
            }
            reader.close();
        } catch (Exception e) {
            result.append("No se pudo leer el informe: ").append(e.toString());
        }
        return result.toString();
    }
}
