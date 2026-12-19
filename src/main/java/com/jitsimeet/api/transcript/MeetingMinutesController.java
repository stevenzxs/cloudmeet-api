package com.jitsimeet.api.transcript;

import com.jitsimeet.api.auth.CurrentUser;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/open/desktop/meetings/{roomName}/minutes")
public class MeetingMinutesController {
    private final MeetingMinutesService service;
    private final CurrentUser currentUser;

    public MeetingMinutesController(MeetingMinutesService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<MeetingMinutesService.MinutesState> read(
            @PathVariable String roomName,
            @RequestHeader(value = "X-Host-Key", required = false) String hostKey) {
        currentUser.requireApproved();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.read(roomName, hostKey));
    }

    @GetMapping("/download")
    public ResponseEntity<String> download(
            @PathVariable String roomName,
            @RequestHeader(value = "X-Host-Key", required = false) String hostKey) {
        var user = currentUser.requireApproved();
        var file = service.downloadMarkdown(roomName, hostKey, user);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + file.filename() + "\"")
                .contentType(new org.springframework.http.MediaType("text", "markdown", java.nio.charset.StandardCharsets.UTF_8))
                .body(file.markdown());
    }

    @PostMapping("/summary")
    public ResponseEntity<MeetingMinutesService.MinutesState> setSummaryEnabled(
            @PathVariable String roomName,
            @RequestHeader(value = "X-Host-Key", required = false) String hostKey,
            @RequestBody(required = false) MinutesSummaryRequest request) {
        if (request == null || request.enabled() == null) {
            return ResponseEntity.badRequest().build();
        }
        currentUser.requireApproved();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.setSummaryEnabled(roomName, hostKey, request.enabled()));
    }

    @PostMapping("/disclosure")
    public ResponseEntity<Void> recordParticipantDisclosure(
            @PathVariable String roomName,
            @RequestHeader(value = "X-Host-Key", required = false) String hostKey) {
        currentUser.requireApproved();
        service.recordParticipantDisclosure(roomName, hostKey);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
