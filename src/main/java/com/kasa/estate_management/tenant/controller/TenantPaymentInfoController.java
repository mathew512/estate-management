package com.kasa.estate_management.tenant.controller;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.tenant.service.TenantService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

/** How a tenant pays by Paybill: the business number and their own payment code for each home. Tenants only. */
@RestController
@RequestMapping("/api/v1/me")
public class TenantPaymentInfoController {

    public record Account(String property, String unit, String code) {}

    public record PaymentInfo(String paybillNumber, String tillNumber, List<Account> accounts) {}

    private final JdbcClient jdbc;
    private final TenantService tenantService;
    private final String paybillNumber;
    private final String tillNumber;

    public TenantPaymentInfoController(DataSource dataSource, TenantService tenantService,
                                       @Value("${mpesa.paybill-number:}") String paybillNumber,
                                       @Value("${mpesa.till-number:}") String tillNumber) {
        this.jdbc = JdbcClient.create(dataSource);
        this.tenantService = tenantService;
        this.paybillNumber = paybillNumber.trim();
        this.tillNumber = tillNumber.trim();
    }

    @GetMapping("/payment-info")
    public PaymentInfo info(@AuthenticationPrincipal User user) {
        UUID tenantId = tenantService.getByUserId(user.getId()).getId();
        List<Account> accounts = jdbc.sql("SELECT pr.name AS property_name, u.unit_number, l.payment_code"
                + " FROM leases l JOIN units u ON u.id = l.unit_id JOIN properties pr ON pr.id = u.property_id"
                + " WHERE l.tenant_id = :tenant AND l.status = 'ACTIVE' ORDER BY pr.name, u.unit_number")
            .param("tenant", tenantId)
            .query((rs, n) -> new Account(rs.getString("property_name"), rs.getString("unit_number"),
                rs.getString("payment_code")))
            .list();
        return new PaymentInfo(paybillNumber, tillNumber, accounts);
    }
}
