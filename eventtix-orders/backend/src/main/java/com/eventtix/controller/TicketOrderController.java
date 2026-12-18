package com.eventtix.controller;

import com.eventtix.dto.CreateOrderRequest;
import com.eventtix.model.TicketOrder;
import com.eventtix.service.TicketOrderService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class TicketOrderController {
  private final TicketOrderService orderService;

  public TicketOrderController(TicketOrderService orderService) {
    this.orderService = orderService;
  }

  @GetMapping
  public Map<String, Object> listOrders(
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String ticketType,
      @RequestParam(required = false) String page,
      @RequestParam(required = false) String size) {
    return orderService.listOrders(status, ticketType, page, size);
  }

  @PostMapping
  public ResponseEntity<Map<String, TicketOrder>> createOrder(@RequestBody CreateOrderRequest request) {
    TicketOrder created = orderService.createOrder(request);
    return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("order", created));
  }

  @PostMapping("/{id}/cancel")
  public Map<String, TicketOrder> cancelOrder(@PathVariable String id) {
    return Map.of("order", orderService.cancelOrder(id));
  }

  @PostMapping("/{id}/add-tickets")
  public Map<String, Object> addTickets(
      @PathVariable String id,
      @RequestBody(required = false) JsonNode body) {
    return orderService.addTickets(id, body);
  }

  @GetMapping("/{id}/additions")
  public Map<String, Object> getOrderAdditions(@PathVariable String id) {
    return Map.of("history", orderService.getOrderAdditions(id));
  }

  @PostMapping("/{id}/pay")
  public Map<String, TicketOrder> payOrder(
      @PathVariable String id,
      @RequestBody(required = false) JsonNode body) {
    return Map.of("order", orderService.payOrder(id, body));
  }
}
