package online.j2mc.acloud;

/** Only fixed verbs and single validated name arguments enter the console. */
final class PlayerCommands {
    static String command(String action,String name) {
        if (name==null || !name.matches("[A-Za-z0-9_.-]{1,48}"))
            throw new IllegalArgumentException("Tên chỉ gồm chữ, số, dấu chấm, gạch ngang hoặc gạch dưới.");
        switch(action) {
            case "kick": return "minecraft:kick "+name+" Quản trị viên đã ngắt kết nối.";
            case "ban": return "minecraft:ban "+name;
            case "pardon": return "minecraft:pardon "+name;
            case "op": return "minecraft:op "+name;
            case "deop": return "minecraft:deop "+name;
            case "allow": return "minecraft:whitelist add "+name;
            case "deny": return "minecraft:whitelist remove "+name;
            default: throw new IllegalArgumentException("Thao tác không hợp lệ.");
        }
    }
}
