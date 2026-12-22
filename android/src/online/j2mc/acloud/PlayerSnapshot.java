package online.j2mc.acloud;

import java.io.*;
import java.util.*;

/** A bounded, length-prefixed list so player names cannot forge console lines. */
final class PlayerSnapshot {
    final List<String> names;
    private PlayerSnapshot(List<String> names) { this.names=Collections.unmodifiableList(names); }
    static PlayerSnapshot parse(String line) {
        if (!line.startsWith("@acloud-players ") || line.length()>32768) return null;
        try (DataInputStream in=new DataInputStream(new ByteArrayInputStream(
                Base64.getDecoder().decode(line.substring(16))))) {
            int count=in.readInt();
            if (count<0 || count>256) return null;
            ArrayList<String> names=new ArrayList<>();
            for (int i=0;i<count;i++) {
                String name=in.readUTF();
                if (name.isEmpty() || name.length()>64 || name.chars().anyMatch(Character::isISOControl) || names.contains(name)) return null;
                names.add(name);
            }
            if (in.available()!=0) return null;
            names.sort(String.CASE_INSENSITIVE_ORDER);
            return new PlayerSnapshot(names);
        } catch(IOException|IllegalArgumentException e) { return null; }
    }
}
