package online.j2mc.acloud;

import java.util.Locale;

/** A requested stop or a closed process pipe alone is not evidence of a successful save. */
final class UpdateStop {
    private boolean saved,stopped,failed;
    void observe(String line) {
        String msg=line.replaceAll("\\u001B\\[[0-9;]*m","").trim();
        String lower=msg.toLowerCase(Locale.ROOT);
        if (lower.contains("error]") || lower.contains("failed to save") ||
            lower.contains("could not save") || lower.contains("exception saving")) failed=true;
        if (msg.endsWith("INFO]: Saved the game")) saved=true;
        if (saved && msg.endsWith("INFO]: Stopping server")) stopped=true;
    }
    boolean complete(int exit) { return saved && stopped && !failed && exit==0; }
}
