package com.unla.accesscontrol.service;

import java.io.Serializable;

public interface IWebAuthService {
    record WebUser(Long id, String username) implements Serializable {}
    record SessionInfo(String username, boolean pinConfigured) {}

    WebUser authenticate(String username, String password);
    boolean isActive(WebUser user);
    SessionInfo session(WebUser user);
    void changePin(WebUser user, String password, String pinCard);
}
