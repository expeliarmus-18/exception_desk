package com.exceptiondesk.backend.controller;

import com.exceptiondesk.backend.auth.AuthService;
import com.exceptiondesk.backend.auth.dto.UserResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {
    private final AuthService auth;

    public AdminUserController(AuthService auth) { this.auth = auth; }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> list() { return auth.listUsers(); }
}
