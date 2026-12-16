package com.unla.accesscontrol.service;

import com.unla.accesscontrol.exceptions.UserException;

public interface OperatorService {
    void create(String username, String cardUid, String password, String pinCard) throws UserException;

    void login(String cardUid, String pinCard) throws UserException;
}
