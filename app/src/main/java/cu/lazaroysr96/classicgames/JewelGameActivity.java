package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * Pantalla del juego de gemas. Opcionalmente acepta el extra "level_id" para
 * abrir directamente un nivel (si no, muestra la seleccion de niveles).
 */
public class JewelGameActivity extends Activity {

    public static final String EXTRA_LEVEL_ID = "level_id";

    private JewelGameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            requestWindowFeature(Window.FEATURE_NO_TITLE);
        } catch (RuntimeException ignored) {
        }
        if (getActionBar() != null) getActionBar().hide();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        gameView = new JewelGameView(this);
        setContentView(gameView);

        int levelId = getIntent().getIntExtra(EXTRA_LEVEL_ID, -1);
        if (levelId > 0) gameView.openLevelById(levelId);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    private void hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 19) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.onResumeGame();
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.onPauseGame();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        gameView.releaseResources();
    }

    @Override
    public void onBackPressed() {
        if (!gameView.handleBack()) super.onBackPressed();
    }
}
