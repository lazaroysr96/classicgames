package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.*;

public class BlockBlastActivity extends Activity implements TetrisListener {

    private BlockBlastView tetrisView;
    private TextView tvScore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

		if(getActionBar()!=null){
			getActionBar().hide();
		}
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.BLACK);

        tvScore = new TextView(this);
        tvScore.setText("Puntuación: 0");
        tvScore.setTextSize(22);
        tvScore.setTextColor(Color.WHITE);
        tvScore.setPadding(30, 30, 30, 10);

		tvScore.setVisibility(View.GONE);
        tetrisView = new BlockBlastView(this);
        tetrisView.setTetrisListener(this);

        layout.addView(tvScore);
        layout.addView(tetrisView, new LinearLayout.LayoutParams(
						   LinearLayout.LayoutParams.MATCH_PARENT,
						   LinearLayout.LayoutParams.MATCH_PARENT,
						   1.0f
					   ));

					   
        setContentView(layout);
		tetrisView.startGame();
    }

    @Override
    public void onScoreChanged(final int score) {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvScore.setText("Puntuación: " + score);
				}
			});
    }

    @Override
    public void onGameOver(final int finalScore) {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvScore.setText("Game Over! Puntuación final: " + finalScore);
				}
			});
    }

    @Override
    public void onGameStart() {
        runOnUiThread(new Runnable() {
				@Override
				public void run() {
					tvScore.setText("Puntuación: 0");
				}
			});
    }

    @Override
    protected void onPause() {
        super.onPause();
        tetrisView.pauseGame();
    }
}
