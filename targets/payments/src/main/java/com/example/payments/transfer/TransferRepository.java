package com.example.payments.transfer;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransferRepository extends JpaRepository<Transfer, Long> {

    Optional<Transfer> findBySenderAccountIdAndIdempotencyKey(Long senderAccountId, String idempotencyKey);

    @Query("""
            select t from Transfer t
            where (t.senderAccountId = :accountId or t.recipientAccountId = :accountId)
              and lower(coalesce(t.note, '')) like :notePattern escape '\\'
              and t.createdAt >= :from and t.createdAt < :to
            order by t.createdAt desc, t.id desc
            """)
    List<Transfer> search(Long accountId, String notePattern, Instant from, Instant to, Limit limit);
}
