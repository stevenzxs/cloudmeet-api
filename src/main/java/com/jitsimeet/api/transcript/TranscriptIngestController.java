package com.jitsimeet.api.transcript;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/transcripts/v1")
public class TranscriptIngestController {
    private final TranscriptIngestService service;

    public TranscriptIngestController(TranscriptIngestService service) { this.service = service; }

    @PostMapping
    public ResponseEntity<Void> ingest(@RequestHeader(value = "X-CloudMeet-Service-Token", required = false) String token,
                                       @Valid @RequestBody TranscriptIngestRequest request) {
        service.ingest(token, request);
        return ResponseEntity.accepted().build();
    }

    @ExceptionHandler(TranscriptIngestException.class)
    public ResponseEntity<Void> rejected(TranscriptIngestException exception) {
        return ResponseEntity.status(exception.status()).build();
    }
}
