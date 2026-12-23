package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.os.Bundle;

/**
 * La UI completa (HUD, récord, menú, pausa) vive en TetrisView.
 * La actividad sólo aloja la vista y guarda la partida al salir.
 */
public class TetrisActivity extends Activity {

    private TetrisView tetrisView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        tetrisView = new TetrisView(this);
        setContentView(tetrisView);

        if (getActionBar() != null) {
            getActionBar().hide();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        tetrisView.pauseGame();   // pausa si había partida corriendo
        tetrisView.saveState();   // guarda partida y récord (también al salir con Atrás)
    }
}
