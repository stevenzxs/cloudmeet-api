package com.jitsimeet.api.transcript;

import org.springframework.http.HttpStatus;

public final class TranscriptIngestException extends RuntimeException {
    private final HttpStatus status;

    public TranscriptIngestException(HttpStatus status) {
        super("Transcript ingest rejected");
        this.status = status;
    }

    public HttpStatus status() { return status; }
}
