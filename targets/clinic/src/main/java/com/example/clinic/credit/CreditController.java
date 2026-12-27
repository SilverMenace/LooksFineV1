package com.example.clinic.credit;

import com.example.clinic.security.TokenService;
import com.example.clinic.web.ApiException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
public class CreditController {

    public record CreditResponse(BigDecimal balance) {
    }

    private final CreditAccountRepository accounts;

    public CreditController(CreditAccountRepository accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/api/credit")
    public CreditResponse credit(@AuthenticationPrincipal Jwt jwt) {
        CreditAccount account = accounts.findById(TokenService.userId(jwt))
                .orElseThrow(() -> ApiException.notFound("Credit account"));
        return new CreditResponse(account.getBalance());
    }
}
