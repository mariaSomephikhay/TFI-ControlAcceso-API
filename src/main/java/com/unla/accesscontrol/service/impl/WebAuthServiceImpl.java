package com.unla.accesscontrol.service.impl;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.unla.accesscontrol.entities.User;
import com.unla.accesscontrol.repository.OperatorRepository;
import com.unla.accesscontrol.service.IWebAuthService;

@Service
@Transactional(readOnly = true)
public class WebAuthServiceImpl implements IWebAuthService {
    private final OperatorRepository users;
    private final PasswordEncoder encoder;
    private final String dummyHash;

    public WebAuthServiceImpl(OperatorRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
        this.dummyHash = encoder.encode("unused");
    }

    @Override
    @Transactional
    public WebUser authenticate(String username, String password) {
        if (username == null || username.isBlank() || username.length() > 100
                || password == null || password.isBlank() || password.length() > 255) {
            throw invalidCredentials();
        }
        User user = users.findByUsername(username).orElse(null);
        if (user == null || !user.isActive()) {
            encoder.matches(password, dummyHash);
            throw invalidCredentials();
        }
        String stored = user.getPassword();
        if (stored.startsWith("{pbkdf2}")) {
            if (!encoder.matches(password, stored)) {
                throw invalidCredentials();
            }
        } else {
            // Existing users keep their web password. Never copy it to the card PIN.
            if (!MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8),
                    password.getBytes(StandardCharsets.UTF_8))) {
                encoder.matches(password, dummyHash);
                throw invalidCredentials();
            }
            user.setPassword(encoder.encode(password));
        }
        return new WebUser(user.getId(), user.getUsername());
    }

    @Override
    public boolean isActive(WebUser user) {
        return users.existsByIdAndUsernameAndActiveTrue(user.id(), user.username());
    }

    @Override
    public SessionInfo session(WebUser principal) {
        User user = current(principal);
        return new SessionInfo(user.getUsername(), user.getPinCard() != null);
    }

    @Override
    @Transactional
    public void changePin(WebUser principal, String password, String pinCard) {
        User user = current(principal);
        if (!encoder.matches(password, user.getPassword())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (password.equals(pinCard)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        user.setPinCard(encoder.encode(pinCard));
        user.setFailedAttempts(0);
    }

    private User current(WebUser principal) {
        return users.findById(principal.id())
                .filter(user -> user.isActive() && user.getUsername().equals(principal.username()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private static BadCredentialsException invalidCredentials() {
        return new BadCredentialsException("Usuario o contraseña incorrectos.");
    }
}
