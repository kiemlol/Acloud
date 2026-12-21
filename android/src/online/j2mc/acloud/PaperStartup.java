package online.j2mc.acloud;

/** Paper prints Done before the first tick. Keep the relay closed until that tick ends. */
final class PaperStartup {
    static final String FIRST_TICK = "@acloud-first-tick";

    static boolean ready(String line) {
        return FIRST_TICK.equals(line);
    }

    static String phase(String line) {
        if ("@acloud-block-cache".equals(line)) return "Đang chuẩn bị dữ liệu khối";
        if ("@acloud-block-cache-ready".equals(line)) return "Đã chuẩn bị dữ liệu khối";
        if (line.contains("Done preparing level ")) return "Đã chuẩn bị thế giới · Chờ Paper";
        if (line.contains("Done (") && line.contains(")! For help")) return "Chờ tick đầu tiên";
        return null;
    }
}
