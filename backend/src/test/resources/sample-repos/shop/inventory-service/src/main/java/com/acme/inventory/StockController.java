package com.acme.inventory;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stock")
public class StockController {

    private final StockRepository stock;

    public StockController(StockRepository stock) {
        this.stock = stock;
    }

    @PostMapping("/reserve")
    public boolean reserve(@RequestParam String sku, @RequestParam int quantity) {
        return stock.reserve(sku, quantity);
    }
}
