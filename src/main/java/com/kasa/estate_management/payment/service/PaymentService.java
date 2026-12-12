package com.kasa.estate_management.payment.service;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.billing.model.Invoice;
import com.kasa.estate_management.billing.model.InvoiceStatus;
import com.kasa.estate_management.billing.repository.InvoiceRepository;
import com.kasa.estate_management.notification.service.TenantNotifier;
import com.kasa.estate_management.payment.mpesa.MpesaClient;
import com.kasa.estate_management.payment.model.Payment;
import com.kasa.estate_management.payment.model.PaymentMethod;
import com.kasa.estate_management.payment.model.PaymentStatus;
import com.kasa.estate_management.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientResponseException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private record HeldPayment(boolean needsReconciliation, BigDecimal money, UUID invoiceId, String receipt) {}

    private final PaymentRepository paymentRepository;
    private final InvoiceRepository invoiceRepository;
    private final MpesaClient mpesaClient;
    private final TenantNotifier tenantNotifier;
    private final AuditService auditService;
    private final JdbcClient jdbc;

    public PaymentService(PaymentRepository paymentRepository,
                          InvoiceRepository invoiceRepository,
                          MpesaClient mpesaClient,
                          TenantNotifier tenantNotifier,
                          AuditService auditService,
                          DataSource dataSource) {
        this.paymentRepository = paymentRepository;
        this.invoiceRepository = invoiceRepository;
        this.mpesaClient = mpesaClient;
        this.tenantNotifier = tenantNotifier;
        this.auditService = auditService;
        this.jdbc = JdbcClient.create(dataSource);
    }

    @Transactional
    public Payment recordManualPayment(UUID invoiceId, BigDecimal amount, PaymentMethod method, String reference) {
        if (method == PaymentMethod.MPESA) {
            throw new IllegalArgumentException("M-Pesa payments are recorded automatically via STK Push");
        }

        Invoice invoice = invoiceRepository.findByIdForUpdate(invoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        applyToInvoice(invoice, amount);

        Payment payment = Payment.builder()
            .invoice(invoice)
            .amount(amount)
            .method(method)
            .status(PaymentStatus.SUCCESS)
            .reference(reference)
            .paidAt(Instant.now())
            .build();

        Payment saved = paymentRepository.save(payment);

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        String ref = (reference == null || reference.isBlank()) ? "" : " (ref " + shorten(reference, 60) + ")";
        auditService.record(AuditAction.PAYMENT_RECORDED, "INVOICE", invoice.getId(),
            "Recorded " + method + " payment " + saved.getId() + " of " + amount.toPlainString() + ref
                + "; invoice now " + invoice.getStatus() + ", balance " + balance.toPlainString());

        tenantNotifier.paymentReceived(saved, invoice);
        return saved;
    }

    /**
     * Sends an STK Push prompt to the customer's phone and records a PENDING payment.
     * Not transactional on purpose: we don't hold a database transaction open while
     * waiting on Safaricom. The payment only moves the invoice once the callback confirms it.
     */
    public Payment initiateMpesaPayment(UUID invoiceId, String phoneNumber, BigDecimal requestedAmount) {
        Invoice invoice = invoiceRepository.findById(invoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        if (balance.signum() <= 0) {
            throw new IllegalArgumentException("This invoice is already fully paid");
        }

        BigDecimal amount = (requestedAmount != null) ? requestedAmount : balance;
        if (amount.compareTo(balance) > 0) {
            throw new IllegalArgumentException(
                "Payment of " + amount + " exceeds the outstanding balance of " + balance);
        }

        String accountReference = "INV-" + invoiceId.toString().substring(0, 8);

        MpesaClient.StkPushResult result;
        try {
            result = mpesaClient.stkPush(phoneNumber, amount, accountReference, "Rent payment");
        } catch (RestClientResponseException e) {
            throw new IllegalStateException(
                "M-Pesa rejected the request (HTTP " + e.getStatusCode().value() + ")");
        }

        if (!"0".equals(result.responseCode())) {
            throw new IllegalStateException("M-Pesa did not accept the request: " + result.customerMessage());
        }

        Payment payment = Payment.builder()
            .invoice(invoice)
            .amount(amount)
            .method(PaymentMethod.MPESA)
            .status(PaymentStatus.PENDING)
            .phoneNumber(phoneNumber)
            .merchantRequestId(result.merchantRequestId())
            .checkoutRequestId(result.checkoutRequestId())
            .build();

        Payment saved = paymentRepository.save(payment);

        // The prompt is already on the customer's phone, so an audit problem must not fail the request.
        auditService.recordBestEffort(AuditAction.MPESA_PROMPT_SENT, "INVOICE", invoice.getId(),
            "Sent an M-Pesa prompt for payment " + saved.getId() + " of " + amount.toPlainString());

        return saved;
    }

    /**
     * Applies the result Safaricom reports for an STK Push. Safe to call more than once
     * for the same CheckoutRequestID: only a PENDING payment is ever changed, except that a late
     * callback fills in the receipt number of a payment that was confirmed by a status query.
     */
    @Transactional
    public void handleMpesaCallback(String checkoutRequestId, int resultCode, String resultDesc,
                                    BigDecimal paidAmount, String receiptNumber) {
        Optional<Payment> found = paymentRepository.findByCheckoutRequestIdForUpdate(checkoutRequestId);
        if (found.isEmpty()) {
            log.warn("M-Pesa callback for unknown CheckoutRequestID {}", checkoutRequestId);
            return;
        }

        Payment payment = found.get();
        if (payment.getStatus() != PaymentStatus.PENDING) {
            addLateReceipt(payment, checkoutRequestId, resultCode, receiptNumber);
            return;
        }

        if (resultCode != 0) {
            payment.setStatus(PaymentStatus.FAILED);
            payment.setResultDescription(truncate(resultDesc));
            paymentRepository.save(payment);

            auditService.record(AuditAction.MPESA_PAYMENT_FAILED, "INVOICE", payment.getInvoice().getId(),
                "M-Pesa payment " + payment.getId() + " failed (code " + resultCode + "): "
                    + shorten(resultDesc, 200));
            return;
        }

        if (receiptNumber == null || receiptNumber.isBlank()) {
            throw new IllegalArgumentException("Successful M-Pesa callback is missing the receipt number");
        }
        if (paymentRepository.existsByMpesaReceiptNumber(receiptNumber)) {
            log.warn("M-Pesa receipt {} was already recorded", receiptNumber);
            return;
        }

        Invoice invoice = invoiceRepository.findByIdForUpdate(payment.getInvoice().getId())
            .orElseThrow(() -> new IllegalStateException("Invoice missing for payment " + payment.getId()));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        boolean amountMatches = paidAmount != null && paidAmount.compareTo(payment.getAmount()) == 0;
        boolean fitsBalance = balance.signum() > 0 && payment.getAmount().compareTo(balance) <= 0;

        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setMpesaReceiptNumber(receiptNumber);
        payment.setPaidAt(Instant.now());

        boolean applied = false;
        if (amountMatches && fitsBalance) {
            applyToInvoice(invoice, payment.getAmount());
            payment.setResultDescription(truncate(resultDesc));
            applied = true;
        } else {
            // Money was received, so we record it, but we don't touch the invoice automatically.
            log.warn("M-Pesa payment {} (receipt {}) needs manual reconciliation", payment.getId(), receiptNumber);
            payment.setResultDescription("RECEIVED BUT NOT APPLIED - needs manual reconciliation");
        }

        Payment saved = paymentRepository.save(payment);

        // What Safaricom really sent, and whether staff must deal with it, are kept as plain columns.
        jdbc.sql("UPDATE payments SET received_amount = CAST(:received AS numeric), needs_reconciliation = :flag"
                + " WHERE id = :id")
            .param("received", paidAmount)
            .param("flag", !applied)
            .param("id", saved.getId())
            .update();

        if (applied) {
            BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
            auditService.record(AuditAction.MPESA_PAYMENT_CONFIRMED, "INVOICE", invoice.getId(),
                "M-Pesa payment " + saved.getId() + " of " + saved.getAmount().toPlainString()
                    + " confirmed (receipt " + receiptNumber + "); invoice now " + invoice.getStatus()
                    + ", balance " + remaining.toPlainString());

            // Only confirm to the tenant when the money actually reached their invoice.
            tenantNotifier.paymentReceived(saved, invoice);
        } else {
            auditService.record(AuditAction.MPESA_NEEDS_RECONCILIATION, "INVOICE", invoice.getId(),
                "M-Pesa receipt " + receiptNumber + ": " + paidAmount + " received (requested "
                    + payment.getAmount().toPlainString() + ") but not applied; needs manual reconciliation");
        }
    }

    /** A callback that arrives after a status query already settled the payment may carry the missing receipt number. */
    private void addLateReceipt(Payment payment, String checkoutRequestId, int resultCode, String receiptNumber) {
        boolean worthAdding = payment.getStatus() == PaymentStatus.SUCCESS
            && resultCode == 0
            && payment.getMpesaReceiptNumber() == null
            && receiptNumber != null && !receiptNumber.isBlank()
            && !paymentRepository.existsByMpesaReceiptNumber(receiptNumber);

        if (!worthAdding) {
            log.info("Ignoring repeated M-Pesa callback for {}", checkoutRequestId);
            return;
        }

        payment.setMpesaReceiptNumber(receiptNumber);
        paymentRepository.save(payment);
        auditService.record(AuditAction.MPESA_PAYMENT_CONFIRMED, "INVOICE", payment.getInvoice().getId(),
            "Receipt number " + receiptNumber + " added to M-Pesa payment " + payment.getId()
                + " by a late callback");
    }

    /**
     * Safaricom's status query said this prompt was paid, but it does not give a receipt number. The requested
     * amount is applied (a successful prompt always charges exactly what was asked), unless the invoice can no
     * longer take it, in which case the payment goes to the reconciliation queue. Safe to call twice.
     */
    @Transactional
    public void confirmFromStatusQuery(String checkoutRequestId) {
        Optional<Payment> found = paymentRepository.findByCheckoutRequestIdForUpdate(checkoutRequestId);
        if (found.isEmpty()) {
            log.warn("Status query result for unknown CheckoutRequestID {}", checkoutRequestId);
            return;
        }

        Payment payment = found.get();
        if (payment.getStatus() != PaymentStatus.PENDING) {
            log.info("Payment for {} was already settled", checkoutRequestId);
            return;
        }

        Invoice invoice = invoiceRepository.findByIdForUpdate(payment.getInvoice().getId())
            .orElseThrow(() -> new IllegalStateException("Invoice missing for payment " + payment.getId()));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        boolean fitsBalance = balance.signum() > 0 && payment.getAmount().compareTo(balance) <= 0;

        payment.setStatus(PaymentStatus.SUCCESS);
        payment.setPaidAt(Instant.now());
        if (fitsBalance) {
            applyToInvoice(invoice, payment.getAmount());
            payment.setResultDescription("Confirmed by M-Pesa status query (receipt number not provided)");
        } else {
            payment.setResultDescription("RECEIVED BUT NOT APPLIED - confirmed by M-Pesa status query");
        }
        Payment saved = paymentRepository.save(payment);

        jdbc.sql("UPDATE payments SET received_amount = amount, needs_reconciliation = :flag WHERE id = :id")
            .param("flag", !fitsBalance)
            .param("id", saved.getId())
            .update();

        if (fitsBalance) {
            BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
            auditService.record(AuditAction.MPESA_PAYMENT_CONFIRMED, "INVOICE", invoice.getId(),
                "M-Pesa payment " + saved.getId() + " of " + saved.getAmount().toPlainString()
                    + " confirmed by status query (no receipt number yet); invoice now " + invoice.getStatus()
                    + ", balance " + remaining.toPlainString());
            tenantNotifier.paymentReceived(saved, invoice);
        } else {
            auditService.record(AuditAction.MPESA_NEEDS_RECONCILIATION, "INVOICE", invoice.getId(),
                "M-Pesa payment " + saved.getId() + " of " + saved.getAmount().toPlainString()
                    + " confirmed by status query but the invoice can no longer take it; needs manual reconciliation");
        }
    }

    /** The CheckoutRequestID of an M-Pesa payment that is still waiting for an answer, or empty. */
    public Optional<String> pendingMpesaCheckoutId(UUID paymentId) {
        return jdbc.sql("SELECT checkout_request_id FROM payments WHERE id = :id AND method = 'MPESA'"
                + " AND status = 'PENDING' AND checkout_request_id IS NOT NULL")
            .param("id", paymentId)
            .query(String.class)
            .optional();
    }

    /** Notes that Safaricom was asked about this payment now. */
    public void recordStatusCheck(UUID paymentId) {
        jdbc.sql("UPDATE payments SET last_checked_at = now(), check_attempts = check_attempts + 1 WHERE id = :id")
            .param("id", paymentId)
            .update();
    }

    /**
     * Prompts worth asking about now: pending for more than 3 minutes but less than a day, at most 6 checks so far,
     * and not checked in the last 4 minutes. Oldest first.
     */
    public List<UUID> paymentsDueForStatusCheck(int limit) {
        return jdbc.sql("SELECT id FROM payments WHERE method = 'MPESA' AND status = 'PENDING'"
                + " AND checkout_request_id IS NOT NULL"
                + " AND created_at < now() - interval '3 minutes'"
                + " AND created_at > now() - interval '24 hours'"
                + " AND check_attempts < 6"
                + " AND (last_checked_at IS NULL OR last_checked_at < now() - interval '4 minutes')"
                + " ORDER BY created_at, id LIMIT :limit")
            .param("limit", limit)
            .query((rs, n) -> rs.getObject(1, UUID.class))
            .list();
    }

    /**
     * Staff decision: the money that arrived (and was not applied automatically) belongs on this invoice.
     * The full received amount is applied, or nothing is. The invoice must be the same tenant's.
     */
    @Transactional
    public Payment reconcile(User actor, UUID paymentId, UUID targetInvoiceId, String note) {
        HeldPayment held = lockPayment(paymentId);
        if (!held.needsReconciliation()) {
            throw new IllegalArgumentException("This payment does not need reconciliation");
        }

        Invoice original = invoiceRepository.findById(held.invoiceId())
            .orElseThrow(() -> new IllegalStateException("Invoice missing for payment " + paymentId));
        Invoice target = invoiceRepository.findByIdForUpdate(targetInvoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + targetInvoiceId));

        if (!original.getLease().getTenant().getId().equals(target.getLease().getTenant().getId())) {
            throw new IllegalArgumentException("Choose an invoice of the same tenant as the payment");
        }

        applyToInvoice(target, held.money()); // refuses a paid invoice, or one that owes less than the payment

        jdbc.sql("UPDATE payments SET invoice_id = :invoice, amount = :money, needs_reconciliation = FALSE,"
                + " reconciled_at = now(), reconciled_by = :actor, reconciliation_note = CAST(:note AS varchar),"
                + " result_description = 'Reconciled by staff and applied to the invoice'"
                + " WHERE id = :id")
            .param("invoice", target.getId())
            .param("money", held.money())
            .param("actor", actor.getId())
            .param("note", cleanNote(note))
            .param("id", paymentId)
            .update();

        BigDecimal remaining = target.getTotalAmount().subtract(target.getAmountPaid());
        auditService.record(AuditAction.PAYMENT_RECONCILED, "INVOICE", target.getId(),
            "Applied M-Pesa payment " + paymentId + " (receipt " + held.receipt() + ") of "
                + held.money().toPlainString() + " to this invoice; invoice now " + target.getStatus()
                + ", balance " + remaining.toPlainString());

        // Read after the update above, so the receipt SMS shows the amount that was applied.
        Payment payment = paymentRepository.findById(paymentId)
            .orElseThrow(() -> new IllegalStateException("Payment missing: " + paymentId));
        tenantNotifier.paymentReceived(payment, target);
        return payment;
    }

    /** Staff decision: this money was dealt with outside the system (for example refunded). Nothing is applied. */
    @Transactional
    public void resolveWithoutApplying(User actor, UUID paymentId, String note) {
        HeldPayment held = lockPayment(paymentId);
        if (!held.needsReconciliation()) {
            throw new IllegalArgumentException("This payment does not need reconciliation");
        }

        String cleaned = cleanNote(note);
        if (cleaned == null) {
            throw new IllegalArgumentException("A note is required to mark a payment as handled outside the system");
        }

        jdbc.sql("UPDATE payments SET needs_reconciliation = FALSE, reconciled_at = now(), reconciled_by = :actor,"
                + " reconciliation_note = :note,"
                + " result_description = 'Handled outside the system (not applied to any invoice)'"
                + " WHERE id = :id")
            .param("actor", actor.getId())
            .param("note", cleaned)
            .param("id", paymentId)
            .update();

        auditService.record(AuditAction.PAYMENT_RESOLVED_MANUALLY, "INVOICE", held.invoiceId(),
            "Marked M-Pesa payment " + paymentId + " (receipt " + held.receipt() + ") of "
                + held.money().toPlainString() + " as handled outside the system; not applied to any invoice");
    }

    public List<Payment> getByInvoice(UUID invoiceId) {
        return paymentRepository.findByInvoiceId(invoiceId);
    }

    /** Locks the payment row, so two people cannot resolve the same payment at the same moment. */
    private HeldPayment lockPayment(UUID paymentId) {
        return jdbc.sql("SELECT needs_reconciliation, COALESCE(received_amount, amount) AS money, invoice_id,"
                + " mpesa_receipt_number FROM payments WHERE id = :id FOR UPDATE")
            .param("id", paymentId)
            .query((rs, n) -> new HeldPayment(
                rs.getBoolean("needs_reconciliation"),
                rs.getBigDecimal("money"),
                rs.getObject("invoice_id", UUID.class),
                rs.getString("mpesa_receipt_number")))
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Payment not found: " + paymentId));
    }

    /**
     * Applies money that arrived on its own (a Paybill or Till payment) to one invoice. In strict mode the whole
     * amount must fit what the invoice owes; otherwise only what it still owes is taken. Returns the payment that
     * was recorded, or null if the invoice owes nothing (and strict is off).
     */
    @Transactional
    public Payment applyExternalPayment(UUID invoiceId, BigDecimal amount, String reference, boolean strict) {
        Invoice invoice = invoiceRepository.findByIdForUpdate(invoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        BigDecimal portion = strict ? amount : amount.min(balance);
        if (!strict && portion.signum() <= 0) {
            return null;
        }

        applyToInvoice(invoice, portion); // in strict mode this refuses an amount larger than the balance

        Payment saved = paymentRepository.save(Payment.builder()
            .invoice(invoice)
            .amount(portion)
            .method(PaymentMethod.MPESA)
            .status(PaymentStatus.SUCCESS)
            .reference(shorten(reference, 100))
            .paidAt(Instant.now())
            .resultDescription("Received by Paybill or Till")
            .build());

        BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        auditService.record(AuditAction.PAYMENT_RECORDED, "INVOICE", invoice.getId(),
            "Recorded M-Pesa Paybill/Till payment " + saved.getId() + " of " + portion.toPlainString()
                + " (ref " + shorten(reference, 60) + "); invoice now " + invoice.getStatus()
                + ", balance " + remaining.toPlainString());

        tenantNotifier.paymentReceived(saved, invoice);
        return saved;
    }

    /**
     * Pays part or all of an invoice from the tenant's credit balance. Takes only what the invoice still owes.
     * Returns the payment that was recorded, or null if the invoice owes nothing. The credit ledger is kept by
     * CreditService, which calls this inside its own transaction; no SMS is sent, as no new money arrived.
     */
    @Transactional
    public Payment applyCreditPayment(UUID invoiceId, BigDecimal amount) {
        Invoice invoice = invoiceRepository.findByIdForUpdate(invoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        BigDecimal portion = amount.min(balance);
        if (portion.signum() <= 0) {
            return null;
        }

        applyToInvoice(invoice, portion);

        Payment saved = paymentRepository.save(Payment.builder()
            .invoice(invoice)
            .amount(portion)
            .method(PaymentMethod.CREDIT)
            .status(PaymentStatus.SUCCESS)
            .paidAt(Instant.now())
            .resultDescription("Paid from the tenant's credit balance")
            .build());

        BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        auditService.record(AuditAction.PAYMENT_RECORDED, "INVOICE", invoice.getId(),
            "Applied " + portion.toPlainString() + " from the tenant's credit balance (payment " + saved.getId()
                + "); invoice now " + invoice.getStatus() + ", balance " + remaining.toPlainString());
        return saved;
    }

    /**
     * Pays part or all of an invoice from a lease's deposit. Takes only what the invoice still owes. Returns the
     * payment that was recorded, or null if the invoice owes nothing. The deposit ledger is kept by DepositService,
     * which calls this inside its own transaction.
     */
    @Transactional
    public Payment applyDepositPayment(UUID invoiceId, BigDecimal amount) {
        Invoice invoice = invoiceRepository.findByIdForUpdate(invoiceId)
            .orElseThrow(() -> new IllegalArgumentException("Invoice not found: " + invoiceId));

        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        BigDecimal portion = amount.min(balance);
        if (portion.signum() <= 0) {
            return null;
        }

        applyToInvoice(invoice, portion);

        Payment saved = paymentRepository.save(Payment.builder()
            .invoice(invoice)
            .amount(portion)
            .method(PaymentMethod.DEPOSIT)
            .status(PaymentStatus.SUCCESS)
            .paidAt(Instant.now())
            .resultDescription("Paid from the lease deposit")
            .build());

        BigDecimal remaining = invoice.getTotalAmount().subtract(invoice.getAmountPaid());
        auditService.record(AuditAction.PAYMENT_RECORDED, "INVOICE", invoice.getId(),
            "Applied " + portion.toPlainString() + " from the lease deposit (payment " + saved.getId()
                + "); invoice now " + invoice.getStatus() + ", balance " + remaining.toPlainString());
        return saved;
    }

    private void applyToInvoice(Invoice invoice, BigDecimal amount) {
        BigDecimal balance = invoice.getTotalAmount().subtract(invoice.getAmountPaid());

        if (balance.signum() <= 0) {
            throw new IllegalArgumentException("This invoice is already fully paid");
        }
        if (amount.compareTo(balance) > 0) {
            throw new IllegalArgumentException(
                "Payment of " + amount + " exceeds the outstanding balance of " + balance);
        }

        invoice.setAmountPaid(invoice.getAmountPaid().add(amount));

        if (invoice.getAmountPaid().compareTo(invoice.getTotalAmount()) >= 0) {
            invoice.setStatus(InvoiceStatus.PAID);
        } else if (invoice.getStatus() != InvoiceStatus.OVERDUE) {
            invoice.setStatus(InvoiceStatus.PARTIALLY_PAID);
        }

        invoiceRepository.save(invoice);
    }

    private static String cleanNote(String note) {
        if (note == null) {
            return null;
        }
        String cleaned = note.replaceAll("[\\p{Cntrl}&&[^\\n\\r]]", "").trim();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > 500 ? cleaned.substring(0, 500) : cleaned;
    }

    private static String truncate(String text) {
        return shorten(text, 250);
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return null;
        }
        return text.length() > max ? text.substring(0, max) : text;
    }
}
