package com.example.learnweave.content.processing;

public class SourceProcessingException extends RuntimeException {
    private final String code;

    public SourceProcessingException(String code) {
        super(code);
        this.code = code;
    }

    public String code() {
        return code;
    }
}