package com.byteplugins.nocheckout.core;

import java.util.List;

/**
 * What merging {@code source} into {@code target} would do. {@code tree} still has conflict markers in it when there are {@code conflicts}.
 * {@code files}: how many files of the target change without a conflict.
 */
public record Preview(Kind kind, String target, String source, String tree, List<Conflict> conflicts, List<Blocker> blockers, int commits, int files) {
    public enum Kind {UP_TO_DATE, FAST_FORWARD, CLEAN, CONFLICTS, UNSUPPORTED}

    /** A file that can be merged by hand. The last three are blobs; equal ones mean that an earlier answer still holds. */
    public record Conflict(String path, String mode, String base, String ours, String theirs) {
        /** Text to git, but a wrong line can break the whole file for Unity. */
        public boolean unityYaml() {
            String p = path.toLowerCase(java.util.Locale.ROOT);
            return p.endsWith(".unity") || p.endsWith(".prefab") || p.endsWith(".asset") || p.endsWith(".controller") || p.endsWith(".anim") || p.endsWith(".mat");
        }
    }

    /** A conflict this plugin does not solve. */
    public record Blocker(String path, String reason) {
    }

    /** The three versions of a conflict as text. */
    public record Sides(Text base, Text ours, Text theirs) {
        public byte[] result(String text) {
            return ours.write(text, theirs);
        }
    }

    /** The decided content of a conflict. */
    public record Resolution(Conflict conflict, byte[] content) {
    }
}
