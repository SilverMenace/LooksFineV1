package com.example.payments.user;

import com.example.payments.ledger.Account;
import com.example.payments.ledger.AccountRepository;
import com.example.payments.user.UserDtos.AccountType;
import com.example.payments.user.UserDtos.SignupRequest;
import com.example.payments.web.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;
    private final AccountRepository accounts;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository users, AccountRepository accounts, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.accounts = accounts;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User signup(SignupRequest request) {
        Role role = request.accountType() == AccountType.MERCHANT ? Role.MERCHANT : Role.USER;
        return create(request.email(), request.password(), request.displayName(), role);
    }

    @Transactional
    public User create(String email, String password, String displayName, Role role) {
        String normalizedEmail = email.trim();
        if (users.existsByEmail(normalizedEmail)) {
            throw ApiException.conflict("An account with this email already exists");
        }
        User user;
        try {
            user = users.save(new User(normalizedEmail, passwordEncoder.encode(password), displayName.trim(), role));
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("An account with this email already exists");
        }
        accounts.save(Account.forUser(user));
        return user;
    }

    @Transactional(readOnly = true)
    public User authenticate(String email, String password) {
        return users.findByEmail(email.trim())
                .filter(user -> passwordEncoder.matches(password, user.getPasswordHash()))
                .orElseThrow(() -> ApiException.unauthorized("Email or password is incorrect"));
    }
}
