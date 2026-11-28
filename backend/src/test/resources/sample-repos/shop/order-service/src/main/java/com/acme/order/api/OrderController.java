package com.acme.order.api;

import com.acme.order.domain.Order;
import com.acme.order.domain.OrderService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public List<Order> list() {
        return orders.findAll();
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable long id) {
        return orders.get(id);
    }

    @PostMapping
    public Order place(@RequestBody Order order) {
        return orders.place(order);
    }

    @RequestMapping(value = "/{id}/cancel", method = RequestMethod.PUT)
    public void cancel(@PathVariable long id) {
        orders.cancel(id);
    }
}
