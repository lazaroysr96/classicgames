package cu.lazaroysr96.classicgames;



import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.SoundPool;
import android.os.Build;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Random;

public class DungeonView extends SurfaceView implements Runnable {

    private Thread gameThread;
    private boolean playing;
    private SurfaceHolder surfaceHolder;
    private Paint paint;
    private Canvas canvas;
    private Random random;

    // Dimensiones lógicas
    private int screenWidth = 1080;
    private int screenHeight = 1920;

    // Estados del juego
    private int gameState = 0; // 0: Menu, 1: Playing, 2: GameOver, 3: Victory
    private int score = 0;
    private int dungeonLevel = 1;

    // Jugador
    private float playerX, playerY;
    private int playerHealth = 100;
    private float playerRadius = 40;

    // Entidades
    private ArrayList<Enemy> enemies;
    private ArrayList<Particle> particles;

    // Controles táctiles (Botones en pantalla)
    private float btnUpX, btnUpY, btnUpR = 80;
    private float btnDownX, btnDownY, btnDownR = 80;
    private float btnLeftX, btnLeftY, btnLeftR = 80;
    private float btnRightX, btnRightY, btnRightR = 80;
    private float btnAtkX, btnAtkY, btnAtkR = 100;

    private boolean moveUp, moveDown, moveLeft, moveRight;

    // Audio
    private SoundPool soundPool;
    private int soundHit, soundSlash, soundWin;

    public DungeonView(Context context) {
        super(context);
        surfaceHolder = getHolder();
        paint = new Paint();
        random = new Random();

        initAudio();

        enemies = new ArrayList<Enemy>();
        particles = new ArrayList<Particle>();
    }

    private void initAudio() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            AudioAttributes audioAttributes = new AudioAttributes.Builder()
				.setUsage(AudioAttributes.USAGE_GAME)
				.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
				.build();
            soundPool = new SoundPool.Builder()
				.setMaxStreams(5)
				.setAudioAttributes(audioAttributes)
				.build();
        } else {
            soundPool = new SoundPool(5, AudioManager.STREAM_MUSIC, 0);
        }

        // Nota: Para que suene, debes colocar archivos en res/raw/ o usar generadores.
        // Aquí simulamos la carga (evita crash si no están los archivos).
        try {
            soundHit = soundPool.load(getContext(), getResources().getIdentifier("hit", "raw", getContext().getPackageName()), 1);
            soundSlash = soundPool.load(getContext(), getResources().getIdentifier("slash", "raw", getContext().getPackageName()), 1);
            soundWin = soundPool.load(getContext(), getResources().getIdentifier("win", "raw", getContext().getPackageName()), 1);
        } catch (Exception e) {
            // Recursos opcionales
        }
    }

    public void startGame() {
        playerX = screenWidth / 2;
        playerY = screenHeight / 2;
        playerHealth = 100;
        dungeonLevel = 1;
        score = 0;
        spawnEnemies();
        gameState = 1;
		
    }

    private void spawnEnemies() {
        enemies.clear();
        int count = 3 + dungeonLevel * 2;
        for (int i = 0; i < count; i++) {
            float ex = random.nextInt(screenWidth - 200) + 100;
            float ey = random.nextInt(screenHeight / 2) + 100;
            enemies.add(new Enemy(ex, ey));
        }
    }

    @Override
    public void run() {
        while (playing) {
            update();
            draw();
            control();
        }
    }

    private void update() {
        if (gameState != 1) return;

        // Movimiento del jugador
        float speed = 8;
        if (moveUp && playerY > 200) playerY -= speed;
        if (moveDown && playerY < screenHeight - 400) playerY += speed;
        if (moveLeft && playerX > 100) playerX -= speed;
        if (moveRight && playerX < screenWidth - 100) playerX += speed;

        // Actualizar Enemigos
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            e.update(playerX, playerY);

            // Colisión con jugador
            float dist = distance(playerX, playerY, e.x, e.y);
            if (dist < playerRadius + e.radius) {
                playerHealth -= 1;
                createParticles(playerX, playerY, Color.RED);
                if (playerHealth <= 0) {
                    gameState = 2; // Game Over
                }
            }
        }

        // Actualizar Partículas
        for (int i = particles.size() - 1; i >= 0; i--) {
            Particle p = particles.get(i);
            p.update();
            if (p.life <= 0) {
                particles.remove(i);
            }
        }

        // Comprobar victoria de nivel
        if (enemies.isEmpty()) {
            dungeonLevel++;
            if (dungeonLevel > 3) {
                gameState = 3; // Victoria
            } else {
                spawnEnemies();
            }
        }
    }

    private void playerAttack() {
        soundPool.play(soundSlash, 1, 1, 0, 0, 1);
        createParticles(playerX, playerY, Color.YELLOW);

        for (int i = enemies.size() - 1; i >= 0; i--) {
            Enemy e = enemies.get(i);
            if (distance(playerX, playerY, e.x, e.y) < 180) {
                e.health -= 50;
                createParticles(e.x, e.y, Color.MAGENTA);
                if (e.health <= 0) {
                    enemies.remove(i);
                    score += 100;
                }
            }
        }
    }

    private void createParticles(float x, float y, int color) {
        for (int i = 0; i < 15; i++) {
            particles.add(new Particle(x, y, color));
        }
    }

    private float distance(float x1, float y1, float x2, float y2) {
        return (float) Math.sqrt(Math.pow(x1 - x2, 2) + Math.pow(y1 - y2, 2));
    }

    private void draw() {
        if (surfaceHolder.getSurface().isValid()) {
            canvas = surfaceHolder.lockCanvas();
            canvas.drawColor(Color.rgb(30, 30, 40)); // Fondo de mazmorra

            if (gameState == 0) {
                drawMenu();
            } else if (gameState == 1) {
                drawGame();
            } else if (gameState == 2) {
                drawGameOver();
            } else if (gameState == 3) {
                drawVictory();
            }

            surfaceHolder.unlockCanvasAndPost(canvas);
        }
    }

    private void drawMenu() {
        paint.setColor(Color.WHITE);
        paint.setTextSize(80);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("MAZMORRA OSCURA", screenWidth / 2, screenHeight / 3, paint);

        paint.setTextSize(50);
        paint.setColor(Color.YELLOW);
        canvas.drawText("Toca para Jugar", screenWidth / 2, screenHeight / 2, paint);
    }

    private void drawGame() {
        // Dibujar elementos de la mazmorra (Paredes decorativas)
        paint.setColor(Color.rgb(50, 50, 60));
        canvas.drawRect(50, 50, screenWidth - 50, screenHeight - 350, paint);
        paint.setColor(Color.rgb(30, 30, 40));
        canvas.drawRect(80, 80, screenWidth - 80, screenHeight - 380, paint);

        // Dibujar Jugador
        paint.setColor(Color.rgb(50, 150, 255));
        canvas.drawCircle(playerX, playerY, playerRadius, paint);

        // Dibujar Enemigos
        paint.setColor(Color.rgb(200, 50, 50));
        for (int i = 0; i < enemies.size(); i++) {
            Enemy e = enemies.get(i);
            canvas.drawCircle(e.x, e.y, e.radius, paint);
        }

        // Dibujar Partículas
        for (int i = 0; i < particles.size(); i++) {
            Particle p = particles.get(i);
            p.draw(canvas, paint);
        }

        // UI / HUD
        paint.setColor(Color.WHITE);
        paint.setTextSize(40);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("HP: " + playerHealth, 100, 150,paint);
        canvas.drawText("Nivel: " + dungeonLevel, 400, 150,paint);
        canvas.drawText("Puntos: " + score, 700, 150,paint);

        // Dibujar Controles en Pantalla (Joysticks / Botones)
        paint.setColor(Color.argb(100, 255, 255, 255));
        // D-Pad
        canvas.drawCircle(btnUpX, btnUpY, btnUpR, paint);
        canvas.drawCircle(btnDownX, btnDownY, btnDownR, paint);
        canvas.drawCircle(btnLeftX, btnLeftY, btnLeftR, paint);
        canvas.drawCircle(btnRightX, btnRightY, btnRightR, paint);
        // Botón Ataque
        paint.setColor(Color.argb(150, 255, 50, 50));
        canvas.drawCircle(btnAtkX, btnAtkY, btnAtkR, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(50);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("ATK", btnAtkX, btnAtkY + 15, paint);
    }

    private void drawGameOver() {
        paint.setColor(Color.RED);
        paint.setTextSize(90);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("FIN DEL JUEGO", screenWidth / 2, screenHeight / 3, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(50);
        canvas.drawText("Puntuación Final: " + score, screenWidth / 2, screenHeight / 2, paint);
        canvas.drawText("Toca para Reiniciar", screenWidth / 2, screenHeight / 2 + 100, paint);
    }

    private void drawVictory() {
        paint.setColor(Color.GREEN);
        paint.setTextSize(90);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("¡VICTORIA!", screenWidth / 2, screenHeight / 3, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(50);
        canvas.drawText("Puntuación Final: " + score, screenWidth / 2, screenHeight / 2, paint);
        canvas.drawText("Toca para Reiniciar", screenWidth / 2, screenHeight / 2 + 100, paint);
    }

    private void control() {
        try {
            gameThread.sleep(17); // ~60 FPS
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
    }

    public void pause() {
        playing = false;
        try {
            gameThread.join();
        } catch (InterruptedException e) {
        }
    }

    public void resume() {
        playing = true;
        gameThread = new Thread(this);
        gameThread.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int pointerIndex = event.getActionIndex();
        int pointerId = event.getPointerId(pointerIndex);
        int action = event.getActionMasked();

        float x = event.getX(pointerIndex);
        float y = event.getY(pointerIndex);

        // Configurar posiciones de botones basadas en el tamaño de pantalla actual
        btnUpX = 250; btnUpY = screenHeight - 250;
        btnDownX = 250; btnDownY = screenHeight - 100;
        btnLeftX = 120; btnLeftY = screenHeight - 175;
        btnRightX = 380; btnRightY = screenHeight - 175;
        btnAtkX = screenWidth - 200; btnAtkY = screenHeight - 175;

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (gameState == 0 || gameState == 2 || gameState == 3) {
                startGame();
                return true;
            }

            if (distance(x, y, btnUpX, btnUpY) < btnUpR) moveUp = true;
            if (distance(x, y, btnDownX, btnDownY) < btnDownR) moveDown = true;
            if (distance(x, y, btnLeftX, btnLeftY) < btnLeftR) moveLeft = true;
            if (distance(x, y, btnRightX, btnRightY) < btnRightR) moveRight = true;
            if (distance(x, y, btnAtkX, btnAtkY) < btnAtkR) playerAttack();

        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            if (distance(x, y, btnUpX, btnUpY) < btnUpR) moveUp = false;
            if (distance(x, y, btnDownX, btnDownY) < btnDownR) moveDown = false;
            if (distance(x, y, btnLeftX, btnLeftY) < btnLeftR) moveLeft = false;
            if (distance(x, y, btnRightX, btnRightY) < btnRightR) moveRight = false;
        }

        return true;
    }

    // Clases Auxiliares
    private class Enemy {
        float x, y;
        float radius = 35;
        int health = 100;
        float speed = 2.5f;

        public Enemy(float x, float y) {
            this.x = x;
            this.y = y;
        }

        public void update(float targetX, float targetY) {
            float angle = (float) Math.atan2(targetY - y, targetX - x);
            x += (float) Math.cos(angle) * speed;
            y += (float) Math.sin(angle) * speed;
        }
    }

    private class Particle {
        float x, y, vx, vy;
        int life = 30;
        int color;

        public Particle(float x, float y, int color) {
            this.x = x;
            this.y = y;
            this.color = color;
            Random r = new Random();
            vx = (r.nextFloat() - 0.5f) * 10;
            vy = (r.nextFloat() - 0.5f) * 10;
        }

        public void update() {
            x += vx;
            y += vy;
            life--;
        }

        public void draw(Canvas canvas, Paint paint) {
            paint.setColor(color);
            canvas.drawCircle(x, y, 6, paint);
        }
    }
}
