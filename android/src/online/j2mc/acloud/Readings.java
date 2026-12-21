package online.j2mc.acloud;

/** An immutable sample from the optional in-process Paper monitor. */
final class Readings {
    final int heap, players;
    final double tps;

    private Readings(int heap, int players, double tps) {
        this.heap = heap;
        this.players = players;
        this.tps = tps;
    }

    static Readings parse(String line) {
        if (!line.startsWith("@acloud-metrics ") || line.length() > 96) return null;
        String[] parts = line.split(" ");
        if (parts.length != 4) return null;
        try {
            int heap = Integer.parseInt(parts[1]), players = Integer.parseInt(parts[2]);
            double tps = Double.parseDouble(parts[3]);
            if (heap < 0 || players < 0 || !Double.isFinite(tps) || tps < 0) return null;
            return new Readings(heap, players, Math.min(tps, 20));
        } catch (NumberFormatException ignored) { return null; }
    }
}
