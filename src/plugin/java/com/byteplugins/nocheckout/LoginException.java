package com.byteplugins.nocheckout;

import com.byteplugins.nocheckout.core.GitException;

/** The server did not accept the login, or none was given. */
public final class LoginException extends GitException {
    private static final long serialVersionUID = 1L;

    LoginException(String message) {
        super(message);
    }
}
