package com.bytelab.nocheckout.core;

/** Something the user has to be told; the message is shown as it is. */
public final class GitException extends Exception {
    private static final long serialVersionUID = 1L;

    public GitException(String message) {
        super(message);
    }

    public GitException(String message, Throwable cause) {
        super(message, cause);
    }
}
