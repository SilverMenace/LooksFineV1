package com.example.clinic.slot;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SlotRepository extends JpaRepository<Slot, Long> {

    /** Row-locks one slot until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Slot s where s.id = :id")
    Optional<Slot> lockById(Long id);

    @Query("""
            select s from Slot s, User u
            where u.id = s.doctorId and u.active = true and s.startsAt > :now
            order by s.startsAt, s.id
            """)
    List<Slot> findOpen(Instant now, Limit limit);

    @Query("""
            select s from Slot s, User u
            where u.id = s.doctorId and u.active = true and s.startsAt > :now and s.doctorId = :doctorId
            order by s.startsAt, s.id
            """)
    List<Slot> findOpenByDoctor(Long doctorId, Instant now, Limit limit);
}
