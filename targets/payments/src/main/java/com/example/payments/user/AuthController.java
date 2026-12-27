package com.example.payments.user;

import com.example.payments.security.TokenService;
import com.example.payments.user.UserDtos.LoginRequest;
import com.example.payments.user.UserDtos.ResetConfirmation;
import com.example.payments.user.UserDtos.ResetRequest;
import com.example.payments.user.UserDtos.SignupRequest;
import com.example.payments.user.UserDtos.TokenResponse;
import com.example.payments.user.UserDtos.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final TokenService tokenService;
    private final PasswordResetService passwordResetService;

    public AuthController(UserService userService, TokenService tokenService,
            PasswordResetService passwordResetService) {
        this.userService = userService;
        this.tokenService = tokenService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse signup(@Valid @RequestBody SignupRequest request) {
        return UserResponse.of(userService.signup(request));
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        User user = userService.authenticate(request.email(), request.password());
        return new TokenResponse(tokenService.issue(user));
    }

    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@Valid @RequestBody ResetRequest request) {
        passwordResetService.requestReset(request.email());
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmReset(@Valid @RequestBody ResetConfirmation request) {
        passwordResetService.resetPassword(request.token(), request.newPassword());
    }
}
