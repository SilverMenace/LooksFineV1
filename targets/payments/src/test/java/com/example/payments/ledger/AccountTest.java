package com.example.payments.ledger;

import com.example.payments.user.Role;
import com.example.payments.user.User;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class AccountTest {

    @Test
    void newWalletStartsEmpty() {
        Account wallet = Account.forUser(new User("asha@example.test", "hash", "Asha", Role.USER));
        assertThat(wallet.getBalance()).isEqualByComparingTo("0.00");
        assertThat(wallet.getKind()).isEqualTo(Account.Kind.USER);
    }

    @Test
    void walletCanPayUpToItsBalance() {
        Account wallet = Account.forUser(new User("asha@example.test", "hash", "Asha", Role.USER));
        wallet.apply(new BigDecimal("25.00"));
        assertThat(wallet.canPay(new BigDecimal("25.00"))).isTrue();
        assertThat(wallet.canPay(new BigDecimal("25.01"))).isFalse();
    }
}
