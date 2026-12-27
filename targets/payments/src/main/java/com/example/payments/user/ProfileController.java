package com.example.payments.user;

import com.example.payments.ledger.Account;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.security.TokenService;
import com.example.payments.user.UserDtos.ProfileResponse;
import com.example.payments.user.UserDtos.WalletResponse;
import com.example.payments.web.ApiException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProfileController {

    private final UserRepository users;
    private final AccountRepository accounts;

    public ProfileController(UserRepository users, AccountRepository accounts) {
        this.users = users;
        this.accounts = accounts;
    }

    @GetMapping("/api/me")
    public ProfileResponse me(@AuthenticationPrincipal Jwt jwt) {
        User user = users.findById(TokenService.userId(jwt)).orElseThrow(() -> ApiException.notFound("User"));
        return ProfileResponse.of(user);
    }

    @GetMapping("/api/wallet")
    public WalletResponse wallet(@AuthenticationPrincipal Jwt jwt) {
        Account account = accounts.findByUserId(TokenService.userId(jwt))
                .orElseThrow(() -> ApiException.notFound("Account"));
        return new WalletResponse(account.getId(), account.getBalance());
    }
}
