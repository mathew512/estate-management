package com.kasa.estate_management.payment.c2b;

/** Kenyan phone numbers in one shape (254712345678), or null when the text is not a full number. */
final class KenyanPhones {

    private KenyanPhones() {}

    static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.length() == 10 && digits.startsWith("0")) {
            return "254" + digits.substring(1);
        }
        if (digits.length() == 9 && (digits.startsWith("7") || digits.startsWith("1"))) {
            return "254" + digits;
        }
        if (digits.length() == 12 && digits.startsWith("254")) {
            return digits;
        }
        return null;
    }
}
