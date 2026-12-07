package com.kasa.estate_management.common;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PagedQuery {

    private PagedQuery() {}

    /**
     * Runs a list query one page at a time. {@code base} is the query up to and including its filters, with
     * no ORDER BY and no LIMIT. {@code orderBy} is the ORDER BY clause and should end with a unique column
     * so that pages never overlap. The pieces are joined here, with spaces, so a caller cannot glue them
     * together by accident. The total counts every row the filters match, not just this page.
     */
    public static <T> Page<T> run(JdbcClient jdbc, String base, Map<String, Object> params,
                                  String orderBy, Paging paging, RowMapper<T> mapper) {
        Long total = jdbc.sql("SELECT count(*) FROM (" + base + ") AS counted")
            .params(params)
            .query(Long.class)
            .single();

        Map<String, Object> pageParams = new HashMap<>(params);
        pageParams.put("pageLimit", paging.limit());
        pageParams.put("pageOffset", paging.offset());

        List<T> items = jdbc.sql(base + " " + orderBy + " LIMIT :pageLimit OFFSET :pageOffset")
            .params(pageParams)
            .query(mapper)
            .list();

        return new Page<>(items, total == null ? 0 : total);
    }
}
