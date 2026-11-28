package com.acme.inventory;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderEventsListener {

    @KafkaListener(topics = {"order-events", "order-cancellations"}, groupId = "inventory")
    public void onOrderEvent(String payload) {
        // update projections
    }
}
