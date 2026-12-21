package cu.lazaroysr96.classicgames;

 

public interface TetrisListener {
    void onScoreChanged(int score);
    void onGameOver(int finalScore);
    void onGameStart();
}
