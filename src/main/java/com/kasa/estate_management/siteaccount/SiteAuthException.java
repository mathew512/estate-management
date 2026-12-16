package com.kasa.estate_management.siteaccount;

/** The visitor is not signed in (or their sign-in has ended). Answered with 401. */
public class SiteAuthException extends RuntimeException {

    public SiteAuthException(String message) {
        super(message);
    }
}
