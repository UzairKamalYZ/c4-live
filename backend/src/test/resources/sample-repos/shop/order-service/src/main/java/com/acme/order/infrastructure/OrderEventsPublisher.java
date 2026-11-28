package com.acme.order.infrastructure;

import com.acme.order.domain.Order;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class OrderEventsPublisher {

    private static final String TOPIC = "order-events";

    private final KafkaTemplate<String, Order> kafka;

    public OrderEventsPublisher(KafkaTemplate<String, Order> kafka) {
        this.kafka = kafka;
    }

    public void orderPlaced(Order order) {
        kafka.send(TOPIC, String.valueOf(order.getId()), order);
    }
}
