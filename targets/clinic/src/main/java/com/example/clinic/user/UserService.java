package com.example.clinic.user;

import com.example.clinic.credit.CreditAccount;
import com.example.clinic.credit.CreditAccountRepository;
import com.example.clinic.user.UserDtos.CreateDoctorRequest;
import com.example.clinic.user.UserDtos.SignupRequest;
import com.example.clinic.web.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;
    private final DoctorRepository doctors;
    private final CreditAccountRepository creditAccounts;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository users, DoctorRepository doctors, CreditAccountRepository creditAccounts,
            PasswordEncoder passwordEncoder) {
        this.users = users;
        this.doctors = doctors;
        this.creditAccounts = creditAccounts;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User signup(SignupRequest request) {
        return create(request.email(), request.password(), request.displayName(), Role.PATIENT);
    }

    /** Creates a doctor's account together with their specialty. */
    @Transactional
    public User createDoctor(CreateDoctorRequest request) {
        User user = create(request.email(), request.password(), request.displayName(), Role.DOCTOR);
        doctors.save(new Doctor(user.getId(), request.specialty().trim()));
        return user;
    }

    @Transactional
    public User create(String email, String password, String displayName, Role role) {
        PasswordRules.requireFits(password);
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
        if (role == Role.PATIENT) {
            creditAccounts.save(CreditAccount.forPatient(user.getId()));
        }
        return user;
    }

    @Transactional
    public void deactivateDoctor(Long userId) {
        User doctor = users.lockById(userId)
                .filter(user -> user.getRole() == Role.DOCTOR)
                .orElseThrow(() -> ApiException.notFound("Doctor"));
        doctor.deactivate();
    }

    @Transactional(readOnly = true)
    public User authenticate(String email, String password) {
        return users.findByEmail(email.trim())
                .filter(user -> PasswordRules.fits(password))
                .filter(user -> passwordEncoder.matches(password, user.getPasswordHash()))
                .filter(User::isActive)
                .orElseThrow(() -> ApiException.unauthorized("Email or password is incorrect"));
    }
}
