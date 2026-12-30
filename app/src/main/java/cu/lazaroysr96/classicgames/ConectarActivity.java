package cu.lazaroysr96.classicgames;

import android.app.Activity;
import android.os.Bundle;

public class ConectarActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(new ConectarView(this));
    }
}
