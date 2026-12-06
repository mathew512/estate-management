package com.kasa.estate_management.media;

import com.kasa.estate_management.media.MediaDtos.DetailsRequest;
import com.kasa.estate_management.media.MediaDtos.PhotoSummary;
import com.kasa.estate_management.media.MediaDtos.UnitMedia;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Who may call what is decided in SecurityConfig: all staff can look, only managers and admins can change.
 */
@RestController
@RequestMapping("/api/v1")
public class UnitMediaController {

    private final UnitMediaService media;

    public UnitMediaController(UnitMediaService media) {
        this.media = media;
    }

    @GetMapping("/units/{unitId}/photos")
    public List<PhotoSummary> photos(@PathVariable("unitId") UUID unitId) {
        return media.photos(unitId);
    }

    /** The picture itself. size=thumb returns the small version. Staff load it with their token. */
    @GetMapping("/units/{unitId}/photos/{photoId}/image")
    public ResponseEntity<byte[]> image(@PathVariable("unitId") UUID unitId,
                                        @PathVariable("photoId") UUID photoId,
                                        @RequestParam(name = "size", required = false, defaultValue = "full") String size) {
        return media.staffImage(unitId, photoId, "thumb".equals(size))
            .map(bytes -> ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .body(bytes))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping(value = "/units/{unitId}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PhotoSummary> upload(@PathVariable("unitId") UUID unitId,
                                               @RequestParam("file") MultipartFile file) {
        byte[] data;
        try {
            data = file.getBytes();
        } catch (IOException e) {
            throw new IllegalArgumentException("The file could not be read");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(media.addPhoto(unitId, data));
    }

    @DeleteMapping("/units/{unitId}/photos/{photoId}")
    public ResponseEntity<Void> delete(@PathVariable("unitId") UUID unitId, @PathVariable("photoId") UUID photoId) {
        media.deletePhoto(unitId, photoId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/units/{unitId}/photos/{photoId}/cover")
    public List<PhotoSummary> cover(@PathVariable("unitId") UUID unitId, @PathVariable("photoId") UUID photoId) {
        return media.makeCover(unitId, photoId);
    }

    /** Replaces the three details. Leaving one out clears it. */
    @PatchMapping("/units/{unitId}/details")
    public UnitMedia details(@PathVariable("unitId") UUID unitId, @Valid @RequestBody DetailsRequest request) {
        return media.updateDetails(unitId, request.bedrooms(), request.bathrooms(), request.description());
    }

    /** Details and photo counts for every unit of a property, for the property page. */
    @GetMapping("/properties/{propertyId}/unit-media")
    public List<UnitMedia> propertyMedia(@PathVariable("propertyId") UUID propertyId) {
        return media.propertyMedia(propertyId);
    }
}
