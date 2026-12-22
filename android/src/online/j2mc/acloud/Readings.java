package online.j2mc.acloud;

/** An immutable sample from the optional in-process Paper monitor. */
final class Readings {
    final int heap, players, chunks, entities, reserved;
    final double tps, mspt;

    private Readings(int heap,int players,double tps,double mspt,int chunks,int entities,int reserved) {
        this.heap=heap; this.players=players; this.tps=tps; this.mspt=mspt;
        this.chunks=chunks; this.entities=entities; this.reserved=reserved;
    }
    static Readings parse(String line) {
        if (!line.startsWith("@acloud-metrics ") || line.length()>192) return null;
        String[] parts=line.split(" ");
        if (parts.length!=4 && parts.length!=8) return null;
        try {
            int heap=Integer.parseInt(parts[1]), players=Integer.parseInt(parts[2]);
            double tps=Double.parseDouble(parts[3]);
            if (heap<0 || players<0 || !Double.isFinite(tps) || tps<0) return null;
            double mspt=-1; int chunks=-1, entities=-1, reserved=-1;
            if (parts.length==8) {
                mspt=Double.parseDouble(parts[4]); chunks=Integer.parseInt(parts[5]);
                entities=Integer.parseInt(parts[6]); reserved=Integer.parseInt(parts[7]);
                if (!Double.isFinite(mspt) || mspt<0 || chunks<0 || entities<0 || reserved<heap) return null;
            }
            return new Readings(heap,players,Math.min(tps,20),mspt,chunks,entities,reserved);
        } catch(NumberFormatException ignored) { return null; }
    }
}
