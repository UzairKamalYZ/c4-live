package com.acme.order.domain;

// Deliberate drift for ArchLens: the domain depends on infrastructure.
import com.acme.order.infrastructure.InventoryClient;
import com.acme.order.infrastructure.OrderEventsPublisher;
import com.acme.order.infrastructure.OrderJpaRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class OrderService {

    private final OrderJpaRepository repository;
    private final InventoryClient inventory;
    private final OrderEventsPublisher events;

    public OrderService(OrderJpaRepository repository, InventoryClient inventory, OrderEventsPublisher events) {
        this.repository = repository;
        this.inventory = inventory;
        this.events = events;
    }

    public List<Order> findAll() { return repository.findAll(); }

    public Order get(long id) { return repository.findById(id).orElseThrow(); }

    public Order place(Order order) {
        if (!inventory.reserve(order.getSku(), order.getQuantity())) {
            throw new IllegalStateException("out of stock");
        }
        Order saved = repository.save(order);
        events.orderPlaced(saved);
        return saved;
    }

    public void cancel(long id) { repository.deleteById(id); }
}
