package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.UserProfileResponse;
import com.jitsimeet.api.exception.ApiErrorCode;
import com.jitsimeet.api.exception.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CurrentUser {
    public UserAccount requireApproved() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof UserProfileResponse profile)
                || profile.status() != UserStatus.APPROVED) {
            throw new ApiException(ApiErrorCode.MEETING_FORBIDDEN);
        }
        UserAccount account = new UserAccount();
        account.setId(profile.id());
        account.setAccount(profile.account());
        account.setEnglishName(profile.englishName());
        account.setChineseName(profile.chineseName());
        account.setRole(profile.role());
        account.setStatus(profile.status());
        return account;
    }

    public UUID id() { return requireApproved().getId(); }
}
