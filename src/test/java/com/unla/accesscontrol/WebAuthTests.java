package com.unla.accesscontrol;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.unla.accesscontrol.config.SecurityConfig;
import com.unla.accesscontrol.entities.User;
import com.unla.accesscontrol.repository.OperatorRepository;
import com.unla.accesscontrol.service.IWebAuthService;
import com.unla.accesscontrol.service.impl.WebAuthServiceImpl;

class WebAuthTests {
    private final OperatorRepository users = mock(OperatorRepository.class);
    private final User user = new User();
    private final IWebAuthService auth = new WebAuthServiceImpl(users, new SecurityConfig().passwordEncoder());

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(user, "id", 12L);
        user.setUsername("admin");
        user.setCardUid("00A041");
        user.setPassword("web secret");
        when(users.findByUsername("admin")).thenReturn(Optional.of(user));
        when(users.findById(12L)).thenReturn(Optional.of(user));
    }

    @Test
    void migratesExistingWebPasswordOnlyOnSuccessAndSeparatesCardCredentials() {
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("admin", "wrong"));
        assertEquals("web secret", user.getPassword());
        var principal = auth.authenticate("admin", "web secret");
        assertFalse(auth.session(principal).pinConfigured());
        assertTrue(user.getPassword().startsWith("{pbkdf2}"));
        assertNull(user.getPinCard());
        assertThrows(ResponseStatusException.class, () -> auth.changePin(principal, "wrong", "0012"));
        assertNull(user.getPinCard());
        auth.changePin(principal, "web secret", "0012");
        assertNotEquals("0012", user.getPinCard());
        assertTrue(auth.session(principal).pinConfigured());
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("admin", "0012"));
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("00A041", "0012"));
        assertEquals(principal, auth.authenticate("admin", "web secret"));
        assertEquals(0, user.getFailedAttempts());
    }

    @Test
    void deniesInactiveAndUnknownUsers() {
        user.setActive(false);
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("admin", "web secret"));
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("other", "web secret"));
        assertThrows(BadCredentialsException.class, () -> auth.authenticate("admin", "   "));
    }
}
