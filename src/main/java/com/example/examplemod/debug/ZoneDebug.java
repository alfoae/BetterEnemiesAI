package com.example.examplemod.debug;

import java.util.List;

/**
 * v30 (ДЕБАГ Break_N_Build): ASCII-карта зони гравця (вигляд зверху, x - вправо, z - вниз/південь).
 * <p>
 * Навмисно БЕЗ типів Minecraft: приймає лише {@link View} (хто що знає про клітинки) і список {@link Marker}, тож
 * малюється й тестується без гри. Для реальної зони {@link View} реалізує {@code BuildDebug.zoneView(TowerZoneData)}.
 * <p>
 * Символи основи (знизу вгору за пріоритетом): {@code .} поза зоною, {@code x} кільце заборони старту стовпа
 * (buildExclusionXZ), {@code +} буфер «чесної лінії» партиклів (bufferedFootprintXZ), {@code #} площа, де стояв гравець
 * (platformColumns). Маркери (моб, гравець, колонка стовпа...) малюються поверх основи.
 */
public final class ZoneDebug {

    /**
     * Найбільша сторона карти в клітинках (довші зони обрізаються навколо першого маркера).
     */
    public static final int MAX_SIDE = 61;

    private ZoneDebug() {
    }

    public static String render(View view, List<Marker> markers) {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxZ = Integer.MIN_VALUE;
        boolean any = false;
        int[] b = view == null ? null : view.bounds();
        if (b != null && b.length >= 4) {
            minX = b[0];
            maxX = b[1];
            minZ = b[2];
            maxZ = b[3];
            any = true;
        }
        for (Marker m : markers) {
            minX = Math.min(minX, m.x());
            maxX = Math.max(maxX, m.x());
            minZ = Math.min(minZ, m.z());
            maxZ = Math.max(maxZ, m.z());
            any = true;
        }
        if (!any) {
            return "    (зона порожня, маркерів нема)";
        }
        minX--;
        maxX++;
        minZ--;
        maxZ++;

        boolean clippedX = false;
        boolean clippedZ = false;
        int centerX = (minX + maxX) / 2;
        int centerZ = (minZ + maxZ) / 2;
        if (!markers.isEmpty()) {
            centerX = markers.get(0).x();
            centerZ = markers.get(0).z();
        }
        int half = MAX_SIDE / 2;
        if (maxX - minX + 1 > MAX_SIDE) {
            minX = centerX - half;
            maxX = centerX + half;
            clippedX = true;
        }
        if (maxZ - minZ + 1 > MAX_SIDE) {
            minZ = centerZ - half;
            maxZ = centerZ + half;
            clippedZ = true;
        }

        StringBuilder sb = new StringBuilder(4096);
        sb.append("    карта x:[").append(minX).append("..").append(maxX).append("] z:[").append(minZ).append("..").append(maxZ)
                .append("]").append(clippedX || clippedZ ? " ОБРІЗАНО до " + MAX_SIDE + " клітинок навколо першого маркера" : "")
                .append("  (x вправо, z вниз = південь)\n");

        // лінійка: підписи x кожні 10 клітинок + одиниці
        int cols = maxX - minX + 1;
        char[] labels = new char[cols * 2 + 8];
        java.util.Arrays.fill(labels, ' ');
        for (int x = minX; x <= maxX; x++) {
            if (Math.floorMod(x, 10) == 0) {
                String t = Integer.toString(x);
                int at = (x - minX) * 2;
                for (int i = 0; i < t.length() && at + i < labels.length; i++) {
                    labels[at + i] = t.charAt(i);
                }
            }
        }
        sb.append("    z\\x    ").append(new String(labels).stripTrailing()).append('\n');
        sb.append("           ");
        for (int x = minX; x <= maxX; x++) {
            sb.append((char) ('0' + Math.floorMod(x, 10))).append(' ');
        }
        sb.append('\n');

        for (int z = minZ; z <= maxZ; z++) {
            sb.append(String.format("    %5d  ", z));
            for (int x = minX; x <= maxX; x++) {
                sb.append(symbolAt(view, markers, x, z)).append(' ');
            }
            sb.append('\n');
        }

        sb.append("    легенда: # площа гравця | + буфер партиклів (чесна лінія) | x кільце заборони старту стовпа | . поза зоною\n");
        sb.append("    маркери:");
        if (markers.isEmpty()) {
            sb.append(" (нема)");
        }
        for (Marker m : markers) {
            sb.append("  ").append(m.symbol()).append('=').append(m.label()).append('(').append(m.x()).append(',').append(m.z()).append(')');
        }
        return sb.toString();
    }

    private static char symbolAt(View view, List<Marker> markers, int x, int z) {
        for (Marker m : markers) {
            if (m.x() == x && m.z() == z) {
                return m.symbol();
            }
        }
        if (view != null) {
            if (view.platform(x, z)) {
                return '#';
            }
            if (view.buffer(x, z)) {
                return '+';
            }
            if (view.exclusion(x, z)) {
                return 'x';
            }
        }
        return '.';
    }

    /**
     * Що карта знає про зону. Усі методи - чисте читання.
     */
    public interface View {
        boolean platform(int x, int z);

        boolean buffer(int x, int z);

        boolean exclusion(int x, int z);

        /**
         * {@code {minX, maxX, minZ, maxZ}} усієї зони (разом із буфером) або {@code null}, якщо зона порожня.
         */
        int[] bounds();
    }

    /**
     * Позначка поверх основи: перший маркер у списку на тій самій клітинці перемагає.
     */
    public record Marker(int x, int z, char symbol, String label) {
    }
}
