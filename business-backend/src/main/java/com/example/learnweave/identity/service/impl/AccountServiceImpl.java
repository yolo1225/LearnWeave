package com.example.learnweave.identity.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.example.learnweave.common.BusinessException;
import com.example.learnweave.identity.dto.AdminUserPage;
import com.example.learnweave.identity.dto.AdminUserSummary;
import com.example.learnweave.identity.dto.IdentityResponse;
import com.example.learnweave.identity.dto.RegisterRequest;
import com.example.learnweave.identity.entity.IdentityUser;
import com.example.learnweave.identity.mapper.AdminUserRow;
import com.example.learnweave.identity.mapper.IdentitySecurityEventMapper;
import com.example.learnweave.identity.mapper.IdentityUserMapper;
import com.example.learnweave.identity.mapper.LearnerLinkMapper;
import com.example.learnweave.identity.service.AccountService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AccountServiceImpl implements AccountService {
    private static final int MAX_ADMIN_PAGE_SIZE = 100;
    private static final List<String> TERMINAL_STATES = List.of("closing", "closed");

    private final IdentityUserMapper identityUserMapper;
    private final LearnerLinkMapper learnerLinkMapper;
    private final IdentitySecurityEventMapper securityEvents;
    private final PasswordEncoder passwordEncoder;

    public AccountServiceImpl(IdentityUserMapper identityUserMapper,
                              LearnerLinkMapper learnerLinkMapper,
                              IdentitySecurityEventMapper securityEvents,
                              PasswordEncoder passwordEncoder) {
        this.identityUserMapper = identityUserMapper;
        this.learnerLinkMapper = learnerLinkMapper;
        this.securityEvents = securityEvents;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public IdentityResponse register(RegisterRequest request) {
        if (request == null) throw invalid("注册信息不能为空");
        String username = request.username() == null ? null : request.username().strip().toLowerCase(Locale.ROOT);
        String displayName = request.displayName() == null ? null : request.displayName().strip();
        String password = request.password();
        validateUsername(username);
        validateDisplayName(displayName);
        validatePassword(password);

        boolean exists = identityUserMapper.selectCount(
                Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername, username)) > 0;
        if (exists) throw usernameTaken();

        LocalDateTime now = now();
        IdentityUser user = new IdentityUser();
        user.setPublicId("user_" + UUID.randomUUID().toString().replace("-", ""));
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setDisplayName(displayName);
        user.setRole("user");
        user.setStatus("active");
        user.setAuthVersion(0L);
        user.setVersion(0L);
        user.setPasswordChangedAt(now);
        user.setCreatedAt(now);
        user.setUpdatedAt(now);

        try {
            identityUserMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            boolean usernameExists = identityUserMapper.selectCount(
                    Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getUsername, username)) > 0;
            if (usernameExists) throw usernameTaken();
            throw exception;
        }

        String learnerId = "learner_" + UUID.randomUUID().toString().replace("-", "");
        if (learnerLinkMapper.insert(user.getId(), learnerId) != 1) {
            throw new IllegalStateException("LEARNER_LINK_CREATE_FAILED");
        }
        return toIdentity(user, learnerId);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserPage listUsers(String actorId, String status, String after, int limit) {
        requireActiveAdmin(actorId);
        if (status != null && !List.of("active", "disabled", "closing", "closed").contains(status)) {
            throw invalid("状态筛选无效");
        }
        if (after != null && (after.isBlank() || after.length() > 64
                || after.codePoints().anyMatch(Character::isISOControl))) {
            throw invalid("分页游标无效");
        }
        if (limit < 1 || limit > MAX_ADMIN_PAGE_SIZE) throw invalid("分页大小须为1～100");

        List<AdminUserRow> rows = identityUserMapper.listAdminUsers(status, after, limit + 1);
        boolean hasNext = rows.size() > limit;
        List<AdminUserRow> pageRows = hasNext ? rows.subList(0, limit) : rows;
        String nextCursor = hasNext ? pageRows.getLast().userId() : null;
        return new AdminUserPage(pageRows.stream().map(AccountServiceImpl::toSummary).toList(), nextCursor);
    }

    @Override
    @Transactional
    public void changePassword(String userId, String currentPassword, String newPassword, String requestId) {
        validatePassword(currentPassword);
        validatePassword(newPassword);
        IdentityUser user = lockSingleUser(userId);
        if (!"active".equals(user.getStatus())) throw unauthorized();
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "当前密码错误");
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.CONFLICT, "PASSWORD_UNCHANGED", "新密码不能与当前密码相同");
        }

        LocalDateTime now = now();
        if (identityUserMapper.changePassword(user.getId(), user.getVersion(),
                passwordEncoder.encode(newPassword), now) != 1) throw versionConflict();
        recordEvent(userId, userId, "password_changed", requestId, now);
    }

    @Override
    @Transactional
    public AdminUserSummary changeStatus(String actorId, String targetId, String status,
                                         long expectedVersion, String adminPassword, String requestId) {
        if (!"active".equals(status) && !"disabled".equals(status)) throw invalid("账号状态无效");
        LockedUsers locked = lockAdminAction(actorId, targetId, adminPassword);
        IdentityUser target = locked.target();
        ensureManageable(target);
        requireVersion(target, expectedVersion);
        if (status.equals(target.getStatus())) return toSummary(target);
        if (actorId.equals(targetId) && "disabled".equals(status)) {
            throw accountStateConflict("管理员不能停用自己的账号");
        }
        if ("admin".equals(target.getRole()) && "active".equals(target.getStatus())
                && "disabled".equals(status)) requireAnotherActiveAdmin();

        LocalDateTime now = now();
        if (identityUserMapper.changeStatus(target.getId(), expectedVersion, status, now) != 1) {
            throw versionConflict();
        }
        target.setStatus(status);
        target.setVersion(target.getVersion() + 1);
        target.setAuthVersion(target.getAuthVersion() + 1);
        recordEvent(actorId, targetId, "status_changed", requestId, now);
        return toSummary(target);
    }

    @Override
    @Transactional
    public AdminUserSummary changeRole(String actorId, String targetId, String role,
                                      long expectedVersion, String adminPassword, String requestId) {
        if (!"user".equals(role) && !"admin".equals(role)) throw invalid("账号角色无效");
        LockedUsers locked = lockAdminAction(actorId, targetId, adminPassword);
        IdentityUser target = locked.target();
        ensureManageable(target);
        requireVersion(target, expectedVersion);
        if (role.equals(target.getRole())) return toSummary(target);
        if (actorId.equals(targetId) && "user".equals(role)) {
            throw accountStateConflict("管理员不能降级自己的账号");
        }
        if ("admin".equals(target.getRole()) && "active".equals(target.getStatus())
                && "user".equals(role)) requireAnotherActiveAdmin();

        LocalDateTime now = now();
        if (identityUserMapper.changeRole(target.getId(), expectedVersion, role, now) != 1) {
            throw versionConflict();
        }
        target.setRole(role);
        target.setVersion(target.getVersion() + 1);
        target.setAuthVersion(target.getAuthVersion() + 1);
        recordEvent(actorId, targetId, "role_changed", requestId, now);
        return toSummary(target);
    }

    @Override
    @Transactional
    public void resetPassword(String actorId, String targetId, String password,
                              String adminPassword, String requestId) {
        validatePassword(password);
        LockedUsers locked = lockAdminAction(actorId, targetId, adminPassword);
        IdentityUser target = locked.target();
        ensureManageable(target);
        if (actorId.equals(targetId)) throw accountStateConflict("本人请使用改密接口");

        LocalDateTime now = now();
        if (identityUserMapper.resetPassword(target.getId(), target.getVersion(),
                passwordEncoder.encode(password), now) != 1) throw versionConflict();
        recordEvent(actorId, targetId, "password_reset", requestId, now);
    }

    @Override
    @Transactional
    public void revokeSessions(String actorId, String targetId, String adminPassword, String requestId) {
        LockedUsers locked = lockAdminAction(actorId, targetId, adminPassword);
        IdentityUser target = locked.target();
        if ("closed".equals(target.getStatus())) throw accountStateConflict("已关闭账号没有可撤销的会话");
        LocalDateTime now = now();
        if (identityUserMapper.revokeSessions(target.getId(), now) != 1) throw versionConflict();
        recordEvent(actorId, targetId, "sessions_revoked", requestId, now);
    }

    private LockedUsers lockAdminAction(String actorId, String targetId, String adminPassword) {
        validatePassword(adminPassword);
        if (identityUserMapper.lockAdminGuard() == null) {
            throw new IllegalStateException("IDENTITY_ADMIN_GUARD_MISSING");
        }
        List<IdentityUser> users = identityUserMapper.lockUsers(actorId, targetId);
        IdentityUser actor = users.stream().filter(user -> actorId.equals(user.getPublicId())).findFirst()
                .orElseThrow(this::unauthorized);
        if (!"active".equals(actor.getStatus())) throw unauthorized();
        if (!"admin".equals(actor.getRole())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权进行此操作");
        }
        if (!passwordEncoder.matches(adminPassword, actor.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "ADMIN_REAUTH_REQUIRED", "请重新验证管理员密码");
        }
        IdentityUser target = users.stream().filter(user -> targetId.equals(user.getPublicId())).findFirst()
                .orElseThrow(this::accountNotFound);
        return new LockedUsers(actor, target);
    }

    private void requireActiveAdmin(String actorId) {
        IdentityUser actor = identityUserMapper.selectOne(
                Wrappers.<IdentityUser>lambdaQuery().eq(IdentityUser::getPublicId, actorId));
        if (actor == null || !"active".equals(actor.getStatus())) throw unauthorized();
        if (!"admin".equals(actor.getRole())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权进行此操作");
        }
    }

    private IdentityUser lockSingleUser(String userId) {
        return identityUserMapper.lockUsers(userId, userId).stream().findFirst()
                .orElseThrow(this::unauthorized);
    }

    private void requireAnotherActiveAdmin() {
        if (identityUserMapper.countActiveAdmins() <= 1) {
            throw new BusinessException(HttpStatus.CONFLICT, "LAST_ADMIN", "不能停用或降级最后一个有效管理员");
        }
    }

    private void ensureManageable(IdentityUser target) {
        if (TERMINAL_STATES.contains(target.getStatus())) {
            throw accountStateConflict("该账号正在关闭或已经关闭");
        }
    }

    private void requireVersion(IdentityUser user, long expectedVersion) {
        if (expectedVersion != user.getVersion()) throw versionConflict();
    }

    private void recordEvent(String actorId, String targetId, String action,
                             String requestId, LocalDateTime createdAt) {
        String safeRequestId = requestId == null || requestId.isBlank() ? "unknown" : requestId;
        if (securityEvents.insert(UUID.randomUUID().toString(), actorId, targetId, action,
                safeRequestId, createdAt) != 1) {
            throw new IllegalStateException("IDENTITY_SECURITY_EVENT_WRITE_FAILED");
        }
    }

    private static AdminUserSummary toSummary(AdminUserRow row) {
        return new AdminUserSummary(row.userId(), row.username(), row.displayName(), row.role(),
                row.status(), row.learnerId(), row.version());
    }

    private AdminUserSummary toSummary(IdentityUser user) {
        return new AdminUserSummary(user.getPublicId(), user.getUsername(), user.getDisplayName(),
                user.getRole(), user.getStatus(), learnerLinkMapper.findLearnerIdByUserId(user.getId()),
                user.getVersion());
    }

    private IdentityResponse toIdentity(IdentityUser user, String learnerId) {
        return new IdentityResponse(user.getPublicId(), user.getUsername(), user.getDisplayName(),
                user.getRole(), user.getStatus(), learnerId);
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("密码至少8个字符，UTF-8编码不得超过72字节");
        }
    }

    private void validateUsername(String username) {
        if (username == null || !username.matches("[a-z0-9_]{3,32}")) {
            throw invalid("用户名需要为3～32位字母、数字或者下划线");
        }
    }

    private void validateDisplayName(String displayName) {
        if (displayName == null || displayName.isBlank()
                || displayName.codePointCount(0, displayName.length()) > 128
                || displayName.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid("显示名须为1～128个字符且不能包含控制字符");
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_ERROR", message);
    }

    private BusinessException usernameTaken() {
        return new BusinessException(HttpStatus.CONFLICT, "USERNAME_TAKEN", "用户名已存在");
    }

    private BusinessException unauthorized() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "请重新登录");
    }

    private BusinessException accountNotFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", "账号不存在");
    }

    private BusinessException versionConflict() {
        return new BusinessException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "账号已被其他请求更新，请重新读取");
    }

    private BusinessException accountStateConflict(String message) {
        return new BusinessException(HttpStatus.CONFLICT, "ACCOUNT_STATE_CONFLICT", message);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private record LockedUsers(IdentityUser actor, IdentityUser target) {
    }
}
