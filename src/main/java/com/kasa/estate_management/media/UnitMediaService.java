package com.kasa.estate_management.media;

import com.kasa.estate_management.audit.model.AuditAction;
import com.kasa.estate_management.audit.service.AuditService;
import com.kasa.estate_management.media.MediaDtos.PhotoSummary;
import com.kasa.estate_management.media.MediaDtos.UnitMedia;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Service
public class UnitMediaService {

    static final int MAX_PHOTOS = 8;
    static final int MAX_BYTES = 5 * 1024 * 1024;

    private final JdbcClient jdbc;
    private final TransactionTemplate tx;
    private final AuditService audit;
    // Decoding a big photo takes memory, so only a couple are processed at the same time.
    private final Semaphore processing = new Semaphore(2);

    public UnitMediaService(DataSource dataSource, PlatformTransactionManager transactionManager, AuditService audit) {
        this.jdbc = JdbcClient.create(dataSource);
        this.tx = new TransactionTemplate(transactionManager);
        this.audit = audit;
    }

    public PhotoSummary addPhoto(UUID unitId, byte[] data) {
        if (data.length == 0) {
            throw new IllegalArgumentException("The file is empty");
        }
        if (data.length > MAX_BYTES) {
            throw new IllegalArgumentException("That photo is larger than 5 MB");
        }

        ImageProcessor.Processed processed;
        boolean acquired;
        try {
            acquired = processing.tryAcquire(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The upload was interrupted. Please try again.");
        }
        if (!acquired) {
            throw new IllegalStateException("The server is busy with other photos. Please try again in a moment.");
        }
        try {
            processed = ImageProcessor.process(data);
        } finally {
            processing.release();
        }

        return tx.execute(status -> {
            String unitNumber = lockUnit(unitId);
            long existing = jdbc.sql("SELECT count(*) FROM unit_photos WHERE unit_id = :unit")
                .param("unit", unitId).query(Long.class).single();
            if (existing >= MAX_PHOTOS) {
                throw new IllegalArgumentException("A unit can have at most " + MAX_PHOTOS + " photos");
            }
            UUID id = jdbc.sql("""
                    INSERT INTO unit_photos (unit_id, sort_order, width, height, content, thumb)
                    VALUES (:unit, (SELECT COALESCE(MAX(sort_order), 0) + 1 FROM unit_photos WHERE unit_id = :unit),
                            :w, :h, :content, :thumb)
                    RETURNING id""")
                .param("unit", unitId)
                .param("w", processed.width())
                .param("h", processed.height())
                .param("content", processed.full())
                .param("thumb", processed.thumb())
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .single();
            audit.record(AuditAction.UNIT_PHOTO_ADDED, "UNIT", unitId, "Added a photo to unit " + unitNumber);
            return new PhotoSummary(id, processed.width(), processed.height(), existing == 0);
        });
    }

    public List<PhotoSummary> photos(UUID unitId) {
        List<PhotoSummary> rows = jdbc.sql(
                "SELECT id, width, height FROM unit_photos WHERE unit_id = :unit ORDER BY sort_order, created_at")
            .param("unit", unitId)
            .query((rs, n) -> new PhotoSummary(rs.getObject("id", UUID.class), rs.getInt("width"), rs.getInt("height"), false))
            .list();
        List<PhotoSummary> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            PhotoSummary p = rows.get(i);
            result.add(new PhotoSummary(p.id(), p.width(), p.height(), i == 0));
        }
        return result;
    }

    public List<PhotoSummary> makeCover(UUID unitId, UUID photoId) {
        tx.executeWithoutResult(status -> {
            String unitNumber = lockUnit(unitId);
            List<PhotoSummary> current = photos(unitId);
            if (current.stream().noneMatch(p -> p.id().equals(photoId))) {
                throw new IllegalArgumentException("Photo not found: " + photoId);
            }
            if (current.get(0).id().equals(photoId)) {
                return;
            }
            jdbc.sql("""
                    UPDATE unit_photos
                    SET sort_order = (SELECT COALESCE(MIN(sort_order), 0) - 1 FROM unit_photos WHERE unit_id = :unit)
                    WHERE id = :id AND unit_id = :unit""")
                .param("unit", unitId).param("id", photoId).update();
            audit.record(AuditAction.UNIT_PHOTO_COVER_CHANGED, "UNIT", unitId,
                "Changed the cover photo of unit " + unitNumber);
        });
        return photos(unitId);
    }

    public void deletePhoto(UUID unitId, UUID photoId) {
        tx.executeWithoutResult(status -> {
            String unitNumber = lockUnit(unitId);
            int removed = jdbc.sql("DELETE FROM unit_photos WHERE id = :id AND unit_id = :unit")
                .param("id", photoId).param("unit", unitId).update();
            if (removed == 0) {
                throw new IllegalArgumentException("Photo not found: " + photoId);
            }
            audit.record(AuditAction.UNIT_PHOTO_REMOVED, "UNIT", unitId, "Removed a photo from unit " + unitNumber);
        });
    }

    public Optional<byte[]> staffImage(UUID unitId, UUID photoId, boolean thumb) {
        String column = thumb ? "thumb" : "content"; // fixed text, never taken from the request
        return jdbc.sql("SELECT " + column + " FROM unit_photos WHERE id = :id AND unit_id = :unit")
            .param("id", photoId).param("unit", unitId)
            .query((rs, n) -> rs.getBytes(1))
            .optional();
    }

    public UnitMedia updateDetails(UUID unitId, Integer bedrooms, Integer bathrooms, String description) {
        String text = description == null ? null
            : description.replaceAll("[\\p{Cntrl}&&[^\\n\\r]]", "").trim();
        if (text != null && text.isEmpty()) {
            text = null;
        }
        String finalText = text;

        tx.executeWithoutResult(status -> {
            String unitNumber = jdbc.sql("""
                    UPDATE units SET bedrooms = CAST(:bedrooms AS integer), bathrooms = CAST(:bathrooms AS integer),
                                     description = CAST(:description AS varchar)
                    WHERE id = :id RETURNING unit_number""")
                .param("bedrooms", bedrooms).param("bathrooms", bathrooms).param("description", finalText)
                .param("id", unitId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new IllegalArgumentException("Unit not found: " + unitId));
            audit.record(AuditAction.UNIT_DETAILS_CHANGED, "UNIT", unitId, "Updated the details of unit " + unitNumber);
        });
        return propertyMediaFor("u.id = :key", unitId).get(0);
    }

    public List<UnitMedia> propertyMedia(UUID propertyId) {
        return propertyMediaFor("u.property_id = :key", propertyId);
    }

    private List<UnitMedia> propertyMediaFor(String condition, UUID key) {
        return jdbc.sql("""
                SELECT u.id, u.bedrooms, u.bathrooms, u.description,
                       (SELECT count(*) FROM unit_photos ph WHERE ph.unit_id = u.id) AS photo_count,
                       (SELECT ph.id FROM unit_photos ph WHERE ph.unit_id = u.id
                        ORDER BY ph.sort_order, ph.created_at LIMIT 1) AS cover_id
                FROM units u""" + " WHERE " + condition + " ORDER BY u.unit_number")
            .param("key", key)
            .query((rs, n) -> new UnitMedia(
                rs.getObject("id", UUID.class),
                rs.getObject("bedrooms", Integer.class),
                rs.getObject("bathrooms", Integer.class),
                rs.getString("description"),
                rs.getInt("photo_count"),
                rs.getObject("cover_id", UUID.class)))
            .list();
    }

    /** Locks the unit row, so two uploads at the same moment cannot both squeeze past the limit. */
    private String lockUnit(UUID unitId) {
        return jdbc.sql("SELECT unit_number FROM units WHERE id = :id FOR UPDATE")
            .param("id", unitId)
            .query(String.class)
            .optional()
            .orElseThrow(() -> new IllegalArgumentException("Unit not found: " + unitId));
    }
}
