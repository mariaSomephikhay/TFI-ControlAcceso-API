package com.unla.accesscontrol.exceptions;

public class UserException extends Exception {
	private static final long serialVersionUID = -8712610664365126958L;
	private final Type tipo;
	
	public enum Type {
        USER_NOT_FOUND("El usuario no fue encontrado."),
        USER_ALREADY_EXISTS("El usuario ya existe."),
        INVALID_PASSWORD("La contraseña es incorrecta."),
        REUSED_SECRET("El PIN debe ser distinto de la contraseña web."),
        BLOCK_USER("El usuario está bloqueado.");
		
		private final String mensaje;
		
		Type(String mensaje) {
            this.mensaje = mensaje;
        }

        public String getMensaje() {
            return mensaje;
        }
    }
	
	
	public UserException(Type tipo) {
        this(tipo, null);
    }

    public UserException(Type tipo, Throwable cause) {
        super(tipo.getMensaje(), cause);
        this.tipo = tipo;
    }

    public Type getTipo() {
        return tipo;
    }
    
    public static UserException of(Type tipo) {
        return new UserException(tipo);
    }
	
}
