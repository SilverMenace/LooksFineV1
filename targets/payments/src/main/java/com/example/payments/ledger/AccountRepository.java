package com.example.payments.ledger;

import com.example.payments.user.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @Query("select a from Account a where a.user.id = :userId")
    Optional<Account> findByUserId(Long userId);

    @Query("select a.id from Account a where a.user.id = :userId")
    Optional<Long> findIdByUserId(Long userId);

    @Query("select a.id from Account a where a.kind = com.example.payments.ledger.Account.Kind.SYSTEM and a.name = :name")
    Optional<Long> findSystemAccountId(String name);

    @Query("select a.user from Account a where a.id = :accountId")
    Optional<User> findOwner(Long accountId);

    @Query("""
            select new com.example.payments.ledger.AccountOwner(a.id, u.displayName, u.email)
            from Account a join a.user u
            where a.id in :accountIds
            """)
    List<AccountOwner> findOwners(Collection<Long> accountIds);

    /** Row-locks the accounts in id order, so two transactions never wait on each other in a cycle. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Account a where a.id in :ids order by a.id")
    List<Account> lockAll(Collection<Long> ids);
}
