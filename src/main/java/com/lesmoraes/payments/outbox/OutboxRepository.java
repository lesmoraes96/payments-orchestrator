package com.lesmoraes.payments.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Locks a batch of unpublished events. SKIP LOCKED lets several instances of the service
     * publish in parallel without blocking or publishing the same row twice.
     */
    @Query(value = "select * from outbox_events where published_at is null "
            + "order by created_at limit :batchSize for update skip locked", nativeQuery = true)
    List<OutboxEvent> lockBatch(@Param("batchSize") int batchSize);

    long countByPublishedAtIsNull();
}
