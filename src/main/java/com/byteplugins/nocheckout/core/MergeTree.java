package com.byteplugins.nocheckout.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What {@code git merge-tree} says about merging two commits; stages 1 to 3 are base, ours and theirs. */
record MergeTree(boolean clean, String tree, Map<String, Stage[]> stages, List<Message> messages, Map<String, String> conflicts, Map<String, String> related) {
    static final String CONTENTS = "CONFLICT (contents)";

    record Stage(String mode, String blob) {
    }

    record Message(List<String> paths, String type) {
    }

    static MergeTree of(Git git, String target, String source) throws GitException {
        Git.Result r = git.run("merge-tree", "--write-tree", "-z", "--messages", target, source);
        if (r.exit() != 0 && r.exit() != 1) Git.checked(r, "merge-tree");
        return parse(r.exit() == 0, r.text());
    }

    /** The format of {@code merge-tree -z}: the tree, "mode blob stage TAB path" for each stage, an empty field, then messages of count, paths, type and text. */
    private static MergeTree parse(boolean clean, String out) throws GitException {
        String[] f = out.split("\0", -1);
        MergeTree p = new MergeTree(clean, f[0].strip(), new LinkedHashMap<>(), new ArrayList<>(), new LinkedHashMap<>(), new HashMap<>());
        try {
            int i = 1;
            for (; i < f.length && !f[i].isEmpty(); i++) {
                int tab = f[i].indexOf('\t');
                String[] s = f[i].substring(0, tab).split(" ");
                p.stages.computeIfAbsent(f[i].substring(tab + 1), k -> new Stage[4])[Integer.parseInt(s[2])] = new Stage(s[0], s[1]);
            }
            for (i++; i < f.length && !f[i].isBlank(); ) {
                int n = Integer.parseInt(f[i++].strip());
                List<String> paths = List.of(f).subList(i, i + n);
                String type = f[i + n];
                i += n + 2;
                if (!type.startsWith("CONFLICT") && !type.startsWith("ERROR")) continue;
                p.messages.add(new Message(paths, type));
                String first = paths.isEmpty() ? "" : paths.getFirst();
                p.conflicts.merge(first, type, (a, b) -> a.equals(CONTENTS) ? b : a);
                if (!type.equals(CONTENTS)) for (String other : paths) p.related.putIfAbsent(other, reason(type));
            }
        } catch (RuntimeException e) {
            throw new GitException("The answer of git merge-tree could not be read.", e);
        }
        return p;
    }

    static String reason(String type) {
        String t = type.replaceAll("^\\w+ \\(?|\\)$", "");
        if (t.startsWith("binary")) return "binary file";
        if (t.contains("submodule")) return "submodule";
        if (t.equals("modify/delete")) return "deleted on one side, changed on the other";
        if (t.contains("rename")) return "renamed or moved differently (" + t + ")";
        return t;
    }
}
