package com.example.clinic.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {

    @Query("""
            select new com.example.clinic.user.DoctorSummary(d.userId, u.displayName, d.specialty)
            from Doctor d, User u
            where u.id = d.userId and u.active = true
            order by u.displayName, d.userId
            """)
    List<DoctorSummary> findActive();
}
