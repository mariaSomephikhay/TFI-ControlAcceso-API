package com.unla.accesscontrol.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.unla.accesscontrol.service.IWebAuthService;
import com.unla.accesscontrol.service.IWebAuthService.SessionInfo;
import com.unla.accesscontrol.service.IWebAuthService.WebUser;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/auth")
public class WebAuthController {
    private final IWebAuthService service;

    public WebAuthController(IWebAuthService service) {
        this.service = service;
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken token) {
        return token;
    }

    @GetMapping("/session")
    public SessionInfo session(@AuthenticationPrincipal WebUser user) {
        return service.session(user);
    }

    @PostMapping("/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePin(@AuthenticationPrincipal WebUser user, @Valid @RequestBody ChangePin request) {
        service.changePin(user, request.password(), request.pinCard());
    }

    public record ChangePin(@NotBlank @Size(max = 255) String password,
            @NotBlank @Pattern(regexp = "[0-9]{1,12}") String pinCard) {}
}
