package com.kasa.estate_management.publicsite;

import com.kasa.estate_management.notification.model.NotificationType;
import com.kasa.estate_management.notification.service.NotificationService;
import com.kasa.estate_management.publicsite.PublicDtos.EnquiryKind;
import com.kasa.estate_management.publicsite.PublicDtos.EnquiryRequest;
import com.kasa.estate_management.publicsite.PublicDtos.PublicUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
public class PublicService {

    private record Base(UUID id, String propertyName, String location, String unitNumber, BigDecimal rent,
                        Integer bedrooms, Integer bathrooms, String description) {}

    private final JdbcClient jdbc;
    private final NotificationService notificationService;
    private final String notifyEmail;

    public PublicService(DataSource dataSource,
                         NotificationService notificationService,
                         @Value("${enquiries.notify-email:}") String notifyEmail) {
        this.jdbc = JdbcClient.create(dataSource);
        this.notificationService = notificationService;
        this.notifyEmail = notifyEmail == null ? "" : notifyEmail.trim();
    }

    /** Vacant units of properties a manager has chosen to list. Nothing about tenants or internal records. */
    @Transactional(readOnly = true)
    public List<PublicUnit> vacantUnits() {
        List<Base> base = jdbc.sql("SELECT u.id, p.name AS property_name, p.location, u.unit_number, u.base_rent,"
                + " u.bedrooms, u.bathrooms, u.description"
                + " FROM units u JOIN properties p ON p.id = u.property_id"
                + " WHERE p.public_listing = TRUE AND u.status = 'VACANT'"
                + " ORDER BY p.name, u.unit_number LIMIT 200")
            .query((rs, rowNum) -> new Base(
                rs.getObject("id", UUID.class),
                rs.getString("property_name"),
                rs.getString("location"),
                rs.getString("unit_number"),
                rs.getBigDecimal("base_rent"),
                rs.getObject("bedrooms", Integer.class),
                rs.getObject("bathrooms", Integer.class),
                rs.getString("description")))
            .list();
        if (base.isEmpty()) {
            return List.of();
        }

        Map<UUID, List<UUID>> photos = new HashMap<>();
        jdbc.sql("SELECT unit_id, id FROM unit_photos WHERE unit_id IN (:ids) ORDER BY unit_id, sort_order, created_at")
            .param("ids", base.stream().map(Base::id).toList())
            .query(rs -> {
                photos.computeIfAbsent(rs.getObject("unit_id", UUID.class), k -> new ArrayList<>())
                    .add(rs.getObject("id", UUID.class));
            });

        return base.stream()
            .map(b -> new PublicUnit(b.id(), b.propertyName(), b.location(), b.unitNumber(), b.rent(),
                b.bedrooms(), b.bathrooms(), b.description(), photos.getOrDefault(b.id(), List.of())))
            .toList();
    }

    /** A photo is visible only while its unit is vacant and its property is listed. */
    @Transactional(readOnly = true)
    public Optional<byte[]> photo(UUID photoId, boolean thumb) {
        String column = thumb ? "ph.thumb" : "ph.content"; // fixed text, never taken from the request
        return jdbc.sql("SELECT " + column + " FROM unit_photos ph"
                + " JOIN units u ON u.id = ph.unit_id"
                + " JOIN properties p ON p.id = u.property_id"
                + " WHERE ph.id = :id AND u.status = 'VACANT' AND p.public_listing = TRUE")
            .param("id", photoId)
            .query((rs, n) -> rs.getBytes(1))
            .optional();
    }

    public void submitEnquiry(EnquiryRequest request) {
        submitEnquiry(request, null);
    }

    /** Stores the enquiry and, if an address is configured, queues an email to the team. accountId may be null. */
    @Transactional
    public void submitEnquiry(EnquiryRequest request, UUID accountId) {
        // A unit is attached only if it really is public and vacant, so this cannot be used to probe other units.
        UUID unitId = (request.unitId() != null && isPublicVacant(request.unitId())) ? request.unitId() : null;

        String name = clean(request.fullName());
        String phone = clean(request.phoneNumber());
        String email = (request.email() == null || request.email().isBlank()) ? null : clean(request.email());
        String message = clean(request.message());

        String id = jdbc.sql("INSERT INTO enquiries (kind, full_name, phone_number, email, message, unit_id, site_account_id)"
                + " VALUES (:kind, :name, :phone, CAST(:email AS varchar), :message, CAST(:unit AS uuid),"
                + " CAST(:account AS uuid)) RETURNING CAST(id AS text)")
            .param("kind", request.kind().name())
            .param("name", name)
            .param("phone", phone)
            .param("email", email)
            .param("message", message)
            .param("unit", unitId)
            .param("account", accountId)
            .query(String.class)
            .single();

        if (notifyEmail.isEmpty()) {
            return;
        }

        String unitLabel = unitId == null ? null : jdbc.sql("SELECT p.name || ' / ' || u.unit_number"
                + " FROM units u JOIN properties p ON p.id = u.property_id WHERE u.id = :id")
            .param("id", unitId)
            .query(String.class)
            .single();

        StringBuilder body = new StringBuilder("New enquiry from the website\n\n");
        body.append("Type: ").append(label(request.kind())).append('\n');
        body.append("Name: ").append(name).append('\n');
        body.append("Phone: ").append(phone).append('\n');
        if (email != null) {
            body.append("Email: ").append(email).append('\n');
        }
        if (accountId != null) {
            body.append("Sent from a website account\n");
        }
        if (unitLabel != null) {
            body.append("About the unit: ").append(unitLabel).append('\n');
        }
        body.append("\nMessage:\n").append(message).append('\n');

        notificationService.queueEmail(notifyEmail, "New website enquiry: " + label(request.kind()),
            body.toString(), NotificationType.GENERAL, "ENQUIRY:" + id);
    }

    private boolean isPublicVacant(UUID unitId) {
        Long count = jdbc.sql("SELECT count(*) FROM units u JOIN properties p ON p.id = u.property_id"
                + " WHERE u.id = :id AND u.status = 'VACANT' AND p.public_listing = TRUE")
            .param("id", unitId)
            .query(Long.class)
            .single();
        return count != null && count > 0;
    }

    private static String label(EnquiryKind kind) {
        return switch (kind) {
            case RENT -> "Looking for a home";
            case MANAGEMENT -> "Landlord, property management";
            case OTHER -> "Other";
        };
    }

    /** Postgres refuses NUL characters in text, so they are removed. */
    private static String clean(String text) {
        return text == null ? null : text.replace("\u0000", "").trim();
    }
}
