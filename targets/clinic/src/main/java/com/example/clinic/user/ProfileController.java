package com.example.clinic.user;

import com.example.clinic.security.TokenService;
import com.example.clinic.user.UserDtos.ProfileResponse;
import com.example.clinic.web.ApiException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProfileController {

    private final UserRepository users;

    public ProfileController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/api/me")
    public ProfileResponse me(@AuthenticationPrincipal Jwt jwt) {
        User user = users.findById(TokenService.userId(jwt)).orElseThrow(() -> ApiException.notFound("User"));
        return ProfileResponse.of(user);
    }
}
