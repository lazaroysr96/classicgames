package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.os.Bundle;

/**
 * Solo aloja BlockBlastView: el HUD, la tienda y el fin de partida se dibujan dentro de la vista.
 * La partida en curso se guarda sola (tras cada jugada y en onPause) y se restaura al volver,
 * incluso si el sistema mató el proceso.
 */
public class BlockBlastActivity extends Activity {

    private BlockBlastView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) {
            getActionBar().hide();
        }
        gameView = new BlockBlastView(this);
        setContentView(gameView);
        gameView.startOrRestoreGame();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Necesario: si la Activity solo se pausó (la superficie no se destruyó),
        // el hilo de dibujo seguiría detenido.
        gameView.resumeGame();
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.pauseGame();
    }

    @Override
    public void onBackPressed() {
        // Atrás cierra la tienda o cancela el potenciador armado antes de salir.
        if (!gameView.handleBack()) super.onBackPressed();
    }
}
