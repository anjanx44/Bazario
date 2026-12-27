package com.bazario.orders.adapters.out.persistence;

import com.bazario.orders.domain.model.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface SpringDataOutboxEventRepository extends JpaRepository<OutboxEventJpaEntity, UUID> {

    List<OutboxEventJpaEntity> findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus status);
}
