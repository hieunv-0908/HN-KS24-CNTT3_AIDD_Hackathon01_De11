package com.eventtix.repository;

import com.eventtix.model.TicketAdditionHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TicketAdditionHistoryRepository extends JpaRepository<TicketAdditionHistory, Long> {
  @Query("select h from TicketAdditionHistory h where h.order.id = :orderId order by h.id asc")
  List<TicketAdditionHistory> findByOrderIdOrderByIdAsc(@Param("orderId") Long orderId);
}
