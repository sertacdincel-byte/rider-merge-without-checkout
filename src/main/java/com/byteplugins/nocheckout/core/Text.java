package com.byteplugins.nocheckout.core;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A text file taken apart, so that an edited version can be written the way the original was. {@code text} only has \n. */
public record Text(String text, boolean bom, String eol) {
    static final String BINARY = "binary file", LFS = "stored in Git LFS";
    private static final byte[] BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    /** Why this content cannot be merged as text, or null. {@code written}: the result takes over this file's line endings. */
    public static String problem(byte[] b, boolean written) {
        for (byte x : b) if (x == 0) return BINARY;
        String s;
        try {
            s = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return "not saved as UTF-8";
        }
        if (s.startsWith("version https://git-lfs.github.com/spec/")) return LFS;
        String lf = s.replace("\r\n", "\n");
        if (lf.indexOf('\r') >= 0) return "unusual line endings";
        // Writing it back would change lines nobody touched.
        if (written && s.contains("\r\n") && count(s, "\r\n") != count(lf, "\n")) return "mixed line endings";
        return null;
    }

    /** Only for content without a {@link #problem}. */
    public static Text of(byte[] b) {
        boolean bom = b.length >= 3 && Arrays.equals(b, 0, 3, BOM, 0, 3);
        String s = new String(b, bom ? 3 : 0, b.length - (bom ? 3 : 0), StandardCharsets.UTF_8);
        String eol = s.contains("\r\n") ? "\r\n" : s.contains("\n") ? "\n" : null;
        return new Text(s.replace("\r\n", "\n"), bom, eol);
    }

    /** {@code edited} with the byte order mark and line endings of this file, or those of {@code other} if this one has a single line. */
    public byte[] write(String edited, Text other) {
        String e = eol != null ? eol : other.eol != null ? other.eol : "\n";
        byte[] body = (e.equals("\n") ? edited : edited.replace("\n", e)).getBytes(StandardCharsets.UTF_8);
        if (!bom) return body;
        byte[] all = Arrays.copyOf(BOM, BOM.length + body.length);
        System.arraycopy(body, 0, all, BOM.length, body.length);
        return all;
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + what.length())) n++;
        return n;
    }
}
