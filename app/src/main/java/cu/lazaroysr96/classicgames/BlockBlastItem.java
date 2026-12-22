package cu.lazaroysr96.classicgames;

/**
 * Potenciadores de Block Blast.
 *
 * Para añadir uno nuevo:
 *  1) agregar la constante aquí (id estable: es la clave en SharedPreferences),
 *  2) dibujar su icono en BlockBlastView.drawItemIcon(),
 *  3) programar su efecto en BlockBlastView.computeTargetMask() / applyArmedItem()
 *     (o como acción inmediata, igual que SHUFFLE en useShuffle()).
 *
 * La barra de potenciadores y la tienda se generan solas a partir de values().
 * Ojo: la barra reparte el ancho entre values().length + 1 botones (el último es la tienda).
 */
public enum BlockBlastItem {

    HAMMER("hammer", "MARTILLO", "Destruye 1 bloque", 40, 0xffffb74d),
    BOMB("bomb", "BOMBA", "Destruye un área de 3x3", 90, 0xffa78bfa),
    DYNAMITE("dynamite", "DINAMITA", "Destruye fila y columna", 150, 0xffff5252),
    SHUFFLE("shuffle", "BARAJAR", "Cambia las 3 piezas", 60, 0xff4dd0e1);

    public final String id;
    public final String title;
    public final String description;
    public final int price;
    public final int color;

    BlockBlastItem(String id, String title, String description, int price, int color) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.price = price;
        this.color = color;
    }
}
