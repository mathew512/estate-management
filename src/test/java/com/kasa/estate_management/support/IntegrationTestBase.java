package com.kasa.estate_management.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

/**
 * Settings given here outrank environment variables, which in turn outrank the properties files. That matters:
 * an exported MPESA_CONSUMER_KEY would otherwise override the empty value in application-test.properties, and the
 * tests would start talking to the real Safaricom sandbox.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "mpesa.base-url=https://sandbox.safaricom.co.ke",
        "mpesa.consumer-key=",
        "mpesa.consumer-secret=",
        "mpesa.passkey=",
        "mpesa.shortcode=174379",
        "mpesa.callback-url=",
        "mpesa.callback-secret=test-callback-secret",
        "mpesa.c2b-shortcode=",
        "mpesa.public-base-url=",
        "mpesa.paybill-number=555000",
        "mpesa.till-number=",
        "mpesa.status-check.enabled=false",
        "notifications.sms.provider=log",
        "notifications.email.provider=log"
    })
@ActiveProfiles("test")
@ContextConfiguration(initializers = TestDatabaseInitializer.class)
public abstract class IntegrationTestBase {

    @Value("${local.server.port}")
    protected int port;

    protected TestApi api() {
        return new TestApi(port);
    }
}
