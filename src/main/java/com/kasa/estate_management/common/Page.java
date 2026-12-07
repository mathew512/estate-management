package com.kasa.estate_management.common;

import org.springframework.http.ResponseEntity;

import java.util.List;

/** One slice of a list, and how many rows matched in all. */
public record Page<T>(List<T> items, long total) {

    /** The slice as the body, and the full count in the X-Total-Count header. */
    public ResponseEntity<List<T>> toResponse() {
        return ResponseEntity.ok()
            .header("X-Total-Count", String.valueOf(total))
            .body(items);
    }
}
