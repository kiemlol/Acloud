package online.j2mc.acloud;

import java.util.regex.*;

/** Literal search returns offsets in the original UTF-16 text, including Unicode. */
final class EditorText {
    static int[] find(String text,String query,int start){
        if(query.isEmpty())return null;
        Matcher m=Pattern.compile(Pattern.quote(query),Pattern.CASE_INSENSITIVE|Pattern.UNICODE_CASE).matcher(text);
        if(m.find(Math.max(0,Math.min(text.length(),start)))||m.find(0))return new int[]{m.start(),m.end()};
        return null;
    }
}
