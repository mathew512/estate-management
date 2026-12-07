package com.kasa.estate_management.common;

/** Which slice of a list was asked for. Values outside the allowed range are pulled back into it. */
public record Paging(int limit, int offset) {

    public static Paging of(Integer limit, Integer offset, int defaultLimit, int maxLimit) {
        int size = (limit == null) ? defaultLimit : Math.max(1, Math.min(limit, maxLimit));
        int start = (offset == null) ? 0 : Math.max(0, offset);
        return new Paging(size, start);
    }
}
