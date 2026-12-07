package com.unla.accesscontrol;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.unla.accesscontrol.config.SecurityConfig;
import com.unla.accesscontrol.config.WebAuthenticationProvider;
import com.unla.accesscontrol.controller.OperatorController;
import com.unla.accesscontrol.controller.PersonController;
import com.unla.accesscontrol.controller.WebAuthController;
import com.unla.accesscontrol.service.IWebAuthService;
import com.unla.accesscontrol.service.IWebAuthService.SessionInfo;
import com.unla.accesscontrol.service.IWebAuthService.WebUser;
import com.unla.accesscontrol.service.OperatorService;
import com.unla.accesscontrol.service.PersonService;

@WebMvcTest({WebAuthController.class, OperatorController.class, PersonController.class})
@Import({SecurityConfig.class, WebAuthenticationProvider.class})
class WebSecurityTests {
    @Autowired MockMvc mvc;
    @MockitoBean IWebAuthService web;
    @MockitoBean OperatorService operators;
    @MockitoBean PersonService people;
    private final WebUser user = new WebUser(1L, "admin");

    @BeforeEach
    void configure() {
        when(web.authenticate("admin", "web secret")).thenReturn(user);
        when(web.isActive(user)).thenReturn(true);
        when(web.session(user)).thenReturn(new SessionInfo("admin", false));
    }

    private MockHttpSession signIn() throws Exception {
        return (MockHttpSession) mvc.perform(post("/auth/login").with(csrf())
                .param("username", "admin").param("password", "web secret"))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }

    @Test
    void rejectsAnonymousReadsAndWritesIncludingRegistration() throws Exception {
        mvc.perform(get("/people")).andExpect(status().isUnauthorized());
        mvc.perform(get("/patentes")).andExpect(status().isUnauthorized());
        mvc.perform(post("/users/new").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/auth/login").param("username", "admin").param("password", "web secret"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(people, operators);
    }

    @Test
    void firmwareIsIndependentOfWebSessions() throws Exception {
        MockHttpSession anonymous = new MockHttpSession();
        mvc.perform(post("/users/login").session(anonymous).contentType(MediaType.APPLICATION_JSON)
                .content("{\"cardUid\":\"A01\",\"pinCard\":\"0012\"}"))
                .andExpect(status().isOk());
        verify(operators).login("A01", "0012", false);
        mvc.perform(get("/auth/session").session(anonymous)).andExpect(status().isUnauthorized());
        verifyNoInteractions(web);
    }

    @Test
    void webSessionProtectsWritesAndCanBeRevoked() throws Exception {
        MockHttpSession session = signIn();
        mvc.perform(get("/auth/session").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("admin"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.pinCard").doesNotExist());
        mvc.perform(get("/people").session(session)).andExpect(status().isOk());
        mvc.perform(post("/auth/pin").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/auth/pin").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"web secret\",\"pinCard\":\"0012\"}"))
                .andExpect(status().isNoContent());
        verify(web).changePin(user, "web secret", "0012");
        when(web.isActive(user)).thenReturn(false);
        mvc.perform(get("/people").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void failedWebLoginAndLogoutLeaveNoAccess() throws Exception {
        when(web.authenticate("admin", "wrong")).thenThrow(new BadCredentialsException("invalid"));
        mvc.perform(post("/auth/login").with(csrf()).param("username", "admin").param("password", "wrong"))
                .andExpect(status().isUnauthorized());
        MockHttpSession session = signIn();
        mvc.perform(post("/auth/logout").session(session).with(csrf())).andExpect(status().isNoContent());
        org.junit.jupiter.api.Assertions.assertTrue(session.isInvalid());
    }
}
