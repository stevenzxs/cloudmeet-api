package com.jitsimeet.api.transcript;

import com.jitsimeet.api.auth.CurrentUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/open/desktop/meetings/{roomName}/transcripts")
public class TranscriptReadController {
    private final TranscriptReadService service;
    private final CurrentUser currentUser;
    public TranscriptReadController(TranscriptReadService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<List<TranscriptReadService.TranscriptSegment>> read(
            @PathVariable String roomName,
            @RequestHeader(value = "X-Host-Key", required = false) String hostKey,
            @RequestParam(required = false) Instant after,
            @RequestParam(defaultValue = "200") int limit) {
        currentUser.requireApproved();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.read(roomName, hostKey, after, limit));
    }
}
