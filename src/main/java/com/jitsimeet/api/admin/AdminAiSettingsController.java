package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class AdminAiSettingsController {
    private final AiProviderSettingsService settings;
    public AdminAiSettingsController(AiProviderSettingsService settings) { this.settings = settings; }

    @GetMapping("/admin/system/ai-settings")
    public AdminAiSettingsView get() { AdminSystemController.requireAdmin(); return settings.getAdminView(); }
    @PutMapping("/admin/system/ai-settings/unified")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void putUnified(@RequestBody UnifiedAiSettingsUpdate request) { AdminSystemController.requireAdmin(); settings.saveUnifiedSettings(request); }
    @PutMapping("/admin/system/ai-settings/asr")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void putAsr(@RequestBody AsrSettingsUpdate request) { AdminSystemController.requireAdmin(); settings.saveAsrOverride(request); }
    @DeleteMapping("/admin/system/ai-settings/asr")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearAsr() { AdminSystemController.requireAdmin(); settings.clearAsrOverride(); }
    @PutMapping("/admin/system/ai-settings/minutes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void putMinutes(@RequestBody MinutesSettingsUpdate request) { AdminSystemController.requireAdmin(); settings.saveMinutesOverride(request); }
    @DeleteMapping("/admin/system/ai-settings/minutes")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearMinutes() { AdminSystemController.requireAdmin(); settings.clearMinutesOverride(); }
    @PutMapping("/admin/system/ai-settings/service-plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void putServicePlan(@RequestBody ServicePlanSettingsUpdate request) { AdminSystemController.requireAdmin(); settings.saveServicePlanOverride(request); }
    @DeleteMapping("/admin/system/ai-settings/service-plan")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clearServicePlan() { AdminSystemController.requireAdmin(); settings.clearServicePlanOverride(); }
    @GetMapping("/internal/jigasi/v1/asr-config")
    public InternalAsrConfig internalAsr() { return settings.getInternalAsrConfig(); }
}
