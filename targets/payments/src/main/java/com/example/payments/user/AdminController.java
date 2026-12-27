package com.example.payments.user;

import com.example.payments.user.UserDtos.AdminUserView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserRepository users;

    public AdminController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/users")
    public List<AdminUserView> users() {
        return users.findAllByOrderByIdAsc().stream()
                .map(user -> new AdminUserView(user.getId(), user.getEmail(), user.getDisplayName(),
                        user.getRole(), user.getCreatedAt()))
                .toList();
    }
}
