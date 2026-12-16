package com.unla.accesscontrol.config;

import java.util.List;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import com.unla.accesscontrol.service.IWebAuthService;

@Component
public class WebAuthenticationProvider implements AuthenticationProvider {
    private final IWebAuthService service;

    public WebAuthenticationProvider(IWebAuthService service) {
        this.service = service;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        var user = service.authenticate(authentication.getName(), (String) authentication.getCredentials());
        return UsernamePasswordAuthenticationToken.authenticated(
                user, null, List.of(new SimpleGrantedAuthority("ROLE_OPERATOR")));
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return UsernamePasswordAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
