package com.laptopoptimizer.controller;

/**
 * Thrown when a destructive action is attempted while read-only demo mode is active.
 */
public class DemoModeException extends RuntimeException {
    public DemoModeException(String message) {
        super(message);
    }
}
