package com.kasa.estate_management.payment.c2b;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentCodesTest {

    @Test
    void whatAPayerTypesIsTidiedUp() {
        assertThat(PaymentCodes.normalize(" 48-21 39 ")).isEqualTo("482139");
        assertThat(PaymentCodes.normalize("48.2139")).isEqualTo("482139");
        assertThat(PaymentCodes.normalize("   ")).isNull();
        assertThat(PaymentCodes.normalize(null)).isNull();
    }

    @Test
    void theCheckDigitFollowsTheStandardLuhnRule() {
        assertThat(PaymentCodes.checkDigit("7992739871")).isEqualTo(3); // the textbook example, 79927398713
        assertThat(PaymentCodes.luhnOk("79927398713")).isTrue();
        assertThat(PaymentCodes.luhnOk("79927398710")).isFalse();
    }

    @Test
    void aCodeWithItsCheckDigitIsValidAndEverySingleTypoIsCaught() {
        String body = "48213";
        String code = body + PaymentCodes.checkDigit(body);
        assertThat(PaymentCodes.isValid(code)).isTrue();

        for (int position = 0; position < code.length(); position++) {
            for (char wrong = '0'; wrong <= '9'; wrong++) {
                if (wrong == code.charAt(position)) {
                    continue;
                }
                String typo = code.substring(0, position) + wrong + code.substring(position + 1);
                assertThat(PaymentCodes.isValid(typo)).as("typo " + typo).isFalse();
            }
        }
    }

    @Test
    void swappingTwoNeighbouringDigitsIsCaughtExceptForTheNineAndZeroPair() {
        for (String body : new String[] {"48213", "73615", "12984"}) {
            String code = body + PaymentCodes.checkDigit(body);
            for (int i = 0; i < code.length() - 1; i++) {
                char a = code.charAt(i);
                char b = code.charAt(i + 1);
                if (a == b || (a == '0' && b == '9') || (a == '9' && b == '0')) {
                    continue;
                }
                String swapped = code.substring(0, i) + b + a + code.substring(i + 2);
                assertThat(PaymentCodes.isValid(swapped)).as("swap " + swapped).isFalse();
            }
        }
    }

    @Test
    void thingsThatAreNotCodesAreRefused() {
        assertThat(PaymentCodes.isValid(null)).isFalse();
        assertThat(PaymentCodes.isValid("")).isFalse();
        assertThat(PaymentCodes.isValid("ABC123")).isFalse();
        assertThat(PaymentCodes.isValid("12345")).isFalse();       // too short
        assertThat(PaymentCodes.isValid("123456789")).isFalse();   // too long
        assertThat(PaymentCodes.isValid("K482139")).isFalse();     // a letter
    }
}
