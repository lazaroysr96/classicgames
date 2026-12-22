package cu.lazaroysr96.classicgames;

import android.app.*;
import android.os.*;
import android.widget.*;
import android.view.*;
import android.content.*;
import android.graphics.drawable.*;
import android.graphics.*;
import android.media.*;

public class MainActivity extends Activity 
{
    LinearLayout linear1;
    Button button1, 
	button2, 
	button3, 
	button4,
	button5;
	
	TextView title;
	//MediaPlayer mp;

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);

        java.io.File crashReport = new java.io.File(getFilesDir(), "last_crash.txt");
        if (crashReport.exists() && crashReport.length() > 0) {
            startActivity(new Intent(MainActivity.this, ErrorActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.main);

		//mp = MediaPlayer.create(this,R.raw.game_bg_menu);
		//mp.setLooping(true);
		//mp.start();
		
        linear1 = findViewById(R.id.mainLinearLayout1);
        title = findViewById(R.id.mainTextView1);
		button1 = findViewById(R.id.mainButton1);
        button2 = findViewById(R.id.mainButton2);
        button3 = findViewById(R.id.mainButton3);
		button4 = findViewById(R.id.mainButton4);
		button5 = findViewById(R.id.mainButton5);

        if(getActionBar() != null){
            getActionBar().hide();
        }
		
		title.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"));
		button1.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"),Typeface.BOLD);
		button2.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"),Typeface.BOLD);
		button3.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"),Typeface.BOLD);
		button4.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"),Typeface.BOLD);
		button5.setTypeface(Typeface.createFromAsset(getAssets(),"Inter.ttf"),Typeface.BOLD);

        // Fondo principal de la actividad
        GradientDrawable bgGd = new GradientDrawable();
        bgGd.setColors(new int[]{0xff0f0c29, 0xff302b63, 0xff24243e});
        bgGd.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        linear1.setBackground(bgGd);

        // Aplicar estilos reactivos a los botones
        configurarBoton(button1, new int[]{0xffff6b8b, 0xffff8e53}, new int[]{0xffd14966, 0xffd16c35});
        configurarBoton(button2, new int[]{0xff4facfe, 0xff00f2fe}, new int[]{0xff3585d0, 0xff00c2cb});
        configurarBoton(button3, new int[]{0xff43e97b, 0xff38f9d7}, new int[]{0xff30b55f, 0xff28c5a8});

		configurarBoton(button4, new int[]{0xff43e97b, 0xff38f9d7}, new int[]{0xff30b55f, 0xff28c5a8});
		configurarBoton(button5, new int[]{0xff43e97b, 0xff38f9d7}, new int[]{0xff30b55f, 0xff28c5a8});
        // Listeners de navegación
        button1.setOnClickListener(new View.OnClickListener(){
				@Override
				public void onClick(View p1) {
					startActivity(new Intent(MainActivity.this, TetrisActivity.class));
				}
			});

        button2.setOnClickListener(new View.OnClickListener(){
				@Override
				public void onClick(View p1) {
					startActivity(new Intent(MainActivity.this, BlockBlastActivity.class));
				}
			});

        button3.setOnClickListener(new View.OnClickListener(){
				@Override
				public void onClick(View p1) {
					startActivity(new Intent(MainActivity.this, JewelGameActivity.class));
				}
			});
			
		button4.setOnClickListener(new View.OnClickListener(){
				@Override
				public void onClick(View p1) {
					startActivity(new Intent(MainActivity.this, SnakeActivity.class));
				}
			});
			
		button5.setOnClickListener(new View.OnClickListener(){
				@Override
				public void onClick(View p1) {
					startActivity(new Intent(MainActivity.this, PixelDungeonActivity.class));
				}
			});
    }

    // Método para crear un Selector StateListDrawable que cambia de color al tocar el botón
    private void configurarBoton(Button boton, int[] coloresNormal, int[] coloresPresionado) {
        // Estado Normal
        GradientDrawable normalDrawable = new GradientDrawable();
        normalDrawable.setColors(coloresNormal);
        normalDrawable.setCornerRadius(100);
        normalDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);

        // Estado Presionado
        GradientDrawable pressedDrawable = new GradientDrawable();
        pressedDrawable.setColors(coloresPresionado);
        pressedDrawable.setCornerRadius(100);
        pressedDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);

        // StateList para manejar la interactividad táctil
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressedDrawable);
        states.addState(new int[] {android.R.attr.state_focused}, pressedDrawable);
        states.addState(new int[] {}, normalDrawable);

        boton.setBackground(states);
        boton.setTextColor(Color.WHITE);
        boton.setElevation(8f);
    }

	@Override
	protected void onPause()
	{
		//mp.pause();
		super.onPause();
	}

	@Override
	protected void onResume()
	{
		//mp.start();
		super.onResume();
	}
	
	
	
	
}
