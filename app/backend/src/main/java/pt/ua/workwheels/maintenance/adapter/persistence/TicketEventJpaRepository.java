package pt.ua.workwheels.maintenance.adapter.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

/** Transactional on the interface for the same reason as {@link TicketJpaRepository}. */
@Transactional(readOnly = true)
public interface TicketEventJpaRepository extends JpaRepository<TicketEventEntity, UUID> {
    List<TicketEventEntity> findByTicketIdOrderByOccurredAtAscTicketVersionAsc(UUID ticketId);
}
