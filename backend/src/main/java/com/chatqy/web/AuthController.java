package com.chatqy.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chatqy.auth.AuthService;
import com.chatqy.auth.AuthSession;
import com.chatqy.auth.CurrentUser;
import com.chatqy.auth.UserView;
import com.chatqy.web.dto.ChangePasswordRequest;
import com.chatqy.web.dto.LoginRequest;
import com.chatqy.web.dto.RegisterRequest;

import jakarta.validation.Valid;

/** 注册、登录与当前账号。 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthSession register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request.username(), request.password());
    }

    @PostMapping("/login")
    public AuthSession login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request.username(), request.password());
    }

    @GetMapping("/me")
    public UserView me(@RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser) {
        return authService.getUserView(currentUser.id());
    }

    @PutMapping("/password")
    public Map<String, Object> changePassword(
            @RequestAttribute(CurrentUser.REQUEST_ATTRIBUTE) CurrentUser currentUser,
            @Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(currentUser.id(), request.oldPassword(), request.newPassword());
        return Map.of("updated", true);
    }
}