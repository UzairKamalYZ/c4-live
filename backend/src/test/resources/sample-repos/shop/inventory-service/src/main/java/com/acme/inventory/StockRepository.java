package com.acme.inventory;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class StockRepository {

    private final JdbcTemplate jdbc;

    public StockRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean reserve(String sku, int quantity) {
        return jdbc.update("update stock set qty = qty - ? where sku = ? and qty >= ?", quantity, sku, quantity) == 1;
    }
}
