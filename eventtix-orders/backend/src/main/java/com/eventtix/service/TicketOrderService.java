package com.eventtix.service;

import com.eventtix.dto.CreateOrderRequest;
import com.eventtix.exception.ApiException;
import com.eventtix.model.Event;
import com.eventtix.model.OrderStatus;
import com.eventtix.model.TicketAdditionHistory;
import com.eventtix.model.TicketOrder;
import com.eventtix.model.TicketType;
import com.eventtix.repository.EventRepository;
import com.eventtix.repository.TicketAdditionHistoryRepository;
import com.eventtix.repository.TicketOrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TicketOrderService {
  public static final int MAX_TICKETS_PER_ORDER = 6;
  public static final int DEFAULT_PAGE_SIZE = 10;
  public static final int MAX_PAGE_SIZE = 50;
  public static final int MIN_DAYS_BEFORE_CANCEL = 3;
  public static final int MAX_ADDED_TICKETS = 6;
  public static final int MAX_ADD_COUNT = 2;
  public static final int FULL_PRICE_ADDED_TICKETS = 2;
  public static final String DISCOUNT_CODE_TIX10 = "TIX10";
  public static final int MAX_DISCOUNT_AMOUNT = 150_000;
  private static final DateTimeFormatter STRICT_DATE_FORMAT =
      DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);
  private static final List<OrderStatus> HOLDING_STATUSES = List.of(OrderStatus.PENDING, OrderStatus.PAID);

  private final TicketOrderRepository orderRepository;
  private final EventRepository eventRepository;
  private final TicketAdditionHistoryRepository additionHistoryRepository;
  private final String configuredToday;

  public TicketOrderService(
      TicketOrderRepository orderRepository,
      EventRepository eventRepository,
      TicketAdditionHistoryRepository additionHistoryRepository,
      @Value("${eventtix.today:2026-12-19}") String configuredToday) {
    this.orderRepository = orderRepository;
    this.eventRepository = eventRepository;
    this.additionHistoryRepository = additionHistoryRepository;
    this.configuredToday = configuredToday;
  }

  public LocalDate getToday() {
    return LocalDate.parse(configuredToday);
  }

  private int parseStrictIntParam(String rawValue, String fieldName, int defaultValue, int minValue, int maxValue) {
    if (rawValue == null) {
      return defaultValue;
    }
    if (!rawValue.matches("^\\d+$")) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be a whole number");
    }
    int value;
    try {
      value = Integer.parseInt(rawValue);
    } catch (NumberFormatException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " is out of range");
    }
    if (value < minValue || value > maxValue) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be between " + minValue + " and " + maxValue);
    }
    return value;
  }

  private Long parseOrderId(String rawId) {
    if (rawId == null || !rawId.matches("^\\d+$")) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "Order id must be a positive integer");
    }
    try {
      long id = Long.parseLong(rawId);
      if (id <= 0) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Order id must be a positive integer");
      }
      return id;
    } catch (NumberFormatException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "Order id must be a positive integer");
    }
  }

  private TicketOrder findOrder(Long orderId) {
    return orderRepository.findById(orderId)
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
  }

  private TicketType parseTicketType(String rawTicketType) {
    try {
      return TicketType.valueOf(rawTicketType);
    } catch (IllegalArgumentException | NullPointerException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "ticketType must be STANDARD or VIP");
    }
  }

  public List<Event> listEvents() {
    return eventRepository.findAllByOrderByIdAsc();
  }

  public Map<String, Object> listOrders(String statusFilter, String ticketTypeFilter, String rawPage, String rawSize) {
    OrderStatus status = null;
    if (statusFilter != null && !statusFilter.isEmpty()) {
      try {
        status = OrderStatus.valueOf(statusFilter);
      } catch (IllegalArgumentException ex) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid status filter");
      }
    }
    TicketType ticketType = null;
    if (ticketTypeFilter != null && !ticketTypeFilter.isEmpty()) {
      ticketType = parseTicketType(ticketTypeFilter);
    }
    int page = parseStrictIntParam(rawPage, "page", 1, 1, Integer.MAX_VALUE);
    int size = parseStrictIntParam(rawSize, "size", DEFAULT_PAGE_SIZE, 1, MAX_PAGE_SIZE);

    List<TicketOrder> orders = orderRepository.findAllByOrderByIdAsc();
    if (status != null) {
      final OrderStatus targetStatus = status;
      orders = orders.stream().filter(o -> o.getStatus() == targetStatus).toList();
    }
    if (ticketType != null) {
      final TicketType targetType = ticketType;
      orders = orders.stream().filter(o -> o.getTicketType() == targetType).toList();
    }

    int totalItems = orders.size();
    int totalPages = totalItems == 0 ? 0 : (totalItems + size - 1) / size;
    long fromIndex = (long) (page - 1) * size;
    List<TicketOrder> pageItems = fromIndex >= totalItems
        ? List.of()
        : orders.subList((int) fromIndex, (int) Math.min(fromIndex + size, totalItems));

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("orders", pageItems);
    result.put("page", page);
    result.put("size", size);
    result.put("totalItems", totalItems);
    result.put("totalPages", totalPages);
    return result;
  }

  /** Tickets held by PENDING and PAID orders of one event and one ticket type. */
  private int countHeldTickets(Long eventId, TicketType ticketType) {
    return orderRepository.findByEventIdAndTicketTypeAndStatusIn(eventId, ticketType, HOLDING_STATUSES).stream()
        .mapToInt(TicketOrder::getQuantity)
        .sum();
  }

  public TicketOrder createOrder(CreateOrderRequest request) {
    if (request == null || request.getCustomerName() == null || request.getCustomerName().isBlank()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "customerName is required");
    }
    if (request.getEventId() == null) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "eventId is required");
    }
    TicketType ticketType = parseTicketType(request.getTicketType());
    Integer quantity = request.getQuantity();
    if (quantity == null || quantity < 1 || quantity > MAX_TICKETS_PER_ORDER) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "quantity must be a whole number from 1 to 6");
    }
    Event event = eventRepository.findById(request.getEventId())
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Event not found"));
    if (event.getEventDate().isBefore(getToday())) {
      throw new ApiException(HttpStatus.CONFLICT, "The event is already over");
    }
    if (countHeldTickets(event.getId(), ticketType) + quantity > event.capacityFor(ticketType)) {
      throw new ApiException(HttpStatus.CONFLICT, "Not enough " + ticketType + " seats left for this event");
    }

    TicketOrder order = new TicketOrder();
    order.setEvent(event);
    order.setCustomerName(request.getCustomerName().trim());
    order.setTicketType(ticketType);
    order.setQuantity(quantity);
    order.setTicketAmount(quantity * event.priceFor(ticketType));
    order.setStatus(OrderStatus.PENDING);
    return orderRepository.save(order);
  }

  @Transactional
  public TicketOrder cancelOrder(String rawOrderId) {
    Long orderId = parseOrderId(rawOrderId);
    TicketOrder order = findOrder(orderId);
    if (order.getStatus() == OrderStatus.CANCELLED) {
      throw new ApiException(HttpStatus.CONFLICT, "Order is already cancelled");
    }
    if (order.getStatus() == OrderStatus.PAID && !order.getEvent().isRescheduled()) {
      throw new ApiException(HttpStatus.CONFLICT, "Paid orders cannot be cancelled unless the event is rescheduled");
    }
    long daysBeforeEvent = ChronoUnit.DAYS.between(getToday(), order.getEvent().getEventDate());
    if (daysBeforeEvent < MIN_DAYS_BEFORE_CANCEL) {
      throw new ApiException(HttpStatus.CONFLICT, "Orders can only be cancelled at least 3 days before the event");
    }
    if (order.getStatus() == OrderStatus.PAID && order.getEvent().isRescheduled()) {
      order.setRefundAmount(order.getFinalAmount());
    }
    order.setStatus(OrderStatus.CANCELLED);
    return orderRepository.save(order);
  }

  public List<TicketAdditionHistory> getOrderAdditions(String rawOrderId) {
    Long orderId = parseOrderId(rawOrderId);
    findOrder(orderId);
    return additionHistoryRepository.findByOrderIdOrderByIdAsc(orderId);
  }

  @Transactional
  public Map<String, Object> addTickets(String rawOrderId, JsonNode body) {
    Long orderId = parseOrderId(rawOrderId);
    TicketOrder order = findOrder(orderId);

    if (body == null || !body.isObject() || !body.has("addedTickets")) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets is required");
    }
    JsonNode addedNode = body.get("addedTickets");
    if (addedNode == null || !addedNode.isIntegralNumber() || !addedNode.canConvertToInt()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets must be a whole number from 1 to 6");
    }
    int addedTickets = addedNode.asInt();
    if (addedTickets < 1 || addedTickets > MAX_ADDED_TICKETS) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "addedTickets must be a whole number from 1 to 6");
    }

    if (order.getStatus() != OrderStatus.PENDING) {
      throw new ApiException(HttpStatus.CONFLICT, "Only PENDING orders can add tickets");
    }
    Event event = eventRepository.findByIdForUpdate(order.getEvent().getId())
        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Event not found"));
    LocalDate today = getToday();
    if (!event.getEventDate().isAfter(today)) {
      throw new ApiException(HttpStatus.CONFLICT, "The event takes place today or is already over");
    }
    if (order.getAddCount() >= MAX_ADD_COUNT) {
      throw new ApiException(HttpStatus.CONFLICT, "Tickets can be added at most 2 times");
    }
    int heldSeats = countHeldTickets(event.getId(), order.getTicketType());
    if (heldSeats + addedTickets > event.capacityFor(order.getTicketType())) {
      throw new ApiException(HttpStatus.CONFLICT, "Not enough " + order.getTicketType() + " seats left for this event");
    }

    int unitPrice = event.priceFor(order.getTicketType());
    int fullPriceCount = Math.min(addedTickets, FULL_PRICE_ADDED_TICKETS);
    int discountedCount = Math.max(0, addedTickets - FULL_PRICE_ADDED_TICKETS);
    int discountedUnitPrice = BigDecimal.valueOf(unitPrice)
        .multiply(BigDecimal.valueOf(85))
        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
        .intValueExact();
    int fee = fullPriceCount * unitPrice + discountedCount * discountedUnitPrice;

    int previousQuantity = order.getQuantity();
    int newQuantity = previousQuantity + addedTickets;
    order.setQuantity(newQuantity);
    order.setAddCount(order.getAddCount() + 1);
    order.setAddedFee(order.getAddedFee() + fee);
    TicketOrder savedOrder = orderRepository.save(order);

    TicketAdditionHistory entry = new TicketAdditionHistory();
    entry.setOrder(savedOrder);
    entry.setPreviousQuantity(previousQuantity);
    entry.setNewQuantity(newQuantity);
    entry.setAddedTickets(addedTickets);
    entry.setFee(fee);
    entry.setAddedDate(today);
    additionHistoryRepository.save(entry);

    List<TicketAdditionHistory> history = additionHistoryRepository.findByOrderIdOrderByIdAsc(orderId);
    return Map.of("order", savedOrder, "fee", fee, "history", history);
  }

  @Transactional
  public TicketOrder payOrder(String rawOrderId, JsonNode body) {
    Long orderId = parseOrderId(rawOrderId);
    TicketOrder order = findOrder(orderId);
    if (order.getStatus() != OrderStatus.PENDING) {
      throw new ApiException(HttpStatus.CONFLICT, "Only PENDING orders can be paid");
    }
    LocalDate today = getToday();
    if (order.getEvent().getEventDate().isBefore(today)) {
      throw new ApiException(HttpStatus.CONFLICT, "Cannot pay for an event that is already over");
    }

    String savedCode = null;
    if (body != null && !body.isNull()) {
      if (!body.isObject()) {
        throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid request body");
      }
      if (body.has("discountCode") && !body.get("discountCode").isNull()) {
        JsonNode codeNode = body.get("discountCode");
        if (!codeNode.isTextual()) {
          throw new ApiException(HttpStatus.BAD_REQUEST, "discountCode must be a string");
        }
        String rawCode = codeNode.asText();
        if (!rawCode.isBlank()) {
          if (!DISCOUNT_CODE_TIX10.equals(rawCode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid discount code");
          }
          if (order.getQuantity() < 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TIX10 requires at least 2 tickets");
          }
          savedCode = DISCOUNT_CODE_TIX10;
        }
      }
    }

    int subtotal = order.getTicketAmount() + order.getAddedFee();
    int discount = 0;
    if (savedCode != null) {
      int rawDiscount = BigDecimal.valueOf(subtotal)
          .multiply(BigDecimal.valueOf(10))
          .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
          .intValueExact();
      discount = Math.min(rawDiscount, MAX_DISCOUNT_AMOUNT);
    }
    int finalAmount = subtotal - discount;

    order.setDiscountCode(savedCode);
    order.setDiscount(discount);
    order.setFinalAmount(finalAmount);
    order.setStatus(OrderStatus.PAID);
    order.setPaidDate(today);
    return orderRepository.save(order);
  }

  private LocalDate parseStrictDate(String rawDate, String fieldName) {
    if (rawDate == null || rawDate.isBlank()) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " date is required (YYYY-MM-DD)");
    }
    try {
      return LocalDate.parse(rawDate, STRICT_DATE_FORMAT);
    } catch (DateTimeParseException ex) {
      throw new ApiException(HttpStatus.BAD_REQUEST, fieldName + " must be a valid YYYY-MM-DD date");
    }
  }

  public Map<String, Object> getSalesReport(String rawFrom, String rawTo) {
    LocalDate from = parseStrictDate(rawFrom, "from");
    LocalDate to = parseStrictDate(rawTo, "to");
    if (from.isAfter(to)) {
      throw new ApiException(HttpStatus.BAD_REQUEST, "from date must not be after to date");
    }

    List<TicketOrder> paidOrders = orderRepository.findByStatusAndPaidDateBetween(OrderStatus.PAID, from, to);
    int paidOrderCount = paidOrders.size();
    int discountedOrderCount = (int) paidOrders.stream().filter(o -> o.getDiscount() > 0).count();
    int discountRatePercent = paidOrderCount == 0
        ? 0
        : BigDecimal.valueOf(discountedOrderCount)
            .multiply(BigDecimal.valueOf(100))
            .divide(BigDecimal.valueOf(paidOrderCount), 0, RoundingMode.HALF_UP)
            .intValueExact();
    long totalRevenue = paidOrders.stream().mapToLong(TicketOrder::getFinalAmount).sum();

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("from", from.toString());
    result.put("to", to.toString());
    result.put("paidOrderCount", paidOrderCount);
    result.put("discountedOrderCount", discountedOrderCount);
    result.put("discountRatePercent", discountRatePercent);
    result.put("totalRevenue", totalRevenue);
    return result;
  }
}
