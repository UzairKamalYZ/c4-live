package com.acme.order.infrastructure;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class ShippingGateway {

    private final RestClient http = RestClient.builder().baseUrl("https://api.shipping.example.com/v2").build();

    public void ship(long orderId) {
        http.post().uri("/shipments/{id}", orderId).retrieve().toBodilessEntity();
    }
}
