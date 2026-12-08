package com.jitsimeet.api.admin;
import com.jitsimeet.api.admin.dto.*;
import com.jitsimeet.api.auth.dto.UserProfileResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/admin/users")
public class AdminUserController {
 private final AdminUserService service;
 public AdminUserController(AdminUserService service) { this.service=service; }
 @GetMapping public AdminUserPageResponse list(@RequestParam(required=false) String status,@RequestParam(required=false) String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { requireAdmin(); return service.list(status,q,page,size); }
 @PostMapping public AdminUserResponse create(@Valid @RequestBody AdminCreateUserRequest request) { return service.create(requireAdmin(),request); }
 @PostMapping("/{id}/approve") @ResponseStatus(HttpStatus.NO_CONTENT) public void approve(@PathVariable UUID id) { service.approve(requireAdmin(),id); }
 @PostMapping("/{id}/reject") @ResponseStatus(HttpStatus.NO_CONTENT) public void reject(@PathVariable UUID id) { service.reject(requireAdmin(),id); }
 @PostMapping("/{id}/disable") @ResponseStatus(HttpStatus.NO_CONTENT) public void disable(@PathVariable UUID id) { service.disable(requireAdmin(),id); }
  @PostMapping("/{id}/enable") @ResponseStatus(HttpStatus.NO_CONTENT) public void enable(@PathVariable UUID id) { service.enable(requireAdmin(),id); }
  @PostMapping("/{id}/reset-password") public AdminPasswordResponse resetPassword(@PathVariable UUID id) { return new AdminPasswordResponse(service.resetPassword(requireAdmin(),id)); }
  @PostMapping("/{id}/password") @ResponseStatus(HttpStatus.NO_CONTENT) public void setPassword(@PathVariable UUID id, @Valid @RequestBody AdminSetPasswordRequest request) {
   if (!request.hasValidPasswordLength()) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST,"Password must be 8-72 UTF-8 bytes");
   service.setPassword(requireAdmin(),id,request.password());
  }
 @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) public void delete(@PathVariable UUID id) { service.delete(requireAdmin(),id); }
  private UUID requireAdmin() {
  var auth=SecurityContextHolder.getContext().getAuthentication();
  if(auth==null || !(auth.getPrincipal() instanceof UserProfileResponse profile) || profile.role()!=com.jitsimeet.api.auth.UserRole.ADMIN) throw new AccessDeniedException("Administrator role required");
  return profile.id();
 }
}
