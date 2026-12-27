package org.kelvinizer.charter;

import java.text.Normalizer;
import java.util.Locale;

/**
 * 歌曲列表上面的搜索框（Kelvin 2026-12-22），选歌界面和谱面库共用：边打字边筛，不分大小写、全角半角和花体字，也不管字母上的音标。
 * The search box above a song list, shared by the library and the 谱面库 screen: filters while typing and ignores
 * case, width, fancy letters and accents, so "memoria pluviae" finds 𝕄𝕖𝕞𝕠𝕣𝕚𝕒 ℙ𝕝ū𝕧𝕚æ.
 */
final class SongSearch {
    private final Object id;
    private final String hint;
    /** What to look for; "" = everything. */
    String query = "";
    private String from = "", words = "";

    SongSearch(Object id, String hint) {
        this.id = id;
        this.hint = hint;
    }

    /** Draws the box, with a × while there is something in it. */
    void draw(Im im, Gfx g, float x, float y, float w, float h) {
        String typing = im.typing(id);
        boolean some = !(typing == null ? query : typing).isEmpty();
        float fw = some ? w - h - 4f : w;
        String q = im.field(id, x, y, fw, h, query, "", false);
        if (q != null) query = q;
        else if (typing != null) query = typing;
        if (query.isEmpty() && typing == null) g.text(hint, x + 12f, y + h * 0.5f, 13, Gfx.INK3);
        if (some && im.button(new Im.Pair(id, 1), x + fw + 4f, y, h, h, "×", Im.NORMAL, 16)) {
            im.unfocus();
            query = "";
        }
    }

    /** @return whether every word of the query is somewhere in {@code texts} */
    boolean finds(String... texts) {
        if (!query.equals(from)) {
            from = query;
            words = plain(query).trim();
        }
        if (words.isEmpty()) return true;
        String all = plain(String.join("\n", texts));
        for (String w : words.split("\\s+")) if (!all.contains(w)) return false;
        return true;
    }

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFKD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
            .replace("æ", "ae").replace("œ", "oe");
    }
}
