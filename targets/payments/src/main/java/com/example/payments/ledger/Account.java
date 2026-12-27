package com.example.payments.ledger;

import com.example.payments.user.User;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "accounts")
public class Account {

    public enum Kind { USER, SYSTEM }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @Enumerated(EnumType.STRING)
    private Kind kind;

    private String name;

    private BigDecimal balance;

    protected Account() {
    }

    public static Account forUser(User user) {
        Account account = new Account();
        account.user = user;
        account.kind = Kind.USER;
        account.balance = BigDecimal.ZERO.setScale(2);
        return account;
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public Long getUserId() {
        return user == null ? null : user.getId();
    }

    public Kind getKind() {
        return kind;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public boolean canPay(BigDecimal amount) {
        return kind == Kind.SYSTEM || balance.compareTo(amount) >= 0;
    }

    void apply(BigDecimal change) {
        balance = balance.add(change);
    }
}
