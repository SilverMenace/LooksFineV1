package com.example.clinic.user;

import com.example.clinic.user.UserDtos.AdminUserView;
import com.example.clinic.user.UserDtos.CreateDoctorRequest;
import com.example.clinic.user.UserDtos.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final UserRepository users;
    private final UserService userService;

    public AdminController(UserRepository users, UserService userService) {
        this.users = users;
        this.userService = userService;
    }

    @GetMapping("/users")
    public List<AdminUserView> users() {
        return users.findAllByOrderByIdAsc().stream().map(AdminUserView::of).toList();
    }

    @PostMapping("/doctors")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createDoctor(@Valid @RequestBody CreateDoctorRequest request) {
        return UserResponse.of(userService.createDoctor(request));
    }

    @PostMapping("/doctors/{id}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivateDoctor(@PathVariable Long id) {
        userService.deactivateDoctor(id);
    }
}
