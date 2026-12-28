package com.byteplugins.nocheckout.core;

/** Pushes one commit to one branch and finds out what became of it. Never forces. */
public final class Push {
    /** The server side; the IDE's git does this, as it knows how to sign in. */
    public interface Server {
        /** The commit of the branch on the server, or null when there is no such branch. */
        String tip(String branch) throws GitException;

        /** Null when it worked, else what git said. */
        String push(String commit, String branch) throws GitException;
    }

    public enum Outcome {DONE, MOVED, GONE, FAILED}

    public record Report(Outcome outcome, String message) {
    }

    private Push() {
    }

    /** {@code expected}: the commit the merge was made on. */
    public static Report run(Server server, String branch, String expected, String commit) throws GitException {
        // Asked first because a plain push would bring a deleted branch back.
        String tip = server.tip(branch);
        if (tip == null) return new Report(Outcome.GONE, branch + " was deleted on the server.");
        if (!tip.equals(expected)) return new Report(tip.equals(commit) ? Outcome.DONE : Outcome.MOVED, "");
        String error = server.push(commit, branch);
        if (error == null) return new Report(Outcome.DONE, "");
        try {
            tip = server.tip(branch);
        } catch (GitException e) {
            return new Report(Outcome.FAILED, error);
        }
        if (commit.equals(tip)) return new Report(Outcome.DONE, "");
        return expected.equals(tip) || tip == null ? new Report(Outcome.FAILED, error) : new Report(Outcome.MOVED, "");
    }
}
