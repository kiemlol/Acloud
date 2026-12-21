package online.j2mc.acloud;

/** Only a completed Paper startup or a real game tick may open the relay. */
final class PaperStartup {
    static final String FIRST_TICK = "@acloud-first-tick";

    static boolean ready(String line) {
        return line.equals(FIRST_TICK) || (line.contains("Done (") && line.contains(")! For help"));
    }
}
