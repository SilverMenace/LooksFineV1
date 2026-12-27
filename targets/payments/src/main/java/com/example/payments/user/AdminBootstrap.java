package com.example.payments.user;

import com.example.payments.PaymentsProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Creates the first admin from configuration, once. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final PaymentsProperties properties;
    private final UserRepository users;
    private final UserService userService;

    public AdminBootstrap(PaymentsProperties properties, UserRepository users, UserService userService) {
        this.properties = properties;
        this.users = users;
        this.userService = userService;
    }

    @Override
    public void run(ApplicationArguments args) {
        PaymentsProperties.Admin admin = properties.admin();
        if (admin == null || !StringUtils.hasText(admin.email()) || !StringUtils.hasText(admin.password())) {
            return;
        }
        if (users.existsByEmail(admin.email())) {
            return;
        }
        userService.create(admin.email(), admin.password(), "Administrator", Role.ADMIN);
        log.info("Created admin account {}", admin.email());
    }
}
