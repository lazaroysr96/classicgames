package cu.lazaroysr96.classicgames;



import android.graphics.Canvas;
import android.graphics.Paint;

public class Particle {
    public float x, y;
    public float vx, vy;
    public int color;
    public int life;
    public int maxLife;

    public Particle(float x, float y, int color) {
        this.x = x;
        this.y = y;
        this.vx = (float) ((Math.random() - 0.5) * 15);
        this.vy = (float) ((Math.random() - 0.5) * 15);
        this.color = color;
        this.maxLife = 30 + (int)(Math.random() * 20);
        this.life = this.maxLife;
    }

    public void update() {
        x += vx;
        y += vy;
        vy += 0.5f; // gravedad
        life--;
    }

    public void draw(Canvas canvas, Paint paint) {
        paint.setColor(color);
        paint.setAlpha((int) ((life / (float) maxLife) * 255));
        canvas.drawCircle(x, y, 6, paint);
        paint.setAlpha(255);
    }
}

