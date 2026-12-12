package com.kasa.estate_management.payment.c2b;

import java.util.Locale;
import java.util.regex.Pattern;

/** Payment codes: digits whose last digit is a check digit, so a mistyped code is recognised as invalid. */
public final class PaymentCodes {

    private static final Pattern SHAPE = Pattern.compile("[0-9]{6,8}");

    private PaymentCodes() {}

    /** What a payer typed, tidied: spaces, dots and hyphens removed, capitals. Null when nothing is left. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("[\\s.\\-]", "").toUpperCase(Locale.ROOT);
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** True for a code of the right shape whose check digit is correct. It does not say whether a tenancy has it. */
    public static boolean isValid(String code) {
        return code != null && SHAPE.matcher(code).matches() && luhnOk(code);
    }

    static boolean luhnOk(String digits) {
        int sum = 0;
        boolean doubled = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (doubled) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubled = !doubled;
        }
        return sum % 10 == 0;
    }

    /** The digit to append to a body of digits so that the whole passes the check. */
    public static int checkDigit(String body) {
        int sum = 0;
        boolean doubled = true;
        for (int i = body.length() - 1; i >= 0; i--) {
            int d = body.charAt(i) - '0';
            if (doubled) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            doubled = !doubled;
        }
        return (10 - sum % 10) % 10;
    }
}
