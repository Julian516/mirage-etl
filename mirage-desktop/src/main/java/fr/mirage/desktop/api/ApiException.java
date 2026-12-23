package fr.mirage.desktop.api;

/**
 * Erreur de communication avec le backend MIRAGE (réseau, HTTP, JSON).
 */
public class ApiException extends Exception {

    public ApiException(String message) {
        super(message);
    }

    public ApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
