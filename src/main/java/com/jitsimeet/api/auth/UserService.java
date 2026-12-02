package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.RegisterRequest;
import com.jitsimeet.api.auth.dto.UserProfileResponse;
import jakarta.validation.Valid;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class UserService {
    private final UserMapper mapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(AuthProperties.BCRYPT_WORK_FACTOR);

    public UserService(UserMapper mapper) { this.mapper = mapper; }

    @Transactional
    public UserProfileResponse register(@Valid RegisterRequest request) {
        if (request == null || request.account() == null || request.password() == null ||
            request.englishName() == null || request.chineseName() == null) {
            throw new IllegalArgumentException("Registration fields are invalid");
        }
        var account = request.account().trim();
        var englishName = request.englishName().trim();
        var chineseName = request.chineseName().trim();
        if (account.isEmpty() || account.length() > AuthProperties.ACCOUNT_MAX_LENGTH ||
            !account.matches(AuthProperties.ACCOUNT_PATTERN) || !isValidPassword(request.password()) || englishName.isEmpty() || chineseName.isEmpty() ||
            englishName.length() > AuthProperties.NAME_MAX_LENGTH || chineseName.length() > AuthProperties.NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("Registration fields are invalid");
        }
        var user = new UserAccount();
        user.setId(UUID.randomUUID()); user.setAccount(account); user.setNormalizedAccount(normalizeAccount(account));
        user.setPasswordHash(passwordEncoder.encode(request.password())); user.setEnglishName(englishName); user.setChineseName(chineseName);
        user.setStatus(UserStatus.PENDING); user.setRole(UserRole.USER);
        user.setMustChangePassword(false);
        mapper.insert(user);
        return toProfile(mapper.findByNormalizedAccount(user.getNormalizedAccount()).orElseThrow());
    }

    public Optional<UserAccount> findByNormalizedAccount(String account) { return mapper.findByNormalizedAccount(normalizeAccount(account)); }
    public Optional<UserAccount> findById(UUID id) { return mapper.findById(id); }

    @Transactional
    public UserAccount createAdminUser(String account, String englishName, String chineseName, String rawPassword) {
        if (account == null || englishName == null || chineseName == null || !isValidPassword(rawPassword))
            throw new IllegalArgumentException("User fields are invalid");
        account = account.trim(); englishName = englishName.trim(); chineseName = chineseName.trim();
        if (account.isEmpty() || account.length() > AuthProperties.ACCOUNT_MAX_LENGTH || !account.matches(AuthProperties.ACCOUNT_PATTERN) || englishName.isEmpty() || chineseName.isEmpty() || englishName.length() > AuthProperties.NAME_MAX_LENGTH || chineseName.length() > AuthProperties.NAME_MAX_LENGTH)
            throw new IllegalArgumentException("User fields are invalid");
        var user = new UserAccount(); user.setId(UUID.randomUUID()); user.setAccount(account); user.setNormalizedAccount(normalizeAccount(account));
        user.setPasswordHash(passwordEncoder.encode(rawPassword)); user.setEnglishName(englishName); user.setChineseName(chineseName);
        user.setRole(UserRole.USER); user.setStatus(UserStatus.APPROVED); user.setMustChangePassword(true);
        mapper.insert(user);
        return mapper.findById(user.getId()).orElse(user);
    }

    @Transactional
    public UserAccount createInitialAdmin(String account, String englishName, String chineseName, String rawPassword) {
        var user = createAdminUser(account, englishName, chineseName, rawPassword);
        mapper.promoteToAdmin(user.getId()); user.setRole(UserRole.ADMIN); return user;
    }

    public boolean matchesPassword(String rawPassword, String passwordHash) {
        return rawPassword != null && passwordHash != null && passwordEncoder.matches(rawPassword, passwordHash);
    }

    @Transactional
    public void setAdminPassword(UUID userId, String rawPassword) {
        if (!isValidPassword(rawPassword)) throw new IllegalArgumentException("Password must be 8-72 UTF-8 bytes");
        var hash = passwordEncoder.encode(rawPassword);
        if (mapper.updatePassword(userId, hash) != 1) throw new IllegalArgumentException("User not found");
    }

    private static boolean isValidPassword(String password) {
        if (password == null || password.length() < 8) return false;
        return password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= AuthProperties.PASSWORD_MAX_LENGTH;
    }

    public com.jitsimeet.api.auth.dto.UserProfileResponse profile(UserAccount user) { return toProfile(user); }

    public static String normalizeAccount(String account) { return account.trim().toLowerCase(Locale.ROOT); }

    private UserProfileResponse toProfile(UserAccount user) {
        return new UserProfileResponse(user.getId(), user.getAccount(), user.getEnglishName(), user.getChineseName(),
            user.getStatus(), user.getRole(), user.getCreatedAt());
    }
}
