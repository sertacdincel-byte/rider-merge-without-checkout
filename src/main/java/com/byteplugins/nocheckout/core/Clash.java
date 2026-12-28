package com.byteplugins.nocheckout.core;

import java.util.Set;

/** One conflict to look at, with every name the file has on either side; a version is null where there is no such file. */
public record Clash(String path, Set<String> names, String reason, Version base, Version ours, Version theirs) {
    public record Version(String mode, String blob) {
        boolean submodule() {
            return mode.equals("160000");
        }
    }

    /** {@code obstacle}: why there is no text to show; {@code note}: what to know about the text. */
    public record View(String base, String ours, String theirs, String obstacle, String note) {
    }
}
