package com.unla.accesscontrol.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.unla.accesscontrol.service.OperatorService;
import com.unla.accesscontrol.exceptions.UserException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/users")
public class OperatorController {
    private final OperatorService operators;

    public OperatorController(OperatorService operators) {
        this.operators = operators;
    }

    @PostMapping("/new")
    public ResponseEntity<String> newUser(@Valid @RequestBody CreateOperator request) {
        try {
            operators.create(request.username(), request.cardUid(), request.password(), request.pinCard());
            return ResponseEntity.status(HttpStatus.CREATED).body("Usuario creado exitosamente");
        } catch (UserException duplicate) {
            if (duplicate.getTipo() == UserException.Type.REUSED_SECRET) {
                return ResponseEntity.badRequest().body(duplicate.getMessage());
            }
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body("Error al crear el usuario, El usuario ya existe.");
        }
    }

    @PostMapping("/login")
    public ResponseEntity<String> login(@RequestBody OperatorLogin request) {
        String uid = request.cardUid() == null ? request.id() : request.cardUid();
        boolean legacyRequest = request.cardUid() == null;
        String pin = request.suppliedPin();
        if (uid == null || uid.isBlank() || uid.length() > (legacyRequest ? 255 : 64)
                || (request.id() != null && !request.id().equals(uid))
                || pin == null || !pin.matches("[0-9]{1,12}")) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Error al iniciar sesion, Credenciales inválidas.");
        }

        try {
            operators.login(uid, pin, legacyRequest);
            return ResponseEntity.ok("Usuario logeado correctamente");
        } catch (UserException rejected) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("Error al iniciar sesion, " + rejected.getMessage());
        }
    }

    public record CreateOperator(
            @NotBlank @Size(max = 100) String username,
            @NotBlank @Size(max = 64) String cardUid,
            @NotBlank @Size(max = 255) String password,
            @Pattern(regexp = "[0-9]{1,12}") String pinCard) {
    }

    public record OperatorLogin(String cardUid, JsonNode pinCard, String id, JsonNode password) {
        String suppliedPin() {
            if (pinCard != null) {
                return password == null && pinCard.isTextual() ? pinCard.textValue() : null;
            }
            // Older firmware uses "password" for the PIN, sometimes as a JSON integer.
            return password != null && (password.isTextual() || password.isIntegralNumber())
                    ? password.asText() : null;
        }
    }
}
