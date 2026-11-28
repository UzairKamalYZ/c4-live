package com.acme.order.infrastructure;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "inventory", url = "${inventory.url}")
public interface InventoryClient {

    @PostMapping("/api/stock/reserve")
    boolean reserve(@RequestParam String sku, @RequestParam int quantity);
}
