package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public class MainActivity extends Activity
{
    // Mismo orden que las tarjetas de MenuView
    private static final Class<?>[] JUEGOS = {
        TetrisActivity.class,
        BlockBlastActivity.class,
        JewelGameActivity.class,
        SnakeActivity.class,
        PixelDungeonActivity.class,
        ConectarActivity.class,
        MemoriaActivity.class
    };

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);
        if (getActionBar() != null) {
            getActionBar().hide();
        }

        MenuView menu = new MenuView(this);
        menu.setOnGameListener(new MenuView.OnGameListener() {
				@Override
				public void onGame(int index) {
					startActivity(new Intent(MainActivity.this, JUEGOS[index]));
				}
			});
        setContentView(menu);
    }
}

